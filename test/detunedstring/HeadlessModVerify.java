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
import arc.util.Reflect;
import detunedstring.content.DetunedBlockOrder;
import mindustry.ctype.ContentType;
import mindustry.logic.LAssembler;
import mindustry.logic.LExecutor;
import mindustry.ui.fragments.PlacementFragment;
import mindustry.world.Block;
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

import java.io.DataOutputStream;
import java.io.File;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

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
        // The Maven core JAR omits game data. In offline builds feed the vanilla
        // block names through GlobalVars' real loader, in their pre-mod order.
        Fi ids = Core.files.internal("logicids.dat");
        if (!ids.exists()) {
            if (Boolean.getBoolean("detuned.requireLogicIds")) {
                throw new AssertionError("The supplied client JAR does not provide logicids.dat");
            }
            ids = new Fi(tempData).child("logicids.dat");
            try (var out = new DataOutputStream(ids.write(false))) {
                for (var type : GlobalVars.writableLookableContent) {
                    out.writeShort(type == ContentType.block ? Vars.content.blocks().size : 0);
                    if (type == ContentType.block) for (var b : Vars.content.blocks()) out.writeUTF(b.name);
                }
            }
            Fi fixture = ids;
            Core.files = new MockFiles() {
                @Override public Fi internal(String path) {
                    return path.equals("logicids.dat") ? fixture : super.internal(path);
                }
            };
            System.out.println("Using offline block ID fixture");
        }
        Vars.content.createModContent();
        Seq<Block> registered = Vars.content.blocks().copy();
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

        for (String id : new String[]{"chromium", "yttrium", "uranium", "iodine", "yttria-ceramic", "tiwu-alloy"}) {
            var item = Vars.content.item(DetunedStringMod.name(id));
            if (item == null || item.minfo.mod != loaded) throw new AssertionError("Missing material " + id);
            if (id.equals("chromium") || id.equals("yttrium")) {
                var block = Vars.content.block(DetunedStringMod.name("ore-" + id));
                if (!(block instanceof mindustry.world.blocks.environment.OreBlock ore)
                    || ore.itemDrop != item || ore.variants != 3 || ore.oreDefault
                    || ore.buildVisibility != mindustry.world.meta.BuildVisibility.editorOnly
                    || item.hardness != (id.equals("chromium") ? 4 : 3)) {
                    throw new AssertionError("Wrong ore, variants, generation or hardness for " + id);
                }
            }
        }
        System.out.println("[PASS] Six materials and two editor ores with three variants each");

        // Exercise the actual placement menu buffers, including the keyboard list.
        var menu = new PlacementFragment();
        DetunedBlockOrder.install(menu);
        Seq<Block> palette = Reflect.get(menu, "returnArray");
        Seq<Block> shortcuts = Reflect.get(menu, "returnArray2");
        palette.selectFrom(Vars.content.blocks(), b -> true);
        shortcuts.selectFrom(Vars.content.blocks(), b -> b != Vars.content.block(DetunedStringMod.name("entangle-controller")));
        assertAdjacent(shortcuts, "hyper-processor", DetunedStringMod.name("quantum-processor"),
            DetunedStringMod.name("operator-synthesizer"));
        var allBlocks = Vars.content.blocks();
        if (allBlocks.get(0) != mindustry.content.Blocks.air) {
            throw new AssertionError("Blocks.air must stay at index 0, got: " + allBlocks.get(0).name);
        }
        for (int i = 0; i < allBlocks.size; i++) {
            var blk = allBlocks.get(i);
            if (blk.id != i || registered.get(i) != blk) {
                throw new AssertionError("Block ID-index drift at " + i + ": " + blk.name + " has id=" + blk.id);
            }
        }
        assertAdjacent(palette, "plastanium-conveyor", DetunedStringMod.name("entangle-conveyor"));
        assertAdjacent(palette, "tsunami", DetunedStringMod.name("cutstream"));
        assertAdjacent(palette, "ripple", DetunedStringMod.name("wasteland"));
        assertAdjacent(palette, "steam-generator", DetunedStringMod.name("steam-turbine-generator"));
        assertAdjacent(palette, "thorium-reactor", DetunedStringMod.name("spc-thorium-reactor"));
        assertAdjacent(palette, "hyper-processor",
            DetunedStringMod.name("quantum-processor"),
            DetunedStringMod.name("entangle-controller"),
            DetunedStringMod.name("operator-synthesizer"));
        assertAdjacent(palette, "disassembler",
            DetunedStringMod.name("combustion-boiler"),
            DetunedStringMod.name("heat-exchanger"),
            DetunedStringMod.name("infinite-heat-exchanger"),
            DetunedStringMod.name("infinite-heat-releaser"),
            DetunedStringMod.name("phonon-transmitter"),
            DetunedStringMod.name("phonon-router"),
            DetunedStringMod.name("phonon-waveguide"));
        int checked = 0;
        int count = (int)Vars.logicVars.get("@blockCount").num();
        for (int id = 0; id < count; id++) {
            if (!(Vars.logicVars.lookupContent(ContentType.block, id) instanceof Block b)) continue;
            if (b.getLogicId() != id) {
                throw new AssertionError("Logic ID mismatch: " + b + " -> " + id);
            }
            checked++;
        }
        var code = LAssembler.assemble("sensor sid @conveyor @id\nlookup block result sid", false);
        var executor = new LExecutor();
        executor.load(code);
        executor.runOnce();
        executor.runOnce();
        if (checked == 0 || executor.optionalVar("result").obj() != mindustry.content.Blocks.conveyor) {
            throw new AssertionError("sensor @id / lookup block failed");
        }
        System.out.printf("[PASS] Placement order, registry identity and Mlog round-trips (%d mapped blocks)%n", checked);

        for (String name : new String[]{"warp-gate", "heavy-warp-gate"}) {
            var gate = Vars.content.block("detuned-string-" + name);
            if (gate == null || !gate.getClass().getSimpleName().equals("WarpGateBlock")
                || gate.configurable || !gate.consumesTap || !gate.commandable || !gate.sync
                || !gate.acceptsUnitPayloads || !gate.hasItems || !gate.hasPower) {
                throw new AssertionError("Invalid native gate " + name);
            }
        }
        var warpDamage = Vars.content.statusEffect("detuned-string-warp-damage");
        if (warpDamage == null || warpDamage.damage != 0f || warpDamage.healthMultiplier != 0.3f
            || warpDamage.reloadMultiplier != 0f || !warpDamage.disarm) {
            throw new AssertionError("Invalid warp damage modifiers");
        }
        if (total < 144) {
            throw new AssertionError("Expected at least 144 loaded mod content items, got " + total);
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
        if (appliedCount != 7 || errorCount != 0) {
            throw new AssertionError("Expected 7 patches applied with 0 errors, got applied="
                + appliedCount + " errors=" + errorCount);
        }

        ZipFi zip = new ZipFi(new Fi(jarFile));
        var english = new Properties();
        english.load(new StringReader(zip.child("bundles").child("bundle.properties").readString()));
        for (var unit : Vars.content.units()) {
            if (unit.minfo.mod != loaded || unit.hidden) continue;
            String label = english.getProperty("unit." + unit.name + ".name");
            if (label != null && !arc.util.Strings.stripColors(label).matches("[A-Za-z]+")) {
                throw new AssertionError("Expected one English word for " + unit.name + ", got " + label);
            }
        }
        if (!"Breeze".equals(english.getProperty("unit.detuned-string-breeze.name"))
            || !"Steam Turbine Generator".equals(english.getProperty("block.detuned-string-steam-turbine-generator.name"))) {
            throw new AssertionError("Missing English names for Breeze or the steam turbine generator");
        }
        System.out.println("[PASS] Single-word English names for visible units and steam turbine localization");

        // Verify sprite coverage inside the JAR and ensure generated/ is excluded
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
        for (String action : new String[]{"mcv-deploy", "mcv-pack"}) {
            Fi icon = zip.child("sprites").child("ui").child(action + ".png");
            if (!icon.exists()) throw new AssertionError("Missing command icon " + icon);
            try (var stream = icon.read()) {
                var image = javax.imageio.ImageIO.read(stream);
                if (image == null || image.getWidth() != 32 || image.getHeight() != 32 || !image.getColorModel().hasAlpha()) {
                    throw new AssertionError("Expected 32x32 transparent command icon " + icon);
                }
            }
        }
        String[] vanillaAircraftUndersides = {
            "flare", "horizon", "zenith", "antumbra", "eclipse",
            "mono", "poly", "mega", "quad", "oct",
            "alpha", "beta", "gamma",
            "avert", "obviate", "quell", "disrupt",
            "evoke", "incite", "emanate",
            "manifold", "assembly-drone"
        };
        for (String name : vanillaAircraftUndersides) {
            Fi sprite = zip.child("sprites").child(name + "-underside.png");
            if (!sprite.exists()) throw new AssertionError("Missing vanilla underside sprite " + sprite);
            try (var in = sprite.read()) {
                var img = javax.imageio.ImageIO.read(in);
                if (img == null || !img.getColorModel().hasAlpha()) {
                    throw new AssertionError("Invalid RGBA underside sprite: " + name);
                }
                int maxAlpha = 0;
                for (int y = 0; y < img.getHeight(); y++) {
                    for (int x = 0; x < img.getWidth(); x++) {
                        int a = (img.getRGB(x, y) >>> 24) & 0xFF;
                        if (a > maxAlpha) maxAlpha = a;
                    }
                }
                if (maxAlpha <= 0) throw new AssertionError("Empty underside sprite: " + name);
            }
        }
        String[] modAircraft = {
            "centaurea", "equinox", "frontier-equinox", "frontier-saiun",
            "glint", "lilium", "lycoris", "nelumbo",
            "plantago", "prelude", "skim", "su-47"
        };
        for (String name : modAircraft) {
            if (zip.child("sprites").child(name + "-underside.png").exists()
                || zip.child("sprites").child(name + "-underside-shadow.png").exists()) {
                throw new AssertionError("Mod aircraft must not bundle default underside texture: " + name);
            }
        }
        System.out.println("[PASS] Verified " + vanillaAircraftUndersides.length + " vanilla aircraft underside sprites in JAR");
        if (generatedCount != 0) {
            throw new AssertionError("Unexpected generated/ entries found in JAR: " + generatedCount);
        }
        if (loaded.state != Mods.ModState.enabled) {
            throw new AssertionError("Unexpected mod state: " + loaded.state);
        }
    }

    private static void assertAdjacent(arc.struct.Seq<mindustry.world.Block> allBlocks, String... exactNames) {
        int start = allBlocks.indexOf(b -> exactNames[0].equals(b.name));
        if (start < 0) {
            throw new AssertionError("Missing anchor block: " + exactNames[0]);
        }
        for (int i = 1; i < exactNames.length; i++) {
            int expected = start + i;
            if (expected >= allBlocks.size) {
                throw new AssertionError("Block index out of range for " + exactNames[i]);
            }
            String actual = allBlocks.get(expected).name;
            if (!exactNames[i].equals(actual)) {
                throw new AssertionError("Expected " + exactNames[i] + " at index " + expected + " (after " + exactNames[0] + "), got " + actual);
            }
        }
    }
}
