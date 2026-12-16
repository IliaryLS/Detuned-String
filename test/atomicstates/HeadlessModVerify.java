package atomicstates;

import arc.Core;
import arc.Events;
import arc.files.Fi;
import arc.files.ZipFi;
import arc.graphics.g2d.TextureAtlas;
import arc.graphics.g2d.TextureRegion;
import arc.mock.MockApplication;
import arc.mock.MockFiles;
import arc.Settings;
import arc.struct.Seq;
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

/**
 * Headless Mindustry v160.8 mod loader verification harness.
 * Loads AtomicStatesMod.jar through Mindustry's real Mods + ContentParser pipeline
 * and fails if any mod error or content parse failure occurs.
 */
public class HeadlessModVerify {
    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: HeadlessModVerify <path-to-AtomicStatesMod.jar>");
        }
        File jarFile = new File(args[0]);
        if (!jarFile.isFile()) {
            throw new IllegalArgumentException("JAR not found: " + jarFile.getAbsolutePath());
        }

        // Set up isolated temporary data directory with our built mod jar inside mods/
        File tempData = new File(jarFile.getParentFile(), "headless-verify-data");
        File modsDir = new File(tempData, "mods");
        modsDir.mkdirs();
        File targetJar = new File(modsDir, jarFile.getName());
        java.nio.file.Files.copy(jarFile.toPath(), targetJar.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);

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

        Mods.LoadedMod loaded = Vars.mods.locateMod(AtomicStatesMod.MOD_NAME);
        if (loaded == null) {
            throw new AssertionError("AtomicStatesMod was not discovered by Vars.mods!");
        }
        System.out.println("Loaded mod: " + loaded.name + " state=" + loaded.state + " enabled=" + loaded.enabled());
        if (loaded.hasContentErrors()) {
            System.err.println("CONTENT ERRORS DETECTED:");
            for (var c : loaded.erroredContent) {
                System.err.println("  ERROR in " + c.getContentType() + "/" + c + ": " + c.minfo.baseError);
                for (String err : c.minfo.mod.meta.name != null ? c.minfo.error.split("\n") : new String[0]) {
                    System.err.println("    " + err);
                }
            }
            throw new AssertionError("Mod had " + loaded.erroredContent.size + " content error(s)!");
        }

        // Count loaded mod content by type
        int blocks = 0, items = 0, liquids = 0, statuses = 0, units = 0, weathers = 0;
        for (var b : Vars.content.blocks()) if (b.minfo.mod == loaded) blocks++;
        for (var i : Vars.content.items()) if (i.minfo.mod == loaded) items++;
        for (var l : Vars.content.liquids()) if (l.minfo.mod == loaded) liquids++;
        for (var s : Vars.content.statusEffects()) if (s.minfo.mod == loaded) statuses++;
        for (var u : Vars.content.units()) if (u.minfo.mod == loaded) units++;
        for (var w : Vars.content.weathers()) if (w.minfo.mod == loaded) weathers++;

        System.out.printf("SUCCESS! Loaded mod content: blocks=%d items=%d liquids=%d statuses=%d units=%d weathers=%d (total=%d)%n",
            blocks, items, liquids, statuses, units, weathers,
            blocks + items + liquids + statuses + units + weathers);

        // Verify sprite coverage inside the JAR for key assets
        ZipFi zip = new ZipFi(new Fi(jarFile));
        int spriteCount = 0;
        Seq<Fi> stack = new Seq<>();
        stack.add(zip.child("sprites"));
        while (!stack.isEmpty()) {
            Fi cur = stack.pop();
            if (!cur.exists()) continue;
            if (cur.isDirectory()) {
                for (Fi ch : cur.list()) stack.add(ch);
            } else if (cur.extension().equalsIgnoreCase("png")) {
                spriteCount++;
            }
        }
        System.out.println("JAR sprites count (excluding generated/): " + spriteCount);
        if (loaded.state != Mods.ModState.enabled) {
            throw new AssertionError("Unexpected mod state: " + loaded.state);
        }
    }
}
