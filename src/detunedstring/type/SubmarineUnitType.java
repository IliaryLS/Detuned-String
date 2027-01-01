package detunedstring.type;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
import arc.util.Time;
import detunedstring.entities.abilities.DiveAbility;
import detunedstring.graphics.SubmergedHull;
import detunedstring.graphics.WaterInteraction;
import detunedstring.world.water.WaterSurface;
import mindustry.Vars;
import mindustry.ai.UnitStance;
import mindustry.async.PhysicsProcess;
import mindustry.entities.EntityCollisions;
import mindustry.game.Team;
import mindustry.gen.EntityMapping;
import mindustry.gen.Unit;
import mindustry.gen.UnitWaterMove;
import mindustry.graphics.Layer;
import mindustry.type.UnitType;
import mindustry.ui.Bar;

import static detunedstring.DetunedStringMod.name;

public class SubmarineUnitType extends UnitType {
    public static UnitStance dive;
    public boolean diveOnLaunch;
    private static int entityId = -1;

    public static void register() {
        if (entityId < 0) entityId = EntityMapping.register(name("submarine"), Submarine::new);
        if (dive == null) dive = new UnitStance("dive", "down", null);
    }

    public SubmarineUnitType(String name) {
        super(name);
        constructor = Submarine::new;
    }

    @Override
    public void init() {
        super.init();
        if (!diveOnLaunch) stances.addUnique(dive);
    }

    @Override
    public boolean allowStance(Unit unit, UnitStance stance) {
        return super.allowStance(unit, stance) && (stance != dive ||
            (unit.isValid() && (WaterSurface.deep(unit.tileOn()) || DiveAbility.submerged(unit))));
    }

    @Override
    public boolean targetable(Unit unit, Team team) {
        return super.targetable(unit, team) && !DiveAbility.hidden(unit, team);
    }

    @Override
    public void display(Unit unit, Table table) {
        super.display(unit, table);
        table.row();
        table.add(new Bar(() -> Core.bundle.get("ui.detuned-string-" +
            (!DiveAbility.submerged(unit) ? "surfaced" : DiveAbility.detected(unit) ? "detected" : "submerged")),
            () -> DiveAbility.detected(unit) ? Color.scarlet : Color.sky, () -> 1f)).growX().height(18f);
    }

    /** Switch the wake and the surface shadow when the waterline passes amidships. */
    public static boolean belowSurface(Unit unit) {
        return unit instanceof Submarine boat && boat.diveDepth() >= 0.5f;
    }

    @Override
    public void draw(Unit unit) {
        if (!(unit instanceof Submarine boat) || boat.diveDepth() <= 0f) {
            super.draw(unit);
            return;
        }
        Team viewer = Vars.player.team();
        if (viewer != unit.team && Vars.state.rules.fog && !Vars.fogControl.isVisible(viewer, unit.x, unit.y)) return;
        SubmergedHull.queue(boat);
        if (unit.team == viewer && DiveAbility.submerged(unit) && !DiveAbility.detected(unit)) {
            float z = Draw.z(), stroke = Lines.getStroke();
            Draw.z(Layer.groundUnit + 0.1f);
            Draw.color(unit.team.color, Mathf.clamp(boat.diveDepth() * 3f));
            Lines.stroke(0.7f);
            float y = unit.y + hitSize * 0.65f + 2f;
            for (int s : Mathf.signs) Lines.line(unit.x, y - 1f, unit.x + s * 2f, y + 0.65f);
            Lines.stroke(stroke);
            Draw.reset();
            Draw.z(z);
        }
    }

    /** Same save/sync layout as UnitWaterMove. The ability carries the state. */
    public static class Submarine extends UnitWaterMove implements WaterInteraction.Source {
        // Local presentation only. Save/load and remote arrivals start at their confirmed depth.
        private transient float depth;
        private transient boolean bowDown;

        public float diveDepth() { return depth; }
        public boolean bowDown() { return bowDown; }

        @Override public void contact(WaterInteraction water) {
            SubmergedHull.contact(this, water);
        }

        // Both CoreBlock.playerSpawn and McvRespawn position the boat before this call.
        // Native read/readSync restore the field directly without restarting a launch.
        @Override public void spawnedByCore(boolean value) {
            super.spawnedByCore(value);
            if (value) DiveAbility.launch(this);
        }

        @Override public EntityCollisions.SolidPred solidity() {
            var home = DiveAbility.launchCore(this);
            if (home == null) return super.solidity();
            return (x, y) -> Vars.world.build(x, y) != home && EntityCollisions.waterSolid(x, y);
        }

        @Override public void add() {
            if (!isAdded()) {
                depth = DiveAbility.submerged(this) ? 1f : 0f;
                bowDown = depth == 0f;
            }
            super.add();
        }

        @Override public void update() {
            super.update();
            if (Vars.headless) return;
            boolean diving = DiveAbility.submerged(this);
            // Retain the same pitch on a mid-dive reversal so the exposed end never jumps.
            if (depth == 0f || depth == 1f) bowDown = depth == 0f;
            depth = Mathf.approachDelta(depth, diving ? 1f : 0f, 1f / (diving ? 54f : 42f));
        }

        @Override public int classId() { return entityId; }

        // Physics follows the confirmed dive, even during sonar contact.
        // The animated waterline is client-only and can lag behind it.
        @Override public int collisionLayer() {
            return DiveAbility.submerged(this) ? PhysicsProcess.layerUnderwater : super.collisionLayer();
        }

        @Override public boolean inFogTo(Team viewer) {
            return super.inFogTo(viewer) || DiveAbility.hidden(this, viewer);
        }

        // Clients in sight need a silhouette and torpedoes. Real fog still wins.
        @Override public boolean isSyncHidden(Team viewer) {
            return !isShooting() && super.inFogTo(viewer);
        }

        @Override public boolean displayable() {
            return super.displayable() && (Vars.player == null || !DiveAbility.hidden(this, Vars.player.team()));
        }

        @Override public void draw() {
            if (super.inFogTo(Vars.player.team())) return;
            if (depth > 0f) type.draw(this);
            else super.draw();
        }
    }
}
