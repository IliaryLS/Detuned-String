package detunedstring.world.heat;

import arc.Core;
import arc.Events;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import detunedstring.DetunedStringMod;
import detunedstring.graphics.MeltdownFx;
import detunedstring.world.blocks.heat.DetunedHeatExchanger;
import detunedstring.world.meta.DetunedStats;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.heat.HeatConductor;
import mindustry.world.blocks.heat.HeatConsumer;
import mindustry.world.blocks.power.VariableReactor;
import mindustry.world.blocks.production.HeatCrafter;
import mindustry.world.consumers.Consume;
import mindustry.world.meta.Attribute;
import mindustry.world.meta.StatUnit;
import mindustry.world.meta.Stats;

/** The safety limit is a block attribute, independent of the native efficiency curve. */
public final class OverheatSystem {
    // Register both attributes before the mod JSON and vanilla patches are parsed.
    private static final Attribute meltdownHeat = attribute("meltdown-heat");
    static final Attribute minProductionMultiplier = attribute("min-production-multiplier");
    private static final ObjectSet<Building> consumers = new ObjectSet<>();
    private static final Seq<Building> hot = new Seq<>();
    private static final Rect view = new Rect();
    private static boolean eventsRegistered;

    private OverheatSystem() {}

    private static Attribute attribute(String suffix) {
        String name = DetunedStringMod.name(suffix);
        return Attribute.exists(name) ? Attribute.get(name) : Attribute.add(name);
    }

    public static float meltdownHeat(Block block) {
        return block == null ? 0f : block.attributes.get(meltdownHeat);
    }

    public static void installStats() {
        for (Block block : Vars.content.blocks()) {
            float limit = meltdownHeat(block);
            if (limit == 0f) continue;
            if (!Float.isFinite(limit) || limit < 0f || !(block instanceof HeatCrafter ||
                block instanceof VariableReactor || block instanceof Turret t && t.heatRequirement > 0f)) {
                throw new IllegalArgumentException("Invalid meltdown heat for " + block.name);
            }
            if (block.findConsumer(c -> c instanceof HeatLimit) != null) continue;
            // Keep the fast path for heat-only blocks such as Annealing.
            boolean hasConsumers = block.hasConsumers;
            block.consume(new HeatLimit(block));
            block.reinitializeConsumers();
            block.hasConsumers = hasConsumers;
        }
    }

    // Block.setStats() rebuilds the database on every visit. An ignored consumer contributes
    // a stat without participating in any of the native recipe, efficiency or update lists.
    private static final class HeatLimit extends Consume {
        private final Block block;

        HeatLimit(Block block) {
            this.block = block;
        }

        @Override
        public boolean ignore() {
            return true;
        }

        @Override
        public void display(Stats stats) {
            stats.add(DetunedStats.meltdownHeat, meltdownHeat(block), StatUnit.heatUnits);
        }
    }

    public static void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;

        Events.on(EventType.ResetEvent.class, e -> clearAll());
        Events.on(EventType.WorldLoadEvent.class, e -> {
            clearAll();
            Groups.build.each(OverheatSystem::track);
        });
        Events.on(EventType.TilePreChangeEvent.class, e -> {
            if (e.tile.build != null) consumers.remove(e.tile.build);
        });
        Events.on(EventType.TileChangeEvent.class, e -> track(e.tile.build));
        Events.run(EventType.Trigger.afterGameUpdate, OverheatSystem::step);
        Events.run(EventType.Trigger.drawOver, OverheatSystem::drawOver);
    }

    private static void track(Building b) {
        // Exchangers settle and draw in their own updateTile/draw hooks.
        if (b != null && !(b.block instanceof DetunedHeatExchanger) && meltdownHeat(b.block) > 0f) consumers.add(b);
    }

    public static void clearAll() {
        consumers.clear();
        hot.clear();
    }

    /** Auto supply follows the safe operating point. Preserve demand for unconfigured third-party consumers. */
    public static float computeFullEfficiencyHeat(Building b) {
        if (b == null || b instanceof HeatConductor.HeatConductorBuild) return 0f;
        float limit = meltdownHeat(b.block);
        if (limit > 0f) return limit;
        if (b.block instanceof HeatCrafter hc) {
            if (hc.heatRequirement <= 0f) return 0f;
            if (hc.maxEfficiency <= 1f || hc.overheatScale <= 0f) return hc.heatRequirement;
            return hc.heatRequirement + (hc.maxEfficiency - 1f) * hc.heatRequirement / hc.overheatScale;
        }
        if (b.block instanceof VariableReactor vr) return Math.max(0f, vr.maxHeat);
        if (b.block instanceof Turret t) return Math.max(0f, t.heatRequirement) * Math.max(1f, t.maxHeatEfficiency);
        return b instanceof HeatConsumer hc ? Math.max(0f, hc.heatRequirement()) : 0f;
    }

    public static float getReceivedHeat(Building b) {
        if (b instanceof HeatCrafter.HeatCrafterBuild hc) return hc.heat;
        if (b instanceof VariableReactor.VariableReactorBuild vr) return vr.heat;
        if (b instanceof Turret.TurretBuild tb) return tb.heatReq;
        return 0f;
    }

    public static float getOverheatRatio(Building b) {
        if (b == null) return 0f;
        float limit = meltdownHeat(b.block);
        return limit > 0f ? Math.max(0f, getReceivedHeat(b) - limit) / limit : 0f;
    }

    public static boolean isOverheated(Building b) {
        return getOverheatRatio(b) > 0f;
    }

    /** Sample after the native buildings have read their heat. Damage can remove several buildings at once. */
    public static void step() {
        hot.clear();
        for (Building b : consumers) {
            if (b.isValid() && isOverheated(b)) hot.add(b);
        }
        if (!Vars.net.client()) {
            for (Building b : hot) {
                if (b.isValid()) damage(b, getOverheatRatio(b));
            }
        }
    }

    public static void damage(Building b, float excess) {
        if (excess <= 0f || b.dead || Vars.net.client()) return;
        float dps = Math.max(4f, b.maxHealth * 0.03f) * Mathf.clamp(excess, 0.05f, 4f);
        b.damageContinuous(dps * weatherMultiplier() / 60f);
        if (b.dead) MeltdownFx.rupture(b.x, b.y, b.block.size);
    }

    private static float weatherMultiplier() {
        // Logic.update already sums weather attributes by opacity before updating buildings.
        // Subtract the map's baseline so only weather changes the damage rate.
        float weatherHeat = Attribute.heat.env() - Vars.state.rules.attributes.get(Attribute.heat);
        return Math.max(0.1f, 1f + weatherHeat);
    }

    private static void drawOver() {
        if (Vars.headless || hot.isEmpty()) return;
        Core.camera.bounds(view).grow(Vars.tilesize * 5f);
        for (Building b : hot) {
            if (b.isValid() && view.contains(b.x, b.y) && !b.inFogTo(Vars.player.team())) {
                MeltdownFx.draw(b, getOverheatRatio(b));
            }
        }
    }
}
