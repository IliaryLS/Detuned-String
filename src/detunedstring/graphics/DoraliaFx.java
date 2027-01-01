package detunedstring.graphics;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Interp;
import arc.struct.Seq;
import arc.util.Time;
import mindustry.Vars;
import mindustry.entities.Effect;
import mindustry.gen.Call;
import mindustry.graphics.Layer;

/**
 * Lightweight native visuals for Doralia Tiberium ecology, assimilation, healing arcs, and leaps.
 */
public final class DoraliaFx {
    public static void load() {}

    public static final Color COLOR_WAVE = Color.valueOf("76ff5a");
    public static final Color COLOR_LIGHT = Color.valueOf("b8ff7d");
    public static final Color COLOR_DEEP = Color.valueOf("34bd4b");
    public static final Color COLOR_DISSOLVE = Color.valueOf("f8ff86");
    public static final Color COLOR_LEAP = Color.valueOf("a6ff4d");
    public static final Color COLOR_SEEP = Color.valueOf("8dff66");

    public static final Effect assimilationWave = new Effect(22f, e -> {
        Draw.color(e.color, Color.white, e.fin() * 0.25f);
        Lines.stroke(1.8f * e.fout());
        float rad = Math.max(1f, e.rotation) * Vars.tilesize * (0.4f + e.fin(Interp.pow2Out) * 1.15f);
        Lines.circle(e.x, e.y, rad);
    });

    public static final Effect crystalPulse = new Effect(18f, e -> {
        Draw.color(e.color, Color.white, e.fin() * 0.3f);
        Lines.stroke(1.5f * e.fout());
        float rad = Math.max(1f, e.rotation) * Vars.tilesize * (0.35f + e.fin(Interp.pow2Out) * 0.9f);
        Lines.square(e.x, e.y, rad, 45f + e.fin() * 25f);
    });

    private static final Seq<CrystalBeam> beams = new Seq<>();
    private static final int MAX_BEAMS = 48;

    private DoraliaFx() {}

    public static void playEffect(Effect effect, float x, float y, float rotation, Color color) {
        if (Vars.net.server()) {
            Call.effect(effect, x, y, rotation, color);
        } else if (!Vars.headless) {
            effect.at(x, y, rotation, color);
        }
    }

    public static void recordBeam(float x1, float y1, float x2, float y2, Color color) {
        if (Vars.headless) return;
        if (beams.size >= MAX_BEAMS) {
            beams.remove(0);
        }
        beams.add(new CrystalBeam(x1, y1, x2, y2, Time.time, 18f, color.cpy()));
    }

    public static void drawBeams() {
        if (Vars.headless || beams.isEmpty()) return;
        float now = Time.time;
        Draw.z(Layer.effect - 0.1f);
        for (int i = beams.size - 1; i >= 0; i--) {
            CrystalBeam b = beams.get(i);
            float prog = (now - b.startTime) / b.duration;
            if (prog >= 1f || prog < 0f) {
                beams.remove(i);
                continue;
            }
            Draw.color(b.color);
            Draw.alpha((1f - prog) * 0.6f);
            Lines.stroke(1.3f * (1f - prog * 0.45f));
            Lines.line(b.x1, b.y1, b.x2, b.y2);
        }
        Draw.reset();
    }

    public static void clearBeams() {
        beams.clear();
    }

    private static final class CrystalBeam {
        final float x1, y1, x2, y2;
        final float startTime, duration;
        final Color color;

        CrystalBeam(float x1, float y1, float x2, float y2, float startTime, float duration, Color color) {
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
            this.startTime = startTime;
            this.duration = duration;
            this.color = color;
        }
    }
}
