package detunedstring.graphics;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Interp;
import arc.math.Mathf;
import arc.struct.Seq;
import arc.util.Time;
import mindustry.Vars;
import mindustry.entities.Effect;
import mindustry.gen.Call;
import mindustry.graphics.Layer;

/**
 * Lightweight native visuals for Entangle Logistics and Operator Synthesizer.
 */
public final class EntangleFx {
    public static final Color COLOR_PURPLE = Color.valueOf("b67dff");
    public static final Color COLOR_PURPLE_SOFT = Color.valueOf("b67dffaa");
    public static final Color COLOR_YELLOW = Color.valueOf("ffd37f");
    public static final Color COLOR_RED = Color.valueOf("ff6b6b");
    public static final Color COLOR_GRAY = Color.valueOf("989aa4");

    public static final Effect transferPulse = new Effect(18f, e -> {
        Draw.color(COLOR_PURPLE, Color.white, e.fin() * 0.25f);
        Lines.stroke(1.4f * e.fout());
        Lines.square(e.x, e.y, 2f + e.fin(Interp.pow2Out) * 7f, 45f);
    });

    public static final Effect powReward = new Effect(24f, e -> {
        Draw.color(COLOR_PURPLE, Color.white, e.fin() * 0.35f);
        Lines.stroke(1.6f * e.fout());
        Lines.circle(e.x, e.y, 2.8f + e.fin(Interp.pow2Out) * 9f);
        float a = e.fout();
        Draw.alpha(a * 0.8f);
        for (int i = 0; i < 4; i++) {
            float ang = i * 90f + 45f + e.fin() * 35f;
            float dist = 3f + e.fin(Interp.pow2Out) * 10f;
            Fill.square(e.x + Mathf.cosDeg(ang) * dist, e.y + Mathf.sinDeg(ang) * dist, 1.3f * a, ang);
        }
    });

    private static final Seq<TransferBeam> beams = new Seq<>();
    private static final int MAX_BEAMS = 48;

    private EntangleFx() {}

    public static void playEffect(Effect effect, float x, float y) {
        if (Vars.net.server()) {
            Call.effect(effect, x, y, 0f, COLOR_PURPLE);
        } else if (!Vars.headless) {
            effect.at(x, y, 0f, COLOR_PURPLE);
        }
    }

    public static void recordBeam(float x1, float y1, float x2, float y2, Color color) {
        if (Vars.headless) return;
        if (beams.size >= MAX_BEAMS) {
            beams.remove(0);
        }
        beams.add(new TransferBeam(x1, y1, x2, y2, Time.time, 18f, color.cpy()));
    }

    public static void drawBeams() {
        if (Vars.headless || beams.isEmpty()) return;
        float now = Time.time;
        Draw.z(Layer.effect - 0.1f);
        for (int i = beams.size - 1; i >= 0; i--) {
            TransferBeam b = beams.get(i);
            float prog = (now - b.startTime) / b.duration;
            if (prog >= 1f || prog < 0f) {
                beams.remove(i);
                continue;
            }
            float alpha = (1f - prog) * 0.45f;
            Draw.color(b.color);
            Draw.alpha(alpha);
            Lines.stroke(1.1f * (1f - prog * 0.5f));
            Lines.line(b.x1, b.y1, b.x2, b.y2);
        }
        Draw.reset();
    }

    public static void clearBeams() {
        beams.clear();
    }

    /**
     * Draws the soft rotating status diamond matching legacy WP Layer 35 indicator.
     */
    public static void drawStatusDiamond(float x, float y, float radius, float rotation, Color color) {
        if (Vars.headless) return;
        float prevZ = Draw.z();
        Draw.z(Layer.blockOver);
        Draw.color(color);
        Draw.alpha(0.75f);
        Fill.poly(x, y, 4, radius, rotation);
        Draw.color(Color.white);
        Draw.alpha(0.45f);
        Lines.stroke(0.8f);
        Lines.poly(x, y, 4, radius, rotation);
        Draw.reset();
        Draw.z(prevZ);
    }

    private static final class TransferBeam {
        final float x1, y1, x2, y2;
        final float startTime, duration;
        final Color color;

        TransferBeam(float x1, float y1, float x2, float y2, float startTime, float duration, Color color) {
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
