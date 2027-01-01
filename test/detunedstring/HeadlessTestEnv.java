package detunedstring;

import arc.Core;
import arc.Events;
import arc.Settings;
import arc.files.Fi;
import arc.graphics.g2d.TextureAtlas;
import arc.graphics.g2d.TextureRegion;
import arc.mock.MockApplication;
import arc.mock.MockFiles;
import arc.util.Time;
import mindustry.Vars;
import mindustry.ai.BlockIndexer;
import mindustry.ai.ControlPathfinder;
import mindustry.ai.Pathfinder;
import mindustry.content.Blocks;
import mindustry.core.ContentLoader;
import mindustry.core.FileTree;
import mindustry.core.GameState;
import mindustry.core.World;
import mindustry.entities.EntityCollisions;
import mindustry.game.EventType;
import mindustry.game.Teams;
import mindustry.gen.Groups;
import mindustry.graphics.CacheLayer;
import mindustry.logic.GlobalVars;
import mindustry.mod.Mods;
import mindustry.net.Net;
import mindustry.world.Tile;
import mindustry.world.Tiles;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Shared headless Mindustry v160.8 test bootstrap and world reset helper.
 */
public final class HeadlessTestEnv {
    private HeadlessTestEnv() {}

    public static Mods.LoadedMod bootstrap(File jarFile, String dataDirName) throws Exception {
        File tempData = new File(jarFile.getParentFile(), dataDirName);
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
        Vars.collisions = new EntityCollisions();
        Vars.indexer = new BlockIndexer();
        Vars.pathfinder = new Pathfinder();
        Vars.controlPath = new ControlPathfinder();
        Groups.init();
        CacheLayer.init();

        Vars.mods.load();
        Vars.content.createBaseContent();
        Vars.content.createModContent();
        Vars.content.init();
        Events.fire(new EventType.ContentInitEvent());

        Mods.LoadedMod loaded = Vars.mods.locateMod(DetunedStringMod.MOD_NAME);
        if (loaded == null || loaded.hasContentErrors()) {
            throw new AssertionError("Mod must load with 0 content errors");
        }
        return loaded;
    }

    /** Add the real v160.8 map, rules and save services to the minimal test world. */
    public static void initSaveServices() {
        Core.settings.setJson(mindustry.io.JsonIO.json);
        Vars.waves = new mindustry.game.Waves();
        Vars.logic = new mindustry.core.Logic();
        Vars.netServer = new mindustry.core.NetServer();
        Vars.maps = new mindustry.maps.Maps();
        Vars.customMapDirectory = Vars.dataDirectory.child("maps");
        Vars.saveDirectory = Vars.dataDirectory.child("saves");
        Vars.tmpDirectory = Vars.dataDirectory.child("tmp");
        Vars.mapPreviewDirectory = Vars.dataDirectory.child("previews");
        Vars.assetCacheDirectory = Vars.dataDirectory.child("assetCache");
        Vars.customMapDirectory.mkdirs();
        Vars.saveDirectory.mkdirs();
        Vars.tmpDirectory.mkdirs();
        Vars.mapPreviewDirectory.mkdirs();
        Vars.assetCacheDirectory.mkdirs();
        Vars.assetCache = new mindustry.mod.DataAssetCache();
        Vars.spawner = new mindustry.ai.WaveSpawner();
        Vars.fogControl = new mindustry.game.FogControl();
        Vars.universe = new mindustry.game.Universe();
        Vars.schematics = new mindustry.game.Schematics();
    }

    public static void resetWorld(int w, int h) {
        Groups.clear();
        Vars.state.teams = new Teams();
        Vars.state.rules.unitCap = 32;
        Time.delta = 1f;
        Vars.world.tiles = new Tiles(w, h);
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                Vars.world.tiles.set(x, y, new Tile(x, y, Blocks.stone, Blocks.air, Blocks.air));
            }
        }
        Events.fire(new EventType.WorldLoadEvent());
        Vars.state.set(GameState.State.playing);
    }
}
