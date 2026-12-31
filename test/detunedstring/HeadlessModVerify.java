package detunedstring;

import arc.Core;
import arc.Events;
import arc.Settings;
import arc.files.Fi;
import arc.files.ZipFi;
import arc.graphics.g2d.TextureAtlas;
import arc.graphics.g2d.TextureRegion;
import arc.mock.MockApplication;
import arc.mock.MockFiles;
import arc.struct.Seq;
import detunedstring.core.VanillaPatchLoader;
import mindustry.Vars;
import mindustry.core.ContentLoader;
import mindustry.core.FileTree;
import mindustry.core.GameState;
import mindustry.core.World;
import mindustry.game.EventType;
import mindustry.graphics.CacheLayer;
import mindustry.logic.GlobalVars;
import mindustry.mod.Mods;
import mindustry.net.Net;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Headless Mindustry v160.8 mod loader verification harness.
 * Loads DetunedString.jar through Mindustry's real Mods + ContentParser pipeline
 * and fails if any mod error, content parse failure, patch error, or count mismatch occurs.
 */
public class HeadlessModVerify {
    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: HeadlessModVerify <path-to-DetunedString.jar>");
        }
        File jarFile = new File(args[0]);
        if (!jarFile.isFile()) {
            throw new IllegalArgumentException("JAR not found: " + jarFile.getAbsolutePath());
        }

        // Clean isolated temporary data directory so old JARs (e.g. AtomicStatesMod.jar) never collide
        File tempData = new File(jarFile.getParentFile(), "headless-verify-data");
        File modsDir = new File(tempData, "mods");
        if (modsDir.exists()) {
            File[] existing = modsDir.listFiles();
            if (existing != null) {
                for (File f : existing) {
                    if (f.isFile()) {
                        f.delete();
                    }
                }
            }
        }
        modsDir.mkdirs();
        File targetJar = new File(modsDir, jarFile.getName());
        Files.copy(jarFile.toPath(), targetJar.toPath(), StandardCopyOption.REPLACE_EXISTING);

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
        CacheLayer.init();

        Vars.mods.load();
        Vars.content.createBaseContent();
        Vars.content.createModContent();
        Vars.content.init();
        Events.fire(new EventType.ContentInitEvent());
        Vars.mods.eachEnabled(mod -> {
            if (mod.main != null) {
                mod.main.init();
            }
        });

        Mods.LoadedMod loaded = Vars.mods.locateMod(DetunedStringMod.MOD_NAME);
        if (loaded == null) {
            throw new AssertionError("DetunedStringMod was not discovered by Vars.mods!");
        }
        System.out.println("Loaded mod: " + loaded.name + " state=" + loaded.state + " enabled=" + loaded.enabled());
        if (loaded.hasContentErrors()) {
            System.err.println("CONTENT ERRORS DETECTED:");
            for (var c : loaded.erroredContent) {
                System.err.println("  ERROR in " + c.getContentType() + "/" + c + ": " + c.minfo.baseError);
                if (c.minfo.error != null) {
                    for (String err : c.minfo.error.split("\n")) {
                        System.err.println("    " + err);
                    }
                }
            }
            throw new AssertionError("Mod had " + loaded.erroredContent.size + " content error(s)!");
        }

        int blocks = 0, items = 0, liquids = 0, statuses = 0, units = 0, weathers = 0;
        for (var b : Vars.content.blocks()) if (b.minfo.mod == loaded) blocks++;
        for (var i : Vars.content.items()) if (i.minfo.mod == loaded) items++;
        for (var l : Vars.content.liquids()) if (l.minfo.mod == loaded) liquids++;
        for (var s : Vars.content.statusEffects()) if (s.minfo.mod == loaded) statuses++;
        for (var u : Vars.content.units()) if (u.minfo.mod == loaded) units++;
        for (var w : Vars.content.weathers()) if (w.minfo.mod == loaded) weathers++;
        int total = blocks + items + liquids + statuses + units + weathers;

        System.out.printf("SUCCESS! Loaded mod content: blocks=%d items=%d liquids=%d statuses=%d units=%d weathers=%d (total=%d)%n",
            blocks, items, liquids, statuses, units, weathers, total);

        // Execute client-side load() checks (e.g. DrawLiquidRegion.load requiring hasLiquids=true)
        int loadedBlocks = 0;
        int loadedUnits = 0;
        for (var b : Vars.content.blocks()) {
            if (b.minfo.mod == loaded) {
                try {
                    b.load();
                    loadedBlocks++;
                } catch (Throwable t) {
                    throw new AssertionError("Client load() failed for block " + b.name + ": " + t.getMessage(), t);
                }
            }
        }
        for (var u : Vars.content.units()) {
            if (u.minfo.mod == loaded) {
                try {
                    u.load();
                    loadedUnits++;
                } catch (Throwable t) {
                    throw new AssertionError("Client load() failed for unit " + u.name + ": " + t.getMessage(), t);
                }
            }
        }
        System.out.printf("Client load() checks passed: blocks=%d units=%d%n", loadedBlocks, loadedUnits);

        // Verify block ID-index invariant and curated build-menu ordering
        var allBlocks = Vars.content.blocks();
        for (int i = 0; i < allBlocks.size; i++) {
            var blk = allBlocks.get(i);
            if (blk.id != i) {
                throw new AssertionError("Block ID-index drift at " + i + ": " + blk.name + " has id=" + blk.id);
            }
        }
        assertOrder(allBlocks, "combustion-boiler", "heat-exchanger", "infinite-heat-exchanger",
            "infinite-heat-releaser", "phonon-transmitter", "emagnetic-concentrator", "atomic-transmutator");
        assertOrder(allBlocks, "entangle-conveyor", "entangle-anchor", "entangle-vault");
        assertOrder(allBlocks, "cutstream", "annealing", "canticle", "peregrine", "meridian");
        assertOrder(allBlocks, "quantum-processor", "entangle-controller", "operator-synthesizer");
        System.out.printf("Block ID-index & curated ordering checks passed (blocks=%d)%n", allBlocks.size);

        if (total < 141) {
            throw new AssertionError("Expected at least 141 loaded mod content items, got " + total);
        }
        // Query VanillaPatchLoader on the mod's own classloader (Vars.mods isolates mod classes)
        Class<?> patchLoaderClass = loaded.loader != null
            ? loaded.loader.loadClass("detunedstring.core.VanillaPatchLoader")
            : VanillaPatchLoader.class;
        int appliedCount = (int) patchLoaderClass.getMethod("getLastAppliedCount").invoke(null);
        int errorCount = (int) patchLoaderClass.getMethod("getLastErrorCount").invoke(null);
        int warningCount = (int) patchLoaderClass.getMethod("getLastWarningCount").invoke(null);
        System.out.printf("Verified patches from mod classloader: applied=%d errors=%d warnings=%d%n",
            appliedCount, errorCount, warningCount);
        if (appliedCount != 6 || errorCount != 0) {
            throw new AssertionError("Expected 6 patches applied with 0 errors, got applied="
                + appliedCount + " errors=" + errorCount);
        }

        // Verify sprite coverage inside the JAR and ensure generated/ is excluded
        ZipFi zip = new ZipFi(new Fi(jarFile));
        int spriteCount = 0;
        int generatedCount = 0;
        Seq<Fi> stack = new Seq<>();
        stack.add(zip.child("sprites"));
        while (!stack.isEmpty()) {
            Fi cur = stack.pop();
            if (!cur.exists()) continue;
            if (cur.path().contains("/generated/") || cur.path().endsWith("/generated")) {
                generatedCount++;
                continue;
            }
            if (cur.isDirectory()) {
                for (Fi ch : cur.list()) stack.add(ch);
            } else if (cur.extension().equalsIgnoreCase("png")) {
                spriteCount++;
            }
        }
        System.out.println("JAR sprites count (excluding generated/): " + spriteCount);
        if (generatedCount != 0) {
            throw new AssertionError("Unexpected generated/ entries found in JAR: " + generatedCount);
        }
        if (loaded.state != Mods.ModState.enabled) {
            throw new AssertionError("Unexpected mod state: " + loaded.state);
        }
    }

    private static void assertOrder(arc.struct.Seq<mindustry.world.Block> allBlocks, String... names) {
        int prev = -1;
        String prevName = null;
        for (String shortName : names) {
            String full = DetunedStringMod.name(shortName);
            int idx = allBlocks.indexOf(b -> full.equals(b.name));
            if (idx < 0) {
                throw new AssertionError("Missing ordered block: " + full);
            }
            if (idx <= prev) {
                throw new AssertionError("Block order violation: " + prevName + " (" + prev + ") should precede " + full + " (" + idx + ")");
            }
            prev = idx;
            prevName = full;
        }
    }
}
