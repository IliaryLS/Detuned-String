package detunedstring.world.campaign;

import arc.Events;
import arc.math.Angles;
import arc.math.geom.Point2;
import arc.util.Time;
import detunedstring.DetunedStringMod;
import detunedstring.content.DetunedSectors;
import mindustry.content.Blocks;
import mindustry.entities.Units;
import mindustry.game.EventType.*;
import mindustry.game.Team;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.UnitType;
import mindustry.world.Tile;
import mindustry.world.blocks.storage.CoreBlock;

import static mindustry.Vars.*;

/** Per-sortie objectives live in the save. Permanent rewards use Mindustry's host research. */
public final class BrokenMoonMission {
    private static final int encounter = 8;
    private static final Point2[] anchorages = {
        new Point2(505, 78), new Point2(553, 55), new Point2(591, 104)
    };
    private static final Point2[] patrols = {
        anchorages[0], new Point2(539, 401), new Point2(141, 397)
    };
    private static float retry;

    private BrokenMoonMission() {}

    public static void registerEvents() {
        Events.on(WorldLoadEndEvent.class, e -> {
            if (inSector() && !net.client()) BrokenMoonMap.convert(state.rules);
        });
        Events.on(WorldLoadEvent.class, e -> {
            retry = 0;
            if (!active() || net.client()) return;
            content.block(DetunedStringMod.name("current-generator")).unlock();
            // Recover a pre-migration battle once. Never infer new kills from a team change,
            // temporary removal or a core upgrade in a battle already using native events.
            boolean legacy = !state.rules.tags.containsKey(progress);
            for (MoonTarget target : MoonTarget.all) {
                var b = world.build(target.x(), target.y());
                if (legacy && (b == null || !(b.block instanceof CoreBlock) || b.team != Team.crux)) {
                    state.rules.objectiveFlags.add(target.flag());
                }
                if (destroyed(target)) target.reward().unlock();
            }
            state.rules.tags.put(progress, "1");
            boolean won = remaining() == 0 && Team.crux.cores().isEmpty();
            state.rules.attackMode = !won;
            state.rules.waves = !won && state.wave <= BrokenMoonMap.lastWave;
            state.rules.winWave = 0;
            // SectorInfo.write can override the rules after WorldLoadEvent on save reload.
            var info = state.getSector().info;
            info.attack = state.rules.attackMode;
            info.waves = state.rules.waves;
            info.winWave = 0;
            info.waveSpacing = state.rules.waveSpacing;
            if (won) {
                info.wasCaptured = true;
                DetunedSectors.afterTheEbb.unlock();
            } else if (legacy) {
                for (int i = 1; i <= MoonTarget.all.size() - remaining(); i++) enableGarrison(i);
            }
        });
        Events.on(BlockDestroyEvent.class, e -> {
            if (!active() || net.client() || !state.isGame() || state.gameOver || !state.rules.attackMode
                || e.tile.team() != Team.crux || !(e.tile.block() instanceof CoreBlock)) return;
            for (MoonTarget target : MoonTarget.all) {
                if (target.x() != e.tile.x || target.y() != e.tile.y || destroyed(target)) continue;
                Call.setFlag(target.flag(), true);
                target.reward().unlock();
                int count = MoonTarget.all.size() - remaining();
                enableGarrison(count);
                // BlockDestroyEvent precedes tile removal and the engine's capture check.
                if (count == encounter) deployCarrier(false);
                break;
            }
        });
        Events.run(Trigger.update, () -> {
            if (!active() || net.client() || !state.isPlaying() || state.gameOver || !state.rules.attackMode) return;
            if (carrier().unlockedHost() || remaining() > MoonTarget.all.size() - encounter) return;
            if ((retry -= Time.delta) <= 0f) deployCarrier(false);
        });
        Events.on(WaveEvent.class, e -> {
            if (!active() || net.client() || !state.rules.attackMode || !state.rules.waves) return;
            int wave = state.wave - 1;
            if (wave > 0 && wave % 5 == 0 && wave <= BrokenMoonMap.lastWave) {
                UnitType sub = content.unit(DetunedStringMod.name("cyanonorm"));
                if (Team.crux.data().countType(sub) < 3) launch(sub, patrols, wave / 5);
            }
            if (wave >= BrokenMoonMap.lastWave) {
                state.rules.waves = false;
                if (net.server()) Call.setRules(state.rules);
            }
        });
        Events.on(SectorCaptureEvent.class, e -> {
            if (net.client() || DetunedSectors.brokenMoonIslands == null || e.sector != DetunedSectors.brokenMoonIslands.sector) return;
            DetunedSectors.afterTheEbb.unlock();
            e.sector.info.attack = e.sector.info.waves = false;
        });
    }

    private static final String progress = "detuned-string-moon-progress-v1";

    private static boolean inSector() {
        return DetunedSectors.brokenMoonIslands != null && state.rules.sector == DetunedSectors.brokenMoonIslands.sector
            && !state.isEditor() && world.width() == 650 && world.height() == 500;
    }

    public static boolean active() {
        return inSector() && state.rules.tags.containsKey(BrokenMoonMap.version);
    }

    public static UnitType carrier() { return content.unit(DetunedStringMod.name("frontier")); }

    public static boolean destroyed(MoonTarget target) {
        return state.rules.objectiveFlags.contains(target.flag());
    }

    public static int remaining() {
        int left = 0;
        for (MoonTarget target : MoonTarget.all) if (!destroyed(target)) left++;
        return left;
    }

    // These switches were wired to the removed technology processor. Never claim rebuilt
    // factories on player islands. The extra fifth-core fleet and scripted strike are retired.
    private static void enableGarrison(int count) {
        switch (count) {
            case 1 -> enable(423, 343, Blocks.airFactory);
            case 2 -> {
                enable(363, 52, Blocks.navalFactory);
                enable(366, 52, Blocks.navalFactory);
            }
            case 3 -> {
                var door = world.build(541, 254);
                if (door != null && door.team == Team.crux && door.block == Blocks.door && !Boolean.TRUE.equals(door.config())) {
                    door.configureAny(true);
                }
            }
            case 4 -> enable(550, 211, Blocks.exponentialReconstructor);
            case 7 -> enable(225, 171, Blocks.exponentialReconstructor);
        }
    }

    private static void enable(int x, int y, mindustry.world.Block block) {
        var build = world.build(x, y);
        if (build != null && build.team == Team.crux && build.block == block) build.enabled = true;
    }

    public static boolean canTrial() {
        return active() && !net.client() && state.isGame() && !state.gameOver && !state.rules.attackMode
            && !state.rules.waves && state.getSector().info.wasCaptured && remaining() == 0
            && Team.crux.cores().isEmpty() && !carrier().unlockedHost();
    }

    public static boolean trial() {
        return canTrial() && deployCarrier(true);
    }

    private static boolean deployCarrier(boolean trial) {
        UnitType type = carrier();
        if (type.unlockedHost()) return false;
        retry = 60f;
        Unit ship = launch(type, anchorages, 0);
        if (ship == null) return false;
        type.unlock();
        // Withdraw without the carrier's lethal destruction effects or a single weapon tick.
        if (trial) Call.unitDespawn(ship);
        return true;
    }

    private static Unit launch(UnitType type, Point2[] waters, int start) {
        if (type.isBanned() || !Units.canCreate(Team.crux, type)) return null;
        int radius = (int)Math.ceil(type.hitSize / (2f * tilesize));
        for (int i = 0; i < waters.length; i++) {
            Point2 p = waters[(start + i) % waters.length];
            if (!clear(p, radius)) continue;
            Unit unit = type.spawn(Team.crux, p.x * tilesize, p.y * tilesize, Angles.angle(p.x, p.y, 386, 283));
            if (unit.isValid() && unit.team == Team.crux && unit.type == type) return unit;
            if (unit.isAdded()) Call.unitDespawn(unit);
        }
        return null;
    }

    private static boolean clear(Point2 p, int radius) {
        for (int x = p.x - radius; x <= p.x + radius; x++) {
            for (int y = p.y - radius; y <= p.y + radius; y++) {
                Tile t = world.tile(x, y);
                if (t == null || !t.floor().isDeep() || t.block() != Blocks.air) return false;
            }
        }
        // Query live units here. A ship added earlier this tick may not be indexed yet.
        return !Groups.unit.contains(u -> !u.isFlying() && u.within(p.x * tilesize, p.y * tilesize,
            radius * tilesize + u.hitSize / 2f));
    }
}
