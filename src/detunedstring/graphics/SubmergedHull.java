package detunedstring.graphics;

import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.Shader;
import arc.util.Log;
import detunedstring.entities.abilities.DiveAbility;
import mindustry.game.EventType;
import mindustry.gen.Unit;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.Shaders;

import static mindustry.Vars.*;

/** Composites the hull and sonar outline before the native liquid shader runs. */
public final class SubmergedHull {
    private static final WaterProjection surface = new WaterProjection();
    private static Shader sonar;
    private static TextureRegion mask;

    private SubmergedHull() {}

    public static void load() {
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

    public static void queue(Unit unit) {
        // With animations off the engine replays underwater callbacks directly
        // into each visible liquid layer. Draw once after the floor in that case.
        Runnable hull = () -> draw(unit);
        if (renderer.animateWater && unit.floorOn().cacheLayer.liquid) Drawf.underwater(hull);
        else Draw.draw(Layer.floor + 0.01f, hull);
    }

    private static void draw(Unit unit) {
        if (player == null || !unit.isValid() || !DiveAbility.submerged(unit)) return;
        surface.view(player.team());
        if (!surface.visible(unit.x, unit.y)) return;
        boolean covert = DiveAbility.hidden(unit, player.team());
        boolean detected = DiveAbility.detected(unit);
        TextureRegion r = unit.type.fullIcon;
        float w = r.width * r.scl(), h = r.height * r.scl(), angle = unit.rotation - 90f;
        try {
            if (detected && sonar == null) {
                Draw.mixcol(Color.scarlet, 1f);
                for (var d : arc.math.geom.Geometry.d8) {
                    surface.draw(r, unit.x + d.x * 0.45f, unit.y + d.y * 0.45f, w, h, angle);
                }
            }
            Draw.mixcol(unit.floorOn().mapColor, covert ? 0.76f : 0.48f);
            Draw.color(Color.white, covert ? 0.20f : detected && sonar == null ? 1f : 0.72f);
            if (covert) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    surface.draw(r, unit.x + sign * 0.38f, unit.y, w, h, angle);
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
