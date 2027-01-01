package detunedstring;

import arc.files.Fi;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.struct.StringMap;
import arc.util.io.CounterInputStream;
import detunedstring.world.doralia.DoraliaSystem;
import detunedstring.world.campaign.BrokenMoonMap;
import detunedstring.world.campaign.EbbMap;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Rules;
import mindustry.io.SaveIO;
import mindustry.io.SaveOptions;
import mindustry.type.Planet;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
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
        final String legacyFilename;
        final ObjectSet<Long> removeCoords;

        MapSpec(String outName, String displayName, String description, String legacyFilename, int[]... removeXY) {
            this.outName = outName;
            this.displayName = displayName;
            this.description = description;
            this.legacyFilename = legacyFilename;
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
            "摧毁敌方核心，夺取科技。摧毁全部 15 座敌方核心后占领群岛。",
            "A-[sky]Broken Moon [green]Islands [sky]碎月[green]群岛.msav",
            // Tech-unlock/ban WP, legacy scathe anti-missile, assimilation WP, legacy DP block-replace WP
            new int[]{376, 364}, new int[]{374, 364}, new int[]{377, 363}, new int[]{375, 364}
        ),
        new MapSpec(
            "after-the-ebb",
            "退潮以后",
            "从南堤向东飞往隔离岛，在西舱完成同化对照实验。全岛开放后可自由建设或前往蚀月沙洲。",
            "退潮以后.msav",
            // MCV core/display, Doralia ecology/mining, Entangle logistics/operator
            new int[]{262, 87}, new int[]{262, 88},
            new int[]{261, 90}, new int[]{262, 90},
            new int[]{303, 118}, new int[]{306, 118}
        ),
        new MapSpec(
            "eclipse-shoal",
            "蚀月沙洲",
            "克罗多赤道浅海沙洲，揭示多诺莉安起源与同化危机。",
            "A-蚀月沙洲-原子物态DP战役测试(81%).msav",
            // MCV logic, Doralia ecology, Scathe anti-missile
            new int[]{45, 496}, new int[]{48, 497}, new int[]{49, 497}
        ),
        new MapSpec(
            "everlasting-city",
            "恒存城",
            "克罗多主大陆东岸的旧城海湾，揭示星球历史与天穹环断环遗迹。",
            "S-恒存城-世处替换版.msav",
            // MCV core/display, Entangle logistics/operator, Scathe anti-missile, Doralia ecology/mining
            new int[]{0, 0}, new int[]{0, 1}, new int[]{1, 1},
            new int[]{2, 1}, new int[]{5, 1},
            new int[]{0, 2}, new int[]{1, 2}
        )
    };

    public static void main(String[] args) throws Exception {
        String jarPath = args[0];
        File sources = new File(args.length > 2 ? args[2] : "assets/maps");
        File outFolder = new File(args.length > 1 ? args[1] : "assets/maps");
        HeadlessTestEnv.bootstrap(new File(jarPath), "headless-map-migrate-data");
        HeadlessTestEnv.initSaveServices();

        Planet chorda = Vars.content.planet("detuned-string-chorda");
        outFolder.mkdirs();
        for (MapSpec spec : SPECS) {
            File src = new File(sources, spec.outName + ".msav");
            if (!src.isFile()) src = new File(sources, spec.legacyFilename);
            migrateOne(spec, src, new File(outFolder, spec.outName + ".msav"), chorda);
        }
    }

    // Remap before loading the world. SaveFileReader.fallback only handles blocks,
    // and clearing patches after load is too late for rules, items, waves and units.
    private static String remap(String value) {
        return DP_PREFIX.matcher(value).replaceAll("detuned-string-")
            .replace("detuned-string-AtomicStates", "detuned-string-campaign-emblem")
            .replace("detuned-string-inverted-copper-conduit", "detuned-string-copper-junction")
            .replace("detuned-string-copper-conduit", "detuned-string-copper-junction");
    }

    private static void loadNative(File src) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (var counter = new CounterInputStream(SaveIO.getStream(new Fi(src)));
             var in = new DataInputStream(counter);
             var out = new DataOutputStream(buffer)) {
            SaveIO.readHeader(in);
            int version = in.readInt();
            var format = SaveIO.getSaveWriter(version);
            if (version < 12 || format == null) throw new IOException("Unsupported campaign format " + version);
            out.write(SaveIO.header);
            out.writeInt(version);

            format.readRegion("meta", in, counter, data -> {
                StringMap meta = format.readStringMap(data);
                meta.put("rules", remap(meta.get("rules", "{}")));
                meta.remove("patches");
                meta.remove("hasExternalAssets");
                format.writeRegion("meta", out, dest -> format.writeStringMap(dest, meta));
            });

            // These four source maps ship their entire DP package in this region.
            // Skip it before DataManager can register duplicate content or query the cache.
            in.skipNBytes(in.readInt());
            if (Vars.state.data.getAllAssets().any()) throw new IOException("Expected a clean migration world");
            format.writeRegion("patches", out, dest -> format.writeDataPatches(dest, false));

            // Preserve every slot, including aliases. The following regions address them by index.
            format.readRegion("content", in, counter, data -> format.writeRegion("content", out, dest -> {
                int types = data.readUnsignedByte();
                dest.writeByte(types);
                for (int i = 0; i < types; i++) {
                    dest.writeByte(data.readByte());
                    int count = data.readUnsignedShort();
                    dest.writeShort(count);
                    for (int j = 0; j < count; j++) dest.writeUTF(remap(data.readUTF()));
                }
            }));
            in.transferTo(out);
        }
        SaveIO.load(new ByteArrayInputStream(buffer.toByteArray()), Vars.world.context);
    }

    private static void migrateOne(MapSpec spec, File src, File outFile, Planet chorda) throws IOException {
        if (!src.isFile()) {
            throw new IllegalStateException("Missing source map: " + src);
        }
        Vars.logic.reset();
        HeadlessTestEnv.resetWorld(16, 16);
        Vars.state.rules = new Rules();
        loadNative(src);

        // Convert before counting retained processors. The campaign conversion also removes
        // the five obsolete event scripts left by the earlier native migration.
        int removedWps = spec.outName.equals("broken-moon-islands") ? BrokenMoonMap.convert(Vars.state.rules) : 0;
        if (spec.outName.equals("after-the-ebb")) removedWps += EbbMap.convert(Vars.state.rules);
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
                String updated = remap(code);
                if (!updated.equals(code)) {
                    lb.updateCode(updated);
                    remappedWps++;
                }
            }
        }
        for (Tile t : toRemove) {
            t.setBlock(Blocks.air);
            removedWps++;
        }

        Vars.state.rules.tags.put(DoraliaSystem.TEAM_TAG, Integer.toString(mindustry.game.Team.green.id));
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
