package detunedstring.type;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
import arc.util.Time;
import detunedstring.entities.abilities.DiveAbility;
import detunedstring.world.water.WaterSurface;
import mindustry.Vars;
import mindustry.ai.UnitStance;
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
        stances.addUnique(dive);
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
            () -> DiveAbility.detected(unit) ? Color.orange : Color.sky, () -> 1f)).growX().height(18f);
    }

    @Override
    public void draw(Unit unit) {
        if (!DiveAbility.submerged(unit)) {
            super.draw(unit);
            return;
        }
        Team viewer = Vars.player.team();
        if (viewer != unit.team && Vars.state.rules.fog && !Vars.fogControl.isVisible(viewer, unit.x, unit.y)) return;
        boolean covert = DiveAbility.hidden(unit, viewer);
        float z = Draw.z();
        Draw.z(Layer.debris - 0.3f);
        Draw.mixcol(unit.floorOn().mapColor, covert ? 0.76f : 0.48f);
        Draw.color(Color.white, covert ? 0.20f : 0.72f);
        if (covert) {
            // Slightly separated silhouettes diffuse the edge without a render target.
            float offset = 0.38f + Mathf.sin(Time.time, 12f, 0.18f);
            Draw.rect(fullIcon, unit.x - offset, unit.y, unit.rotation - 90f);
            Draw.rect(fullIcon, unit.x + offset, unit.y, unit.rotation - 90f);
        } else {
            Draw.rect(fullIcon, unit.x, unit.y, unit.rotation - 90f);
        }
        Draw.mixcol();
        if (!covert) {
            Draw.z(Layer.groundUnit + 0.1f);
            boolean revealed = DiveAbility.detected(unit);
            Draw.color(revealed ? Color.orange : unit.team.color);
            Lines.stroke(0.7f);
            float y = unit.y + hitSize * 0.65f + 2f;
            if (revealed) {
                Lines.poly(unit.x, y, 4, 2.4f);
                Lines.circle(unit.x, unit.y, hitSize * 0.72f);
            } else {
                for (int s : Mathf.signs) Lines.line(unit.x, y - 1f, unit.x + s * 2f, y + 0.65f);
            }
        }
        Draw.reset();
        Draw.z(z);
    }

    /** Same save/sync layout as UnitWaterMove. The ability carries the state. */
    public static class Submarine extends UnitWaterMove {
        @Override public int classId() { return entityId; }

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
            if (DiveAbility.submerged(this)) type.draw(this);
            else super.draw();
        }
    }
}
