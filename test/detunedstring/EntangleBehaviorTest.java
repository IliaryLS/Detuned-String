package detunedstring;

import arc.Core;
import arc.Events;
import arc.Settings;
import arc.files.Fi;
import arc.graphics.g2d.TextureAtlas;
import arc.graphics.g2d.TextureRegion;
import arc.mock.MockApplication;
import arc.mock.MockFiles;
import arc.struct.ObjectSet;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.core.ContentLoader;
import mindustry.core.FileTree;
import mindustry.core.GameState;
import mindustry.core.World;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.graphics.CacheLayer;
import mindustry.logic.LAccess;
import mindustry.logic.LVar;
import mindustry.logic.GlobalVars;
import mindustry.mod.Mods;
import mindustry.net.Net;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.logic.MemoryBlock;
import mindustry.world.blocks.storage.Unloader;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Headless Mindustry v160.8 behavioral test suite for native Java Entangle Logistics
 * and Operator Synthesizer. Tests the real mod JAR loaded through Vars.mods.
 */
public class EntangleBehaviorTest {
    private static Block anchorBlock;
    private static Block vaultBlock;
    private static Block synthBlock;
    private static Item opItem;
    private static Method stepTeamMethod;
    private static Method clearAllMethod;

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: EntangleBehaviorTest <path-to-DetunedString.jar>");
        }
        File jarFile = new File(args[0]);
        File tempData = new File(jarFile.getParentFile(), "headless-entangle-test-data");
        File modsDir = new File(tempData, "mods");
        if (modsDir.exists()) {
            File[] existing = modsDir.listFiles();
            if (existing != null) {
                for (File f : existing) {
                    if (f.isFile()) f.delete();
                }
            }
        }
        modsDir.mkdirs();
        Files.copy(jarFile.toPath(), new File(modsDir, jarFile.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);

        Core.app = new MockApplication();
        Core.audio = new arc.audio.Audio() {
            @Override
            public void initialize() {}
        };
        Core.files = new MockFiles();
        Core.settings = new Settings();
        Core.settings.setDataDirectory(new Fi(tempData));
        Core.atlas = new TextureAtlas() {
            @Override
            public AtlasRegion find(String name) {
                AtlasRegion r = new AtlasRegion();
                r.name = name;
                return r;
            }
            @Override
            public TextureRegion find(String name, TextureRegion def) {
                return find(name);
            }
        };

        Vars.headless = true;
        Vars.net = new Net(null);
        Vars.state = new GameState();
        Vars.world = new World();
        Vars.tree = new FileTree();
        Vars.dataDirectory = new Fi(tempData);
        Vars.modDirectory = new Fi(modsDir);
        Vars.content = new ContentLoader();
        Vars.mods = new Mods();
        Vars.logicVars = new GlobalVars();
        Groups.init();
        CacheLayer.init();

        Vars.mods.load();
        Vars.content.createBaseContent();
        Vars.content.createModContent();
        Vars.content.init();
        Events.fire(new EventType.ContentInitEvent());

        Mods.LoadedMod loaded = Vars.mods.locateMod(DetunedStringMod.MOD_NAME);
        assertTrue(loaded != null && !loaded.hasContentErrors(), "Mod must load with 0 content errors");

        anchorBlock = Vars.content.block("detuned-string-entangle-anchor");
        vaultBlock = Vars.content.block("detuned-string-entangle-vault");
        synthBlock = Vars.content.block("detuned-string-operator-synthesizer");
        opItem = Vars.content.item("detuned-string-entangle-operator");
        assertTrue(anchorBlock != null && vaultBlock != null && synthBlock != null && opItem != null, "Entangle content missing");

        Class<?> netClass = loaded.loader.loadClass("detunedstring.world.blocks.entangle.EntangleNetwork");
        stepTeamMethod = netClass.getMethod("stepTeam", Team.class);
        clearAllMethod = netClass.getMethod("clearAll");

        // Run all 6 behavioral tests
        test1DesignatedOrdinaryTransfer();
        test2WildcardSampleBatchAndReset();
        test3OrdinaryAnchorToMergedVaultCoreRecycle();
        test4MergedAnchorToOrdinaryVaultAndDoubleCost();
        test5OperatorSynthesizerComputeAndPow();
        test6VaultSaveLoadPersistence();
        test7DirectOperatorSynthesizerPow();
        test8DirectItemConfigAndLinking();

        System.out.println("ALL 8 ENTANGLE BEHAVIORAL TESTS PASSED!");
    }

    private static void resetWorld() throws Exception {
        clearAllMethod.invoke(null);
        Groups.clear();
        int w = 32, h = 32;
        Vars.world.tiles = new Tiles(w, h);
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                Vars.world.tiles.set(x, y, new Tile(x, y, Blocks.stone, Blocks.air, Blocks.air));
            }
        }
        Vars.state.set(GameState.State.playing);
    }

    private static Building place(Block block, int x, int y, Team team) {
        Tile t = Vars.world.tile(x, y);
        t.setBlock(block, team);
        return t.build;
    }

    private static void step(Team team) throws Exception {
        stepTeamMethod.invoke(null, team);
    }

    private static void test1DesignatedOrdinaryTransfer() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        Building anchor = place(anchorBlock, 5, 5, t);
        Building vault = place(vaultBlock, 12, 12, t);
        Unloader.UnloaderBuild u = (Unloader.UnloaderBuild) place(Blocks.unloader, 14, 12, t);
        u.sortItem = Items.copper;

        vault.items.set(opItem, 100);
        anchor.items.set(Items.copper, 30);

        // 30 copper must NOT send (threshold > 30)
        step(t);
        assertEq(anchor.items.get(Items.copper), 30, "T1: 30 copper must stay");
        assertEq(vault.items.get(Items.copper), 0, "T1: vault must stay at 0");

        // 31 copper MUST send all 31 and deduct 31 operators
        anchor.items.set(Items.copper, 31);
        step(t);
        assertEq(anchor.items.get(Items.copper), 0, "T1: anchor copper depleted");
        assertEq(vault.items.get(Items.copper), 31, "T1: vault received 31 copper");
        assertEq(vault.items.get(opItem), 69, "T1: vault paid 31 operators");
        System.out.println("[PASS] Test 1: Ordinary anchor -> ordinary vault (30/31 threshold, designated, conservation)");
    }

    private static void test2WildcardSampleBatchAndReset() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        Building anchor = place(anchorBlock, 4, 4, t);
        Building vault = place(vaultBlock, 12, 12, t);
        Unloader.UnloaderBuild u = (Unloader.UnloaderBuild) place(Blocks.unloader, 14, 12, t);
        u.sortItem = null; // blank wildcard unloader

        vault.items.set(opItem, 200);
        anchor.items.set(Items.lead, 50);

        // First cycle: sends ONLY 1-item sample
        step(t);
        assertEq(vault.items.get(Items.lead), 1, "T2: first wildcard delivery must be 1 sample");
        assertEq(anchor.items.get(Items.lead), 49, "T2: anchor deducted 1 sample");

        // Second cycle while sample still sits in vault: NO extra lead sent
        step(t);
        assertEq(vault.items.get(Items.lead), 1, "T2: must not send more while sample untouched");

        // Remove the 1 sample -> next cycle promotes lead to batch-active & sends remaining 49
        vault.items.set(Items.lead, 0);
        step(t);
        assertEq(vault.items.get(Items.lead), 49, "T2: batch refill activated after sample consumed");
        assertEq(anchor.items.get(Items.lead), 0, "T2: anchor drained after batch refill");

        // Disable blank unloader for 1 cycle -> resets wildcard tracking
        u.control(LAccess.enabled, 0, 0, 0, 0);
        step(t);
        Field sampledField = vault.getClass().getField("sampledItems");
        Field activeField = vault.getClass().getField("activeItems");
        assertEq(((ObjectSet<?>) sampledField.get(vault)).size, 0L, "T2: sampledItems reset when blank unloader disabled");
        assertEq(((ObjectSet<?>) activeField.get(vault)).size, 0L, "T2: activeItems reset when blank unloader disabled");
        System.out.println("[PASS] Test 2: Wildcard 1-item sample -> consume -> batch refill -> disable reset");
    }

    private static void test3OrdinaryAnchorToMergedVaultCoreRecycle() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        // CoreShard is 3x3 at (15, 15) occupying 14..16 x 14..16; place 2x2 vault at (17, 15) so it merges!
        Building core = place(Blocks.coreShard, 15, 15, t);
        Building mergedVault = place(vaultBlock, 17, 15, t);
        assertTrue((boolean) mergedVault.getClass().getMethod("isMerged").invoke(mergedVault), "T3: vault must merge with core");
        Unloader.UnloaderBuild u = (Unloader.UnloaderBuild) place(Blocks.unloader, 19, 15, t);
        u.sortItem = Items.copper;

        core.items.set(opItem, 50); // 20 usable above reserve=30
        Building anchor = place(anchorBlock, 4, 4, t);
        anchor.items.set(Items.copper, 40);

        step(t);
        assertEq(core.items.get(Items.copper), 20, "T3: recycled 20 copper respecting reserve 30");
        assertEq(anchor.items.get(Items.copper), 20, "T3: 20 copper remains in anchor");
        assertEq(core.items.get(opItem), 30, "T3: core kept exact 30-operator reserve");

        // Top up core operators, put anchor above threshold, and disable adjacent switch -> blocked!
        core.items.set(opItem, 100);
        anchor.items.set(Items.copper, 40);
        Building sw = place(Blocks.switchBlock, 17, 14, t);
        sw.control(LAccess.enabled, 0, 0, 0, 0);
        step(t);
        assertEq(core.items.get(Items.copper), 20, "T3: disabled switch must block core recycle");
        System.out.println("[PASS] Test 3: Ordinary anchor -> merged vault core recycle, 30-op reserve, switch block");
    }

    private static void test4MergedAnchorToOrdinaryVaultAndDoubleCost() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        Building core = place(Blocks.coreShard, 15, 15, t);
        // Place 1x1 anchor at (17, 15) touching coreShard (16, 15)
        Building mergedAnchor = place(anchorBlock, 17, 15, t);
        assertTrue((boolean) mergedAnchor.getClass().getMethod("isMerged").invoke(mergedAnchor), "T4: anchor must merge with core");
        // Place a merged vault on the other side to prove merged<->merged never transfers
        Building mergedVault = place(vaultBlock, 12, 15, t);
        assertTrue((boolean) mergedVault.getClass().getMethod("isMerged").invoke(mergedVault), "T4: second vault must merge");
        Unloader.UnloaderBuild uvMerged = (Unloader.UnloaderBuild) place(Blocks.unloader, 11, 15, t);
        uvMerged.sortItem = Items.titanium;

        Building ordVault = place(vaultBlock, 24, 24, t);
        Unloader.UnloaderBuild u = (Unloader.UnloaderBuild) place(Blocks.unloader, 26, 24, t);
        u.sortItem = Items.titanium;

        core.items.set(Items.titanium, 500);
        core.items.set(opItem, 80); // 50 usable above reserve=30
        ordVault.items.set(opItem, 40);

        step(t);
        // Limited by ordVault's 40 operators -> sends 40 titanium, costs 40 core ops + 40 vault ops
        assertEq(ordVault.items.get(Items.titanium), 40, "T4: ordinary vault received 40 titanium");
        assertEq(core.items.get(Items.titanium), 460, "T4: core deducted 40 titanium");
        assertEq(core.items.get(opItem), 40, "T4: core paid 40 operators");
        assertEq(ordVault.items.get(opItem), 0, "T4: ordinary vault paid 40 operators");
        System.out.println("[PASS] Test 4: Merged anchor -> ordinary vault refill & double operator cost");
    }

    private static void test5OperatorSynthesizerComputeAndPow() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        Building synth = place(synthBlock, 10, 10, t); // 3x3 occupying 9..11 x 9..11
        MemoryBlock.MemoryBuild cell = (MemoryBlock.MemoryBuild) place(Blocks.memoryCell, 12, 10, t);

        synth.items.set(Items.phaseFabric, 10);
        // Ensure efficiency > 0 for headless test (no power requirement on synthesizer)
        Field effField = Building.class.getField("efficiency");
        effField.setFloat(synth, 1f);

        Method runCycle = synth.getClass().getMethod("runCycle");

        // Track B isolated (no adjacent processor yet): initialize cell lookup table [3..63] and issue challenge
        runCycle.invoke(synth);
        assertEq((int) readCell(cell, 63), 36, "T5: PoW table slot[63] must be 36");
        int expected = (int) readCell(cell, 0);
        int seed = (int) readCell(cell, 1);
        assertTrue(expected >= 1 && expected <= 61, "T5: valid challenge target");
        assertTrue(seed >= 1 && seed <= 60, "T5: valid challenge seed");

        // Submit wrong nonce (find one that doesn't match)
        int wrong = 1;
        while (hashPow(wrong, seed) == expected) wrong++;
        writeCell(cell, 2, wrong);
        runCycle.invoke(synth);
        assertEq((int) readCell(cell, 2), 0, "T5: wrong nonce must be cleared");
        assertEq((int) readCell(cell, 1), seed, "T5: seed must not rotate on wrong nonce");

        // Submit valid nonce -> exact +8 operators and rotate seed
        int valid = 1;
        while (valid <= 60 && hashPow(valid, seed) != expected) valid++;
        assertTrue(valid <= 60, "T5: solvable challenge must exist");
        int opsBefore = synth.items.get(opItem);
        writeCell(cell, 2, valid);
        runCycle.invoke(synth);
        int opsAfterPow = synth.items.get(opItem);
        assertEq(opsAfterPow, opsBefore + 8, "T5: valid nonce must grant +8 operators");
        assertTrue((int) readCell(cell, 1) != seed, "T5: seed must rotate after payout");

        // Track A: place touching micro-processor, confirm it gets disabled and generates operators logarithmically
        Building micro = place(Blocks.microProcessor, 10, 12, t);
        runCycle.invoke(synth);
        assertTrue(!micro.enabled, "T5: touching processor must be disabled");
        for (int i = 0; i < 200; i++) {
            runCycle.invoke(synth);
        }
        assertTrue(synth.items.get(opItem) > opsAfterPow, "T5: Track A passive compute must generate operators");
        System.out.println("[PASS] Test 5: Operator Synthesizer Track A passive compute + Track B 61-slot PoW");
    }

    @SuppressWarnings("unchecked")
    private static void test6VaultSaveLoadPersistence() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        Building v1 = place(vaultBlock, 5, 5, t);
        Field sampledField = v1.getClass().getField("sampledItems");
        Field activeField = v1.getClass().getField("activeItems");
        ObjectSet<Item> s1 = (ObjectSet<Item>) sampledField.get(v1);
        ObjectSet<Item> a1 = (ObjectSet<Item>) activeField.get(v1);
        s1.add(Items.copper);
        s1.add(opItem);
        a1.add(Items.lead);
        a1.add(Items.titanium);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        Writes w = new Writes(new DataOutputStream(baos));
        v1.write(w);
        byte ver = v1.version();

        Building v2 = place(vaultBlock, 10, 10, t);
        Reads r = new Reads(new DataInputStream(new ByteArrayInputStream(baos.toByteArray())));
        v2.read(r, ver);
        ObjectSet<Item> s2 = (ObjectSet<Item>) sampledField.get(v2);
        ObjectSet<Item> a2 = (ObjectSet<Item>) activeField.get(v2);
        assertEq(s2.size, 2L, "T6: sampledItems size preserved across save/load");
        assertTrue(s2.contains(Items.copper) && s2.contains(opItem), "T6: sampledItems contents preserved across save/load");
        assertEq(a2.size, 2L, "T6: activeItems size preserved across save/load");
        assertTrue(a2.contains(Items.lead) && a2.contains(Items.titanium), "T6: activeItems contents preserved across save/load");
        System.out.println("[PASS] Test 6: EntangleVaultBuild save/load persistence (by item name)");
    }

    private static void test7DirectOperatorSynthesizerPow() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        // NO MemoryCell placed — processor talks directly to the Operator Synthesizer!
        Building synth = place(synthBlock, 10, 10, t);
        synth.items.set(Items.phaseFabric, 10);
        Building.class.getField("efficiency").setFloat(synth, 1f);

        assertTrue(synth instanceof mindustry.logic.LReadable, "T7: synthesizer must implement LReadable");
        assertTrue(synth instanceof mindustry.logic.LWritable, "T7: synthesizer must implement LWritable");
        mindustry.logic.LReadable readable = (mindustry.logic.LReadable) synth;
        mindustry.logic.LWritable writable = (mindustry.logic.LWritable) synth;

        LVar addr = new LVar("addr");
        LVar val = new LVar("val");
        addr.setnum(63);
        readable.read(addr, val);
        assertEq((int) val.num(), 36, "T7: direct read slot[63] must be 36");

        addr.setnum(0);
        readable.read(addr, val);
        int expected = (int) val.num();
        addr.setnum(1);
        readable.read(addr, val);
        int seed = (int) val.num();
        assertTrue(expected >= 1 && expected <= 61 && seed >= 1 && seed <= 60, "T7: valid direct challenge");

        // Wrong nonce does not pay out or rotate seed
        int wrong = 1;
        while (hashPow(wrong, seed) == expected) wrong++;
        int opsBefore = synth.items.get(opItem);
        addr.setnum(2);
        val.setnum(wrong);
        writable.write(addr, val);
        assertEq(synth.items.get(opItem), opsBefore, "T7: wrong direct nonce must not grant ops");

        // Valid nonce grants +8 operators directly and rotates seed
        int valid = 1;
        while (valid <= 60 && hashPow(valid, seed) != expected) valid++;
        assertTrue(valid <= 60, "T7: solvable direct challenge must exist");
        addr.setnum(2);
        val.setnum(valid);
        writable.write(addr, val);
        assertEq(synth.items.get(opItem), opsBefore + 8, "T7: valid direct nonce must grant +8 operators");

        addr.setnum(1);
        readable.read(addr, val);
        assertTrue((int) val.num() != seed, "T7: seed must rotate after direct payout");
        System.out.println("[PASS] Test 7: Direct LReadable/LWritable PoW on Operator Synthesizer (no MemoryCell needed)");
    }

    private static void test8DirectItemConfigAndLinking() throws Exception {
        resetWorld();
        Team t = Team.sharded;
        // NO unloader placed — pure direct item config & Anchor->Vault link!
        Building anchor = place(anchorBlock, 6, 6, t);
        Building vaultDirect = place(vaultBlock, 16, 6, t);
        Building vaultOther = place(vaultBlock, 10, 6, t);

        anchor.configure(Items.titanium);
        anchor.configure(vaultDirect.pos());
        vaultDirect.configure(Items.titanium);
        vaultOther.configure(Items.copper);

        anchor.items.set(Items.titanium, 60);
        anchor.items.set(Items.copper, 60);
        vaultDirect.items.set(opItem, 100);
        vaultOther.items.set(opItem, 100);

        step(t);
        assertEq(vaultDirect.items.get(Items.titanium), 60, "T8: direct linked titanium vault received 60 titanium");
        assertEq(anchor.items.get(Items.titanium), 0, "T8: anchor drained titanium");
        assertEq(vaultOther.items.get(Items.copper), 0, "T8: anchor configItem=titanium must block copper transfer");
        assertEq(anchor.items.get(Items.copper), 60, "T8: copper kept intact on anchor");

        // Verify save/load persistence of configItem and linkedPos on Anchor and configItem on Vault
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        anchor.write(new Writes(new DataOutputStream(baos)));
        Building anchor2 = place(anchorBlock, 20, 20, t);
        anchor2.read(new Reads(new DataInputStream(new ByteArrayInputStream(baos.toByteArray()))), anchor.version());
        assertEq(anchor2.getClass().getField("linkedPos").getInt(anchor2), vaultDirect.pos(), "T8: linkedPos persisted");
        assertTrue(anchor2.getClass().getField("configItem").get(anchor2) == Items.titanium, "T8: anchor configItem persisted");

        ByteArrayOutputStream vbaos = new ByteArrayOutputStream();
        vaultDirect.write(new Writes(new DataOutputStream(vbaos)));
        Building vault2 = place(vaultBlock, 24, 20, t);
        vault2.read(new Reads(new DataInputStream(new ByteArrayInputStream(vbaos.toByteArray()))), vaultDirect.version());
        assertTrue(vault2.getClass().getField("configItem").get(vault2) == Items.titanium, "T8: vault configItem persisted");

        System.out.println("[PASS] Test 8: Direct item config, Anchor->Vault linking, and save/load persistence");
    }

    private static int hashPow(int k, int seed) {
        int km = k % 61;
        return (((km + seed) * km) * 37 + 11) % 61 + 1;
    }

    private static double readCell(MemoryBlock.MemoryBuild cell, int addr) {
        LVar a = new LVar("a");
        LVar v = new LVar("v");
        a.setnum(addr);
        v.setnum(0);
        cell.read(a, v);
        return v.num();
    }

    private static void writeCell(MemoryBlock.MemoryBuild cell, int addr, double val) {
        LVar a = new LVar("a");
        LVar v = new LVar("v");
        a.setnum(addr);
        v.setnum(val);
        cell.write(a, v);
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertEq(long actual, long expected, String msg) {
        if (actual != expected) throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
    }
}
