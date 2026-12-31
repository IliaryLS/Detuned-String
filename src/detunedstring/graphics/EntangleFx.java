package detunedstring.graphics;

import arc.graphics.Blending;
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
 * Native quantum-entanglement & Detuned String visuals for the Operator Synthesizer
 * and Entangle Logistics factory series.
 */
public final class EntangleFx {
    public static final Color COLOR_PURPLE = Color.valueOf("b67dff");
    public static final Color COLOR_PURPLE_SOFT = Color.valueOf("b67dffaa");
    public static final Color COLOR_CYAN = Color.valueOf("7ad1f5");
    public static final Color COLOR_GOLD = Color.valueOf("ffda85");
    public static final Color COLOR_YELLOW = Color.valueOf("ffd37f");
    public static final Color COLOR_RED = Color.valueOf("ff6b6b");
    public static final Color COLOR_GRAY = Color.valueOf("989aa4");

    /** Dual counter-rotating nested diamonds + micro sparks on entanglement transfer. */
    public static final Effect transferPulse = new Effect(24f, e -> {
        float fin = e.fin();
        float fout = e.fout();
        Draw.blend(Blending.additive);

        Draw.color(COLOR_PURPLE, Color.white, fin * 0.3f);
        Lines.stroke(1.7f * fout);
        Lines.square(e.x, e.y, 2.5f + e.fin(Interp.pow2Out) * 9.5f, 45f + fin * 30f);

        Draw.color(COLOR_CYAN, COLOR_PURPLE, fin);
        Lines.stroke(1.1f * fout);
        Lines.square(e.x, e.y, 1.8f + e.fin(Interp.pow3Out) * 6.5f, -fin * 45f);

        Draw.color(COLOR_CYAN, Color.white, fout * 0.5f);
        for (int i = 0; i < 4; i++) {
            float ang = i * 90f + 45f + fin * 22f;
            float dist = 2.5f + e.fin(Interp.pow2Out) * 10.5f;
            Fill.square(e.x + Mathf.cosDeg(ang) * dist, e.y + Mathf.sinDeg(ang) * dist, 1.25f * fout, ang);
        }
        Draw.blend();
    });

    /** Subtle harmonic diamond pulse emitted when Track A synthesizes operators. */
    public static final Effect synthPulse = new Effect(18f, e -> {
        float fout = e.fout();
        Draw.blend(Blending.additive);
        Draw.color(COLOR_CYAN, COLOR_PURPLE, e.fin());
        Lines.stroke(1.3f * fout);
        Lines.poly(e.x, e.y, 4, 3.2f + e.fin(Interp.pow2Out) * 9f, 45f + e.fin() * 18f);
        Draw.color(Color.white, fout * 0.55f);
        Fill.poly(e.x, e.y, 4, 2.4f * fout, 45f);
        Draw.blend();
    });

    /** Gold-violet harmonic shockwave + 8 orbiting lattice shards on Track B PoW block solve. */
    public static final Effect powReward = new Effect(34f, e -> {
        float fin = e.fin();
        float fout = e.fout();
        Draw.blend(Blending.additive);

        Draw.color(COLOR_GOLD, COLOR_PURPLE, fin * 0.7f);
        Lines.stroke(2.4f * fout);
        Lines.circle(e.x, e.y, 4f + e.fin(Interp.pow3Out) * 16f);

        Draw.color(COLOR_PURPLE, Color.white, fin * 0.4f);
        Lines.stroke(1.4f * fout);
        Lines.square(e.x, e.y, 3.5f + e.fin(Interp.pow2Out) * 12f, 45f + fin * 50f);

        for (int i = 0; i < 8; i++) {
            float ang = i * 45f + fin * 65f;
            float dist = 4f + e.fin(Interp.pow2Out) * 15f;
            Draw.color(i % 2 == 0 ? COLOR_GOLD : COLOR_CYAN, fout * 0.9f);
            Fill.square(e.x + Mathf.cosDeg(ang) * dist, e.y + Mathf.sinDeg(ang) * dist, 1.55f * fout, ang + 45f);
        }
        Draw.blend();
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
        beams.add(new TransferBeam(x1, y1, x2, y2, Time.time, 26f, color.cpy()));
    }

    /**
     * Draws active entanglement transfer beams as vibrating standing-wave quantum strings
     * with a glowing packet orb traveling from source to destination.
     */
    public static void drawBeams() {
        if (Vars.headless || beams.isEmpty()) return;
        float now = Time.time;
        Draw.z(Layer.effect - 0.1f);
        Draw.blend(Blending.additive);
        int segs = 8;

        for (int i = beams.size - 1; i >= 0; i--) {
            TransferBeam b = beams.get(i);
            float prog = (now - b.startTime) / b.duration;
            if (prog >= 1f || prog < 0f) {
                beams.remove(i);
                continue;
            }
            float dx = b.x2 - b.x1;
            float dy = b.y2 - b.y1;
            float len = Mathf.dst(dx, dy);
            if (len < 0.01f) continue;
            float nx = -dy / len;
            float ny = dx / len;
            float env = (1f - prog);
            float amp = Math.min(5.2f, len * 0.06f) * env;
            float phase = now * 0.55f + b.startTime;

            Draw.color(b.color, env * 0.52f);
            Lines.stroke(1.4f * (0.4f + env * 0.6f));
            Lines.beginLine();
            for (int s = 0; s <= segs; s++) {
                float u = s / (float) segs;
                float taper = Mathf.sin(u * Mathf.PI);
                float wave = Mathf.sin(u * Mathf.PI * 3f + phase) * amp * taper;
                Lines.linePoint(b.x1 + dx * u + nx * wave, b.y1 + dy * u + ny * wave);
            }
            Lines.endLine();

            // Traveling quantum packet orb along the wave
            float pkt = Interp.pow2.apply(prog);
            float pTaper = Mathf.sin(pkt * Mathf.PI);
            float pWave = Mathf.sin(pkt * Mathf.PI * 3f + phase) * amp * pTaper;
            float px = b.x1 + dx * pkt + nx * pWave;
            float py = b.y1 + dy * pkt + ny * pWave;
            Draw.color(COLOR_CYAN, b.color, pkt);
            Draw.alpha(env * 0.9f);
            Fill.circle(px, py, 2.2f * (0.5f + 0.5f * env));
            Draw.color(Color.white, env * 0.85f);
            Fill.circle(px, py, 1.0f * (0.5f + 0.5f * env));
        }

        Draw.blend();
        Draw.reset();
    }

    public static void clearBeams() {
        beams.clear();
    }

    /**
     * Draws a calm, steady connection line between matched Anchor and Vault nodes
     * (with a subtle directional chevron at midpoint), replacing noisy per-tick pulse spam.
     */
    public static void drawLinkLine(float x1, float y1, float x2, float y2,
                                    Color color, float alpha, boolean highlighted) {
        if (Vars.headless || alpha <= 0.01f) return;
        float prevZ = Draw.z();
        Draw.z(Layer.blockOver + (highlighted ? 0.4f : 0.05f));
        Draw.blend(Blending.additive);

        Draw.color(color, alpha);
        Lines.stroke(highlighted ? 1.8f : 1.0f);
        Lines.line(x1, y1, x2, y2);

        // Directional midpoint chevron pointing Anchor -> Vault
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = Mathf.dst(dx, dy);
        if (len > 14f) {
            float mx = (x1 + x2) * 0.5f;
            float my = (y1 + y2) * 0.5f;
            float ang = Mathf.angle(dx, dy);
            float chevLen = highlighted ? 5.2f : 3.4f;
            Draw.color(color, Math.min(1f, alpha * 1.45f));
            Lines.stroke(highlighted ? 1.7f : 1.1f);
            Lines.line(mx, my, mx + Mathf.cosDeg(ang + 150f) * chevLen, my + Mathf.sinDeg(ang + 150f) * chevLen);
            Lines.line(mx, my, mx + Mathf.cosDeg(ang - 150f) * chevLen, my + Mathf.sinDeg(ang - 150f) * chevLen);
        }

        Draw.blend();
        Draw.reset();
        Draw.z(prevZ);
    }

    /**
     * Draws a pulsed additive compute/PoW energy tether from an adjacent processor or MemoryCell
     * into the Operator Synthesizer, with 2 flowing data orbs moving inward.
     */
    public static void drawComputeTether(float fromX, float fromY, float toX, float toY,
                                         Color color, float intensity, float phaseOffset) {
        if (Vars.headless || intensity <= 0.01f) return;
        float now = Time.time;
        float prevZ = Draw.z();
        Draw.z(Layer.blockOver + 0.1f);
        Draw.blend(Blending.additive);

        Draw.color(color, 0.28f * intensity);
        Lines.stroke(1.4f + 0.6f * intensity);
        Lines.line(fromX, fromY, toX, toY);

        for (int k = 0; k < 2; k++) {
            float u = ((now * 0.022f + phaseOffset + k * 0.5f) % 1f);
            float px = Mathf.lerp(fromX, toX, u);
            float py = Mathf.lerp(fromY, toY, u);
            float fade = Mathf.sin(u * Mathf.PI);
            Draw.color(color, 0.78f * intensity * fade);
            Fill.circle(px, py, 1.7f);
            Draw.color(Color.white, 0.65f * intensity * fade);
            Fill.circle(px, py, 0.8f);
        }

        Draw.blend();
        Draw.reset();
        Draw.z(prevZ);
    }

    /**
     * Draws the rotating quantum status diamond with a soft additive outer halo
     * and counter-rotating frame (breathing pulse when active/purple).
     */
    public static void drawStatusDiamond(float x, float y, float radius, float rotation, Color color) {
        if (Vars.headless) return;
        float prevZ = Draw.z();
        Draw.z(Layer.blockOver);
        float pulse = color == COLOR_PURPLE ? (1f + Mathf.sin(Time.time, 10f, 0.14f)) : 1f;
        float r = radius * pulse;

        Draw.blend(Blending.additive);
        Draw.color(color, 0.26f);
        Fill.circle(x, y, r * 1.9f);
        Lines.stroke(0.9f);
        Draw.color(color, 0.55f);
        Lines.poly(x, y, 4, r * 1.48f, -rotation * 0.75f);
        Draw.blend();

        Draw.color(color, 0.82f);
        Fill.poly(x, y, 4, r, rotation);
        Draw.color(Color.white, 0.55f);
        Lines.stroke(0.8f);
        Lines.poly(x, y, 4, r, rotation);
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
