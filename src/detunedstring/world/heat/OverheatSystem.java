package detunedstring.world.heat;

import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.struct.IntFloatMap;
import arc.util.Time;
import mindustry.Vars;
import mindustry.content.Fx;
import mindustry.game.EventType;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.graphics.Layer;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.heat.HeatConductor;
import mindustry.world.blocks.heat.HeatConsumer;
import mindustry.world.blocks.power.PowerGenerator;
import mindustry.world.blocks.power.VariableReactor;
import mindustry.world.blocks.production.HeatCrafter;

/**
 * Global overheat protection & penalty system for heat-consuming buildings.
 * When a heat consumer receives more heat than its rated full-efficiency capacity,
 * it suffers reduced efficiency (timeScale slowdown + efficiency multiplier) and
 * continuous health damage proportional to the excess heat ratio.
 */
public final class OverheatSystem {
    public static final float OVERHEAT_TOLERANCE = 1.02f;
    public static final float EFFICIENCY_PENALTY_FACTOR = 0.65f;
    public static final float MIN_EFFICIENCY_MULTIPLIER = 0.15f;
    public static final float OVERHEAT_SLOWDOWN_DURATION = 12f;

    private static final Color OVERHEAT_COLOR = Color.valueOf("ff5a36");
    private static final IntFloatMap overheated = new IntFloatMap();
    private static boolean eventsRegistered = false;

    private OverheatSystem() {}

    public static void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;

        Events.on(EventType.WorldLoadEvent.class, e -> clearAll());
        Events.on(EventType.ResetEvent.class, e -> clearAll());
        Events.run(EventType.Trigger.update, () -> {
            if (Vars.state == null || !Vars.state.isPlaying() || Vars.state.isPaused()) return;
            if (Vars.net != null && Vars.net.client()) return;
            step();
        });
        Events.run(EventType.Trigger.drawOver, OverheatSystem::drawOver);
    }

    public static void clearAll() {
        overheated.clear();
    }

    /**
     * Returns the exact heat needed for a building to reach full efficiency (its rated heat).
     * Pure heat relays ({@link HeatConductor}) and non-heat consumers return 0.
     */
    public static float computeFullEfficiencyHeat(Building b) {
        if (b == null || b instanceof HeatConductor.HeatConductorBuild) return 0f;

        if (b instanceof HeatCrafter.HeatCrafterBuild) {
            HeatCrafter hc = (HeatCrafter) b.block;
            if (hc.heatRequirement <= 0f) return 0f;
            if (hc.maxEfficiency <= 1f || hc.overheatScale <= 0f) {
                return hc.heatRequirement;
            }
            return hc.heatRequirement + (hc.maxEfficiency - 1f) * hc.heatRequirement / hc.overheatScale;
        }

        if (b instanceof VariableReactor.VariableReactorBuild) {
            VariableReactor vr = (VariableReactor) b.block;
            return Math.max(0f, vr.maxHeat);
        }

        if (b instanceof Turret.TurretBuild) {
            Turret t = (Turret) b.block;
            return t.heatRequirement > 0f ? t.heatRequirement * Math.max(1f, t.maxHeatEfficiency) : 0f;
        }

        if (b instanceof HeatConsumer hc) {
            return Math.max(0f, hc.heatRequirement());
        }

        return 0f;
    }

    /**
     * Returns the current heat received by a building.
     */
    public static float getReceivedHeat(Building b) {
        if (b == null || b instanceof HeatConductor.HeatConductorBuild) return 0f;

        if (b instanceof HeatCrafter.HeatCrafterBuild hc) {
            return hc.heat;
        }

        if (b instanceof VariableReactor.VariableReactorBuild vr) {
            return vr.heat;
        }

        if (b instanceof Turret.TurretBuild tb) {
            Turret t = (Turret) b.block;
            return t.heatRequirement > 0f ? tb.heatReq : 0f;
        }

        if (b instanceof HeatConsumer hc) {
            float[] side = hc.sideHeat();
            if (side == null) return 0f;
            float sum = 0f;
            for (float v : side) {
                if (v > 0f) sum += v;
            }
            return sum;
        }

        return 0f;
    }

    /**
     * Runs one overheat evaluation step across all active buildings.
     */
    public static void step() {
        overheated.clear();
        if (Groups.build == null) return;

        for (Building b : Groups.build) {
            if (b == null || b.dead() || !b.isValid()) continue;
            if (b instanceof HeatConductor.HeatConductorBuild) continue;

            float rated = computeFullEfficiencyHeat(b);
            if (rated <= 0f) continue;

            float received = getReceivedHeat(b);
            if (received <= rated * OVERHEAT_TOLERANCE) continue;

            float excess = (received - rated) / Math.max(1f, rated);
            float penalty = Mathf.clamp(1f - excess * EFFICIENCY_PENALTY_FACTOR, MIN_EFFICIENCY_MULTIPLIER, 1f);

            b.applySlowdown(penalty, OVERHEAT_SLOWDOWN_DURATION);
            b.efficiency *= penalty;
            if (b instanceof PowerGenerator.GeneratorBuild gen) {
                gen.productionEfficiency *= penalty;
            }

            float dps = Math.max(4f, b.maxHealth * 0.03f) * Mathf.clamp(excess, 0.05f, 4f);
            b.damageContinuous(dps / 60f);

            overheated.put(b.pos(), excess);
        }
    }

    /**
     * Returns the current overheat excess ratio for a building, or 0 if not overheated.
     */
    public static float getOverheatRatio(Building b) {
        if (b == null) return 0f;
        return overheated.get(b.pos(), 0f);
    }

    public static boolean isOverheated(Building b) {
        return getOverheatRatio(b) > 0f;
    }

    private static void drawOver() {
        if (Vars.headless || overheated.isEmpty() || Vars.world == null || Vars.world.tiles == null) return;

        float prevZ = Draw.z();
        Draw.z(Layer.blockOver + 0.35f);
        float pulse = 0.45f + 0.35f * Mathf.absin(Time.time, 4.5f, 1f);

        for (IntFloatMap.Entry entry : overheated.entries()) {
            Building b = Vars.world.build(entry.key);
            if (b == null || b.dead() || !b.isValid()) continue;

            float excess = entry.value;
            float size = b.block.size * Vars.tilesize;
            float intensity = Mathf.clamp(0.45f + excess * 0.4f, 0.45f, 1f);

            Draw.color(OVERHEAT_COLOR, pulse * intensity);
            Lines.stroke(1.1f + 0.5f * intensity);
            Lines.square(b.x, b.y, size * 0.5f + 0.8f);

            if (Mathf.chanceDelta(0.06f * intensity)) {
                Fx.smoke.at(b.x + Mathf.range(size * 0.32f), b.y + Mathf.range(size * 0.32f), OVERHEAT_COLOR);
            }
        }

        Draw.reset();
        Draw.z(prevZ);
    }
}
