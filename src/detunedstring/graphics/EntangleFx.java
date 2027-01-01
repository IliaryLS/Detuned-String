package detunedstring.graphics;

import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Interp;
import arc.math.Mathf;
import detunedstring.world.blocks.entangle.EntangleNodeBlock.State;
import mindustry.gen.Building;
import mindustry.type.Item;
import arc.util.Time;
import arc.struct.Seq;
import mindustry.Vars;
import mindustry.entities.Effect;
import mindustry.gen.Call;
import mindustry.graphics.Layer;

/**
 * Native quantum-entanglement & Detuned String visuals for the Operator Synthesizer
 * and Entangle Logistics factory series.
 */
public final class EntangleFx {
    public static final Color COLOR_ORANGE = Color.valueOf("ff8a47");
    public static final Color COLOR_PURPLE = Color.valueOf("b67dff");
    public static final Color COLOR_PURPLE_SOFT = Color.valueOf("b67dffaa");
    public static final Color COLOR_CYAN = Color.valueOf("7ad1f5");
    public static final Color COLOR_GOLD = Color.valueOf("ffda85");
    public static final Color COLOR_YELLOW = Color.valueOf("ffd37f");
    public static final Color COLOR_RED = Color.valueOf("ff6b6b");
    public static final Color COLOR_GRAY = Color.valueOf("989aa4");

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

    private EntangleFx() {}

    public static void load() {}

    public static void playEffect(Effect effect, float x, float y) {
        if (Vars.net.server()) {
            Call.effect(effect, x, y, 0f, COLOR_PURPLE);
        } else if (!Vars.headless) {
            effect.at(x, y, 0f, COLOR_PURPLE);
        }
    }

    public static final float flashTicks = 16f;

    // Use the native transient effect packet. No persistent beam entities or
    // per-frame graph scans, and no line for a route that did not move goods.
    private static final Effect transfer = new Effect(flashTicks, 4096f, e -> {
        if (!(e.data instanceof Integer pos) || Vars.player == null) return;
        var from = Vars.world.buildWorld(e.x, e.y);
        var to = Vars.world.build(pos);
        if (!(from instanceof detunedstring.world.blocks.entangle.EntangleAnchorBlock.EntangleAnchorBuild a)
            || to == null || !a.linked(pos) || from.team != Vars.player.team() || from.team != to.team) return;
        drawLinkLine(from, to, 0.95f * e.fout(Interp.pow2Out));
    }).followParent(false).layer(Layer.blockOver + 0.05f);

    public static void transfer(Building from, Building to) {
        if (Vars.net.server()) Call.effect(transfer, from.x, from.y, 0f, COLOR_ORANGE, to.pos());
        else if (!Vars.headless) transfer.at(from.x, from.y, 0f, COLOR_ORANGE, to.pos());
    }

    /** A single, ordinary-alpha quad with interpolated vertex colours. End it at the casing. */
    private static void drawLinkLine(Building from, Building to, float alpha) {
        float dx = to.x - from.x, dy = to.y - from.y;
        float longest = Math.max(Math.abs(dx), Math.abs(dy));
        if (longest < 0.01f) return;
        float start = (from.block.size * Vars.tilesize * 0.5f - 0.5f) / longest;
        float end = (to.block.size * Vars.tilesize * 0.5f - 0.5f) / longest;
        float x1 = from.x + dx * start, y1 = from.y + dy * start;
        float x2 = to.x - dx * end, y2 = to.y - dy * end;
        float scale = 0.19f / Mathf.dst(dx, dy);
        float u = -dy * scale, v = dx * scale;
        float c1 = Color.toFloatBits(COLOR_ORANGE.r, COLOR_ORANGE.g, COLOR_ORANGE.b, alpha);
        float c2 = Color.toFloatBits(COLOR_PURPLE.r, COLOR_PURPLE.g, COLOR_PURPLE.b, alpha);
        float prev = Draw.z();
        Draw.z(Layer.blockOver + 0.05f);
        Fill.quad(x1 + u, y1 + v, c1, x2 + u, y2 + v, c2, x2 - u, y2 - v, c2, x1 - u, y1 - v, c1);
        Draw.z(prev);
    }

    /** One rotating frame, kept clear of the selected item. Active transfers
     * brighten opposite corners and rotate in the direction of the endpoint. */
    public static void drawNode(Building b, Seq<Item> filters, State state) {
        float prev = Draw.z();
        Draw.z(Layer.blockOver + 0.2f);
        boolean active = state == State.sending || state == State.receiving;
        boolean quiet = state == State.idle || state == State.noRequest || state == State.disabled;
        float half = b.block.size == 1 ? 2.30f : 4.40f;
        float angle = state == State.disabled ? 45f : Time.time * (active ? 1.4f : quiet ? 0.18f : 0.48f);
        if (state == State.receiving) angle = -angle;
        float stroke = b.block.size == 1 ? 0.56f : 0.72f;
        Draw.color(0.09f, 0.08f, 0.14f, quiet ? 0.38f : 0.76f);
        Lines.stroke(stroke + 0.68f);
        Lines.square(b.x, b.y, half, angle);
        Draw.color(state.color, quiet ? 0.6f : 1f);
        Lines.stroke(stroke);
        Lines.square(b.x, b.y, half, angle);
        if (active) {
            float radius = half * 1.4142f;
            Draw.color(state.color, Color.white, 0.6f + Mathf.absin(5f, 0.4f));
            for (int sign : Mathf.signs) {
                Fill.square(b.x + sign * Mathf.cosDeg(angle + 45f) * radius,
                    b.y + sign * Mathf.sinDeg(angle + 45f) * radius, stroke, angle);
            }
        }
        Draw.reset();
        if (filters != null && filters.size == 1) {
            Draw.rect(filters.first().uiIcon, b.x, b.y, 5.8f, 5.8f);
        } else if (filters != null && filters.size > 1) {
            for (int i = 0; i < Math.min(filters.size, 4); i++) {
                float dx = (i % 2 == 0 ? -1.55f : 1.55f);
                float dy = filters.size == 2 ? 0f : (i < 2 ? 1.55f : -1.55f);
                Draw.rect(filters.get(i).uiIcon, b.x + dx, b.y + dy, 2.9f, 2.9f);
            }
        }
        Draw.z(prev);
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

}
