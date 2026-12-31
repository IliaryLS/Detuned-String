package detunedstring;

import arc.files.Fi;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.struct.StringMap;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.ctype.ContentType;
import mindustry.ctype.MappableContent;
import mindustry.game.Rules;
import mindustry.io.SaveFileReader;
import mindustry.io.SaveIO;
import mindustry.io.SaveOptions;
import mindustry.mod.Mods;
import mindustry.type.Planet;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock;

import java.io.File;
import java.util.regex.Pattern;

/**
 * Migrates the 4 AtomicStates campaign maps into clean native DetunedString .msav assets:
 * - Remaps all legacy dp-* content references to detuned-string-*
 * - Strips all embedded DataPatcher patches and asset blobs
 * - Removes redundant system WPs (entangle, mcv, doralia, scathe anti-missile, tech-unlock/ban, block-replace)
 * - Recompiles kept map-specific story/choreography/enemy WPs with updated detuned-string-* references
 */
public class CampaignMapMigrator {
    private static final Pattern DP_PREFIX = Pattern.compile("(?<![A-Za-z0-9_])dp-(?=[A-Za-z0-9])");

    private static class MapSpec {
        final String outName;
        final String displayName;
        final String description;
        final String srcPath;
        final ObjectSet<Long> removeCoords;

        MapSpec(String outName, String displayName, String description, String srcPath, int[]... removeXY) {
            this.outName = outName;
            this.displayName = displayName;
            this.description = description;
            this.srcPath = srcPath;
            this.removeCoords = new ObjectSet<>();
            for (int[] xy : removeXY) {
                removeCoords.add(pack(xy[0], xy[1]));
            }
        }
    }

    private static long pack(int x, int y) {
        return (((long) x) << 32) | (y & 0xffffffffL);
    }

    private static final MapSpec[] SPECS = {
        new MapSpec(
            "broken-moon-islands",
            "碎月群岛",
            "克罗多南缘浅海群岛，初始登陆与占领战区。",
            "D:/Develop/AtomicStates/dist/legacy-campaign/baseline/A-[sky]Broken Moon [green]Islands [sky]碎月[green]群岛.msav",
            // Tech-unlock/ban WP, legacy scathe anti-missile, assimilation WP, legacy DP block-replace WP
            new int[]{376, 364}, new int[]{374, 364}, new int[]{377, 363}, new int[]{375, 364}
        ),
        new MapSpec(
            "after-the-ebb",
            "退潮以后",
            "紧邻碎月群岛东侧的退潮海湾，衔接到蚀月沙洲的过渡战区。",
            "D:/Develop/AtomicStates/dist/release-331/maps/退潮以后.msav",
            // MCV core/display, Doralia ecology/mining, Entangle logistics/operator
            new int[]{262, 87}, new int[]{262, 88},
            new int[]{261, 90}, new int[]{262, 90},
            new int[]{303, 118}, new int[]{306, 118}
        ),
        new MapSpec(
            "eclipse-shoal",
            "蚀月沙洲",
            "克罗多赤道浅海沙洲，揭示多诺莉安起源与同化危机。",
            "D:/Develop/AtomicStates/dist/wp-packets-review/snapshot/A-蚀月沙洲-原子物态DP战役测试(81%).msav",
            // MCV logic, Doralia ecology, Scathe anti-missile
            new int[]{45, 496}, new int[]{48, 497}, new int[]{49, 497}
        ),
        new MapSpec(
            "everlasting-city",
            "恒存城",
            "克罗多主大陆东岸的旧城海湾，揭示星球历史与天穹环断环遗迹。",
            "D:/Develop/AtomicStates/dist/release-331/maps/S-恒存城-世处替换版.msav",
            // MCV core/display, Entangle logistics/operator, Scathe anti-missile, Doralia ecology/mining
            new int[]{0, 0}, new int[]{0, 1}, new int[]{1, 1},
            new int[]{2, 1}, new int[]{5, 1},
            new int[]{0, 2}, new int[]{1, 2}
        )
    };

    public static void main(String[] args) throws Exception {
        String jarPath = args[0];
        String outDir = args.length > 1 ? args[1] : "D:/Develop/DetunedString/assets/maps";

        Mods.LoadedMod loaded = HeadlessTestEnv.bootstrap(new File(jarPath), "headless-map-migrate-data");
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
        registerDpFallbacks(loaded);

        Planet chorda = Vars.content.planet("detuned-string-chorda");
        File outFolder = new File(outDir);
        outFolder.mkdirs();

        for (MapSpec spec : SPECS) {
            migrateOne(spec, new File(outFolder, spec.outName + ".msav"), chorda);
        }
    }

    private static void registerDpFallbacks(Mods.LoadedMod loaded) {
        for (ContentType type : ContentType.all) {
            Seq<?> list = Vars.content.getBy(type);
            if (list == null) continue;
            for (Object obj : list) {
                if (obj instanceof MappableContent mc && mc.minfo != null && mc.minfo.mod == loaded && mc.name.startsWith("detuned-string-")) {
                    String dpName = "dp-" + mc.name.substring("detuned-string-".length());
                    SaveFileReader.fallback.put(dpName, mc.name);
                }
            }
        }
    }

    private static void migrateOne(MapSpec spec, File outFile, Planet chorda) {
        File src = new File(spec.srcPath);
        if (!src.isFile()) {
            throw new IllegalStateException("Missing source map: " + spec.srcPath);
        }
        HeadlessTestEnv.resetWorld(16, 16);
        Vars.state.rules = new Rules();
        SaveIO.load(new Fi(src));

        int removedWps = 0;
        int remappedWps = 0;
        int keptWps = 0;

        Seq<Tile> toRemove = new Seq<>();
        for (Tile t : Vars.world.tiles) {
            if (t.build instanceof LogicBlock.LogicBuild lb && t.isCenter()) {
                if (spec.removeCoords.contains(pack(t.x, t.y))) {
                    toRemove.add(t);
                    continue;
                }
                keptWps++;
                String code = lb.code == null ? "" : lb.code;
                if (DP_PREFIX.matcher(code).find()) {
                    String updated = DP_PREFIX.matcher(code).replaceAll("detuned-string-");
                    lb.updateCode(updated);
                    remappedWps++;
                }
            }
        }
        for (Tile t : toRemove) {
            t.setBlock(Blocks.air);
            removedWps++;
        }

        // Strip all legacy DataPatcher patches & asset blobs
        Vars.state.data.reloadPatches(new Seq<>());
        Vars.state.rules.planet = chorda;
        Vars.state.rules.tags.remove("patches");

        StringMap tags = new StringMap();
        tags.put("name", spec.displayName);
        tags.put("description", spec.description);
        tags.put("author", "Detuned String");
        tags.put("width", String.valueOf(Vars.world.width()));
        tags.put("height", String.valueOf(Vars.world.height()));

        SaveOptions opts = new SaveOptions();
        opts.embedAssets = false;
        opts.extraTags = tags;

        SaveIO.write(new Fi(outFile), opts);

        System.out.printf("[MIGRATED] %s (%dx%d) -> %s (size=%d bytes, removedWPs=%d, keptWPs=%d, remappedWPs=%d)%n",
            spec.outName, Vars.world.width(), Vars.world.height(), outFile.getAbsolutePath(),
            outFile.length(), removedWps, keptWps, remappedWps);
    }
}
