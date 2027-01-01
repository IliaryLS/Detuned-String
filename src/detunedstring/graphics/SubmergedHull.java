package detunedstring.graphics;

import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.Shader;
import arc.math.Interp;
import arc.math.Mathf;
import arc.util.Log;
import arc.util.Time;
import detunedstring.entities.abilities.DiveAbility;
import detunedstring.type.SubmarineUnitType.Submarine;
import mindustry.entities.part.DrawPart;
import mindustry.game.EventType;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.Shaders;

import static mindustry.Vars.*;

/** Composites the hull and sonar outline before the native liquid shader runs. */
public final class SubmergedHull {
    private static final WaterProjection surface = new WaterProjection();
    private static Shader sonar, waterline;
    private static TextureRegion mask;
    private static Submarine boat;
    private static boolean underwater;

    private SubmergedHull() {}

    public static void load() {
        try {
            waterline = new Shaders.LoadShader("detuned-string-dive", "detuned-string-dive") {
                @Override public void apply() {
                    float sign = boat.bowDown() ? 1f : -1f;
                    setUniformf("u_boat", boat.x, boat.y, sign * Mathf.cosDeg(boat.rotation), sign * Mathf.sinDeg(boat.rotation));
                    setUniformf("u_line", line(boat), Time.time * 0.15f, underwater ? 1f : 0f);
                }
            };
            Events.on(EventType.DisposeEvent.class, e -> waterline.dispose());
        } catch (RuntimeException ex) {
            Log.warn("[detuned-string] Using simple submarine transition: @", ex.getMessage());
        }
        try {
            sonar = new Shaders.LoadShader("detuned-string-sonar", "default") {
                @Override public void apply() {
                    setUniformf("u_bounds", mask.u, mask.v, mask.u2, mask.v2);
                    setUniformf("u_step", 2f / mask.texture.width, 2f / mask.texture.height);
                }
            };
            Events.on(EventType.DisposeEvent.class, e -> sonar.dispose());
        } catch (RuntimeException ex) {
            Log.warn("[detuned-string] Using simple sonar outline: @", ex.getMessage());
        }
    }

    public static void queue(Submarine unit) {
        // With animations off the engine replays underwater callbacks directly
        // into each visible liquid layer. Draw once after the floor in that case.
        Runnable hull = () -> draw(unit);
        if (renderer.animateWater && unit.floorOn().cacheLayer.liquid) Drawf.underwater(hull);
        else Draw.draw(Layer.floor + 0.01f, hull);
        if (unit.diveDepth() < 1f && !DiveAbility.hidden(unit, player.team())) {
            Draw.draw(unit.type.groundLayer, () -> exposed(unit));
        }
    }

    private static float line(Submarine unit) {
        TextureRegion hull = unit.type.fullIcon;
        return (0.5f - unit.diveDepth()) * (hull.height * hull.scl() + 4f);
    }

    /** Use the same cut plane as the underwater and exposed sprites, even on reversal. */
    public static void contact(Submarine unit, WaterInteraction water) {
        float depth = unit.diveDepth();
        if (depth <= 0f || depth >= 1f) return;
        float along = unit.bowDown() ? line(unit) : -line(unit);
        float x = unit.x + Mathf.cosDeg(unit.rotation) * along;
        float y = unit.y + Mathf.sinDeg(unit.rotation) * along;
        float load = Mathf.sin(depth * Mathf.pi) * (DiveAbility.submerged(unit) ? 0.68f : -0.84f);
        water.pressure(x, y, unit.hitSize * 0.62f, load);
    }

    private static void exposed(Submarine unit) {
        if (player == null || !unit.isValid() || DiveAbility.hidden(unit, player.team())) return;
        surface.view(player.team());
        if (!surface.visible(unit.x, unit.y)) return;
        if (waterline == null) {
            Draw.alpha(1f - unit.diveDepth());
            Draw.rect(unit.type.fullIcon, unit.x, unit.y, unit.rotation - 90f);
            Draw.reset();
            return;
        }
        boat = unit;
        underwater = false;
        try {
            Draw.shader(waterline);
            unit.type.drawOutline(unit);
            unit.type.drawBody(unit);
            unit.type.drawCell(unit);
            var params = DrawPart.params.set(0f, 0f, 0f, 0f, 0f, 0f, unit.x, unit.y, unit.rotation);
            for (var part : unit.type.parts) part.draw(params);
        } finally {
            Draw.shader();
            Draw.reset();
            boat = null;
        }
        foam(unit);
    }

    // Sample past positions of the waterline. The flecks fan away from both sides
    // without spawning an effect that could linger after the boat leaves sight.
    private static void foam(Submarine unit) {
        float progress = unit.bowDown() ? unit.diveDepth() : 1f - unit.diveDepth();
        float dx = Mathf.cosDeg(unit.rotation), dy = Mathf.sinDeg(unit.rotation);
        TextureRegion hull = unit.type.fullIcon;
        float length = hull.height * hull.scl() + 4f;
        float beam = unit.hitSize * 0.54f;
        for (int side : Mathf.signs) {
            for (int i = 0; i < 14; i++) {
                float start = 0.12f + i * 0.05f + 0.017f * side;
                float age = (progress - start) / 0.21f;
                if (age <= 0f || age >= 1f) continue;
                float size = Mathf.sin(age * Mathf.pi);
                float along = (0.5f - start) * length;
                float across = side * beam * (0.51f + 0.35f * Mathf.sin(start * Mathf.pi)
                    + age * (0.33f + 0.15f * Mathf.sin(4f * i + side)));
                float x = unit.x + dx * along - dy * across;
                float y = unit.y + dy * along + dx * across;
                if (!surface.waterAt(x, y)) continue;
                Draw.color(0.78f, 0.94f, 1f, size * 0.74f);
                Fill.circle(x, y, size * (i % 3 == 0 ? 0.27f : 0.16f));
            }
        }
        Draw.reset();
    }

    private static void draw(Submarine unit) {
        if (player == null || !unit.isValid() || unit.diveDepth() <= 0f) return;
        surface.view(player.team());
        if (!surface.visible(unit.x, unit.y)) return;
        boolean covert = DiveAbility.hidden(unit, player.team());
        boolean detected = DiveAbility.submerged(unit) && DiveAbility.detected(unit);
        float depth = covert ? 1f : Interp.smooth.apply(unit.diveDepth());
        TextureRegion r = unit.type.fullIcon;
        float w = r.width * r.scl(), h = r.height * r.scl(), angle = unit.rotation - 90f;
        try {
            if (detected && sonar == null) {
                Draw.mixcol(Color.scarlet, 1f);
                for (var d : arc.math.geom.Geometry.d8) {
                    surface.draw(r, unit.x + d.x * 0.45f, unit.y + d.y * 0.45f, w, h, angle);
                }
            }
            Draw.mixcol(unit.floorOn().mapColor, covert ? 0.76f : 0.22f + depth * 0.26f);
            Draw.color(Color.white, covert ? 0.20f : detected && sonar == null ? 1f : 0.93f - depth * 0.21f);
            if (covert) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    surface.draw(r, unit.x + sign * 0.38f, unit.y, w, h, angle);
                }
            } else if (unit.diveDepth() < 1f && waterline != null) {
                boat = unit;
                underwater = true;
                try {
                    Draw.shader(waterline);
                    surface.draw(r, unit.x, unit.y, w, h, angle);
                } finally {
                    Draw.shader();
                    boat = null;
                }
            } else {
                surface.draw(r, unit.x, unit.y, w, h, angle);
            }
            if (detected && sonar != null) {
                Draw.mixcol();
                Draw.color(1f, 0.24f, 0.29f, 0.98f);
                mask = r;
                Draw.shader(sonar);
                surface.draw(r, unit.x, unit.y, w, h, angle);
            }
        } finally {
            if (mask != null) {
                Draw.shader();
                mask = null;
            }
            Draw.reset();
        }
    }
}
