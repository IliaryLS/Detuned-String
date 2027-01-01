package detunedstring.world.campaign;

import arc.math.geom.Geometry;
import arc.math.geom.Intersector;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Tmp;
import detunedstring.DetunedStringMod;
import mindustry.content.Blocks;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.power.BeamNode;
import mindustry.world.blocks.power.PowerNode;

import java.util.Map;

import static java.util.Map.entry;
import static mindustry.Vars.*;

/** One-time conversion shared by the offline map migrator and saves made before #15. */
public final class BrokenMoonMap {
    public static final String version = "detuned-string-moon-layout-v1";
    public static final int lastWave = 80;

    private BrokenMoonMap() {}

    // Archived (375,364) in docs/legacy-wp-scripts/broken-moon-replace.mlog. All footprints
    // match. The old inverted conduit emitted steam to the sides instead of the front.
    private static final Map<String, String> replacements = Map.ofEntries(
        entry("pyrolysis-generator", "plastanium-wall-huge"),
        entry("electric-heater", "thermal-steamgenerator"),
        entry("scrap-wall-huge", "ESalloy-wall-Iliary"),
        entry("plasma-bore", "payload-forward-conveyor"),
        entry("phase-heater", "annealing"),
        entry("basic-assembler-module", "meridian"),
        entry("memory-bank", "stirling-generator"),
        entry("radar", "overdrive-compacted"),
        entry("scrap-wall-gigantic", "spc-thorium-reactor"),
        entry("canvas", "resonance"),
        entry("shockwave-tower", "starweave"),
        entry("tungsten-wall", "lead-wall"),
        entry("reinforced-container", "doralian-melter"),
        entry("carbide-wall", "neat-crystal-thorium-wall"),
        entry("illuminator", "current-generator"),
        entry("heat-reactor", "emagnetic-concentrator"),
        entry("slag-centrifuge", "atomic-transmutator"),
        entry("titan", "cutstream"),
        entry("small-heat-redirector", "spcific-reconstructor"),
        entry("landing-pad", "solar-collector"),
        entry("unit-repair-tower", "heat-exchanger"),
        entry("reinforced-liquid-container", "highpress-tank"),
        entry("reinforced-bridge-conduit", "radioactive-bore"),
        entry("armored-duct", "phonon-waveguide"),
        entry("reinforced-liquid-router", "steam-router"),
        entry("overflow-duct", "copper-junction"),
        entry("underflow-duct", "copper-junction"),
        entry("lustre", "sundial"),
        entry("scathe", "peregrine")
    );

    /** Returns the number of retired processors, for the offline migration report. */
    public static int convert(Rules rules) {
        if (rules.tags.containsKey(version)) return 0;
        if (world.width() != 650 || world.height() != 500) throw new IllegalArgumentException("Unexpected island map");

        Seq<Tile> beams = new Seq<>();
        Seq<Link> wires = new Seq<>();
        int changed = 0, removed = 0;
        for (Tile tile : world.tiles) {
            if (!tile.isCenter() || tile.build == null) continue;
            Block block = tile.block();
            // The old processor erased its sample area after 15 seconds, including a blue Titan.
            if (tile.x >= 1 && tile.x <= 17 && tile.y >= 2 && tile.y <= 16
                && (tile.team() == Team.crux || (tile.x == 11 && tile.y == 9 && block == Blocks.titan))) {
                tile.remove();
                continue;
            }
            if (tile.team() != Team.crux) continue;
            if (block == Blocks.worldProcessor && tile.x >= 373 && tile.x <= 377 && tile.y >= 363 && tile.y <= 364) {
                tile.remove();
                removed++;
                continue;
            }
            if (block == Blocks.beamNode) {
                beams.add(tile);
                continue;
            }
            String name = replacements.get(block.name);
            if (name == null) continue;
            Block next = content.block(DetunedStringMod.name(name));
            if (next == null || next.size != block.size) throw new IllegalStateException("Bad island replacement: " + name);
            Building old = tile.build;
            if (old.power != null && next.hasPower) {
                for (int i = 0; i < old.power.links.size; i++) {
                    Building node = world.build(old.power.links.get(i));
                    if (node != null && node.block instanceof PowerNode) wires.add(new Link(node.tile, tile));
                }
            }
            int rotation = (old.rotation + (block == Blocks.underflowDuct ? 1 : 0)) % 4;
            float health = old.healthf();
            tile.setBlock(next, Team.crux, rotation);
            tile.build.health = health * next.health;
            changed++;
        }

        // Resolve the original beams against the actual machines, not their editor stand-ins.
        for (Tile tile : beams) {
            for (var dir : Geometry.d4) {
                for (int step = 1; step <= ((BeamNode)tile.block()).range; step++) {
                    Building other = world.build(tile.x + step * dir.x, tile.y + step * dir.y);
                    if (other == null) continue;
                    if (other.isInsulated()) break;
                    if (other.team == Team.crux && other.power != null && other.block.connectedPower && !(other.block instanceof PowerNode)) {
                        wires.add(new Link(tile, other.tile));
                        break;
                    }
                }
            }
        }
        for (Tile beam : beams) beam.setBlock(Blocks.powerNode, Team.crux);
        for (Link link : wires) link.connect();
        // These consumers had no power input on their editor stand-ins. Use the adjacent
        // island's own grid. A missing or captured endpoint in an old save stays untouched.
        feed(253, 125, 250, 128);
        feed(244, 132, 247, 132);
        feed(522, 207, 529, 207);
        feed(529, 290, 530, 276);
        feed(320, 324, 322, 326);
        feed(328, 330, 326, 328);
        feed(328, 336, 326, 334);
        feed(320, 333, 322, 335);
        // Existing vanilla consumers also lost conductive neighbours, or relied on auto-linking
        // by the old processor. Keep the supply local to each defense and its own factories.
        feed(281, 101, 278, 99);
        feed(167, 96, 167, 103);
        feed(185, 128, 187, 131);
        feed(277, 129, 282, 137);
        feed(277, 129, 282, 139);
        feed(276, 138, 282, 142);
        feed(142, 149, 151, 146);
        feed(161, 150, 157, 159);
        feed(156, 167, 154, 162);
        feed(145, 171, 146, 172);
        feed(366, 185, 359, 189);
        feed(147, 202, 152, 213);
        feed(130, 225, 118, 225);
        feed(145, 237, 152, 225);
        feed(536, 244, 533, 229);
        feed(145, 256, 143, 256);
        feed(545, 270, 553, 265);
        feed(342, 354, 336, 360);

        // Remove outdated difficulty hints, compatibility notices and the server leaderboard.
        sign(376, 284);
        sign(414, 287);
        sign(544, 206);
        sign(548, 255);
        sign(462, 151);
        sign(541, 202);

        rules.bannedBlocks.removeAll(Seq.with(rules.bannedBlocks).select(b -> b.name.startsWith(DetunedStringMod.MOD_NAME + "-")));
        rules.objectives.clear();
        rules.objectiveFlags.remove("nuke");
        rules.objectiveFlags.remove("warnmeridian");
        rules.winWave = 0;
        rules.attackMode = rules.waves = true;
        rules.initialWaveSpacing = 5f * 60f * 60f;
        rules.waveSpacing = 2f * 60f * 60f;
        rules.spawns.removeAll(g -> g.begin >= lastWave || g.type == content.unit(DetunedStringMod.name("frontier")));
        rules.spawns.each(g -> g.end = Math.min(lastWave - 1, g.end));
        rules.tags.put(version, "1");
        Log.info("[detuned-string] Broken Moon converted @ placeholders and @ beam nodes.", changed, beams.size);
        return removed;
    }

    private static void sign(int x, int y) {
        Tile t = world.tile(x, y);
        if (t.block() == Blocks.message) t.remove();
    }

    private static void feed(int x, int y, int tx, int ty) {
        Building a = world.build(x, y), b = world.build(tx, ty);
        if (a != null && b != null && a.team == Team.crux && b.team == Team.crux && a.block instanceof PowerNode node
            && a.power.links.size < node.maxNodes && b.power != null && b.block.consumesPower) {
            new Link(a.tile, b.tile).connect();
        }
    }

    private record Link(Tile from, Tile to) {
        void connect() {
            var node = (PowerNode)from.block();
            if (from.build.power.links.contains(to.pos()) || to.build.power == null) return;
            if (node.linkValid(from.build, to.build)) {
                link(from, to);
                return;
            }
            // Reuse a relay on crowded islands before adding a new one.
            int x = (from.x + to.x) / 2, y = (from.y + to.y) / 2;
            for (int dx = -10; dx <= 10; dx++) for (int dy = -10; dy <= 10; dy++) {
                Building other = world.build(x + dx, y + dy);
                if (other == null || !(other.block instanceof PowerNode relay) || other.power.links.size + 2 > relay.maxNodes
                    || !relay.linkValid(other, from.build) || !relay.linkValid(other, to.build)) continue;
                link(other.tile, from);
                link(other.tile, to);
                return;
            }
            var small = (PowerNode)Blocks.powerNode;
            for (int r = 0; r <= 6; r++) {
                for (int dx = -r; dx <= r; dx++) for (int dy = -r; dy <= r; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    Tile t = world.tile(x + dx, y + dy);
                    if (t == null || t.block() != Blocks.air || t.floor().isDeep() || t.overlay() == Blocks.spawn) continue;
                    if (!node.overlaps(from, t) || !Intersector.overlaps(Tmp.cr1.set(t.worldx(), t.worldy(),
                        small.laserRange * tilesize), to.block().bounds(to.x, to.y, Tmp.r1))) continue;
                    t.setBlock(small, Team.crux);
                    link(from, t);
                    link(t, to);
                    return;
                }
            }
            Log.warn("[detuned-string] No relay for @ -> @", from, to);
        }

        private static void link(Tile a, Tile b) {
            if (!a.build.power.links.contains(b.pos())) a.build.configured(null, b.pos());
        }
    }
}
