package detunedstring.type;

import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.util.Time;
import detunedstring.entities.units.DetunedMcvUnit;
import mindustry.Vars;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.type.unit.TankUnitType;

/**
 * Dedicated UnitType for MCV mobile core units (aleph, bet, gimel).
 * Adds core unit cap retention, elevated target priority, fog-of-war vision,
 * minimap visibility, and a subtle pulsing core beacon overlay.
 */
public class DetunedMcvUnitType extends TankUnitType {
    public int coreUnitCapBonus = 8;
    public Color coreMarkerColor = Color.valueOf("ffd37f");

    public DetunedMcvUnitType(String name) {
        super(name);
        constructor = DetunedMcvUnit::new;
        drawMinimap = true;
        useUnitCap = false;
    }

    @Override
    public void draw(Unit unit) {
        super.draw(unit);
        if (Vars.headless || unit == null || unit.dead) return;

        float prevZ = Draw.z();
        Draw.z(Layer.groundUnit + 0.5f);
        Draw.blend(Blending.additive);

        float pulse = 0.35f + 0.28f * Mathf.absin(Time.time, 8f, 1f);
        float r = hitSize * 0.68f;
        Color teamCol = unit.team != null ? unit.team.color : coreMarkerColor;

        Draw.color(teamCol, pulse * 0.7f);
        Lines.stroke(1.1f);
        Lines.poly(unit.x, unit.y, 4, r, Time.time * 0.45f);

        Draw.color(coreMarkerColor, pulse * 0.85f);
        Lines.stroke(0.9f);
        Lines.circle(unit.x, unit.y, r * 0.82f);

        if (unit instanceof DetunedMcvUnit mcv && mcv.totalCarriedItems() > 0) {
            float cargoPulse = 0.6f + 0.4f * Mathf.absin(Time.time, 5f, 1f);
            Draw.color(coreMarkerColor, cargoPulse);
            Fill.poly(unit.x, unit.y, 4, 2.3f, 45f);
        }

        Draw.blend();
        Draw.reset();
        Draw.z(prevZ);
    }
}
