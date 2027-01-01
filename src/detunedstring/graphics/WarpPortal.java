package detunedstring.graphics;

import arc.Core;
import arc.Events;
import arc.audio.Sound;
import arc.graphics.Color;
import arc.graphics.Texture;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.SpriteBatch;
import arc.graphics.gl.FrameBuffer;
import arc.math.Mathf;
import arc.math.Interp;
import arc.util.Time;
import detunedstring.world.blocks.payloads.WarpGateBlock;
import detunedstring.world.blocks.payloads.WarpGateBlock.WarpGateBuild;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.entities.Effect;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.graphics.Layer;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.distribution.Conveyor;

import static mindustry.Vars.tilesize;

/** Live, visibility-limited destination views. A single reusable render target is
 * drawn and consumed in the same sorted callback. No recursion into the world renderer. */
public final class WarpPortal {
    public static final Color violet = Color.valueOf("b67dff");
    private static final Color band = Color.valueOf("605c79");
    private static final Color bezel = Color.valueOf("8c89a3");
    private static final Color tick = Color.valueOf("f4e2ff");
    private static final Color missing = Color.valueOf("ff806e");
    private static final Color ice = Color.valueOf("a9edff");
    private static final Color shade = Color.valueOf("100f21");
    private static final Color ember = Color.valueOf("ffa56d");
    private static final float[] quad = new float[24];
    private static FrameBuffer view;
    private static SpriteBatch batch;

    private static final Effect jump = new Effect(24f, 128f, e -> {
        float dir = Math.signum(e.rotation);
        float step = dir > 0 ? e.fin() : e.fout();
        float r = Math.abs(e.rotation) * (0.12f + step * 0.84f);
        float fade = e.fout();
        Draw.color(Color.white, e.color, e.fin());
        Lines.stroke(1.4f * fade);
        Lines.poly(e.x, e.y, 8, r, 22.5f);
        Draw.color(e.color, 0.2f * fade);
        Fill.poly(e.x, e.y, 8, r, 22.5f);
        for (int i = 0; i < 16; i++) {
            float a = 22.5f * i + dir * step * 30f;
            float dist = r * (1f + (i % 3) * 0.12f);
            Draw.color(e.color, Color.white, (i % 3) * 0.33f);
            Fill.square(e.x + Mathf.cosDeg(a) * dist, e.y + Mathf.sinDeg(a) * dist, 0.85f * fade, a + 45f);
        }
        Draw.reset();
    }).layer(Layer.effect);

    // A ground landing breaks the target octagon outwards. Paired exits keep
    // their short violet/ice pulse and have no ground marker.
    private static final Effect landing = new Effect(38f, 180f, e -> {
        float p = Interp.pow3Out.apply(e.fin());
        float r = e.rotation * (0.24f + p);
        Draw.color(ember, 0.2f * e.fout());
        Fill.poly(e.x, e.y, 8, r, 22.5f);
        Draw.color(tick, ember, e.fin());
        Lines.stroke(2.2f * e.fout());
        Lines.poly(e.x, e.y, 8, r, 22.5f);
        for (int i = 0; i < 16; i++) {
            float a = i * 22.5f;
            float d = r * (1.08f + (i % 3) * 0.14f);
            float x = e.x + Mathf.cosDeg(a) * d, y = e.y + Mathf.sinDeg(a) * d;
            Draw.color(ember, Color.white, e.fout());
            Lines.stroke(0.85f * e.fout());
            Lines.lineAngle(x, y, a + 180f, 6f * e.fout());
            Fill.square(x, y, 1.2f * e.fout(), 45f);
        }
        Draw.reset();
    }).layer(Layer.effect);

    private WarpPortal() {}

    public static void load() {
        if (!Vars.headless) Events.on(EventType.DisposeEvent.class, e -> {
            if (view != null) view.dispose();
            if (batch != null) batch.dispose();
            view = null;
            batch = null;
        });
    }

    public static void jump(WarpGateBuild gate, float x, float y) {
        var block = (WarpGateBlock)gate.block;
        float r = block.size * tilesize * 0.48f;
        pulse(jump, gate.x, gate.y, -r, violet, block.sendSound);
        pulse(gate.ground ? landing : jump, x, y, r, gate.ground ? ember : ice, block.arrivalSound);
    }

    private static void pulse(Effect fx, float x, float y, float radius, Color color, Sound sound) {
        if (Vars.net.server()) {
            Call.effect(fx, x, y, radius, color);
            if (sound != null) Call.soundAt(sound, x, y, 0.55f, 1f);
        } else if (!Vars.headless) {
            fx.at(x, y, radius, color);
            if (sound != null) sound.at(x, y, 1f, 0.55f);
        }
    }

    public static void drawCost(WarpGateBuild gate) {
        int cost = gate.previewOperators();
        if (cost <= 0) return;
        float z = Draw.z();
        Draw.z(Layer.power + 0.1f);
        drawCost(gate.x, gate.y, ((WarpGateBlock)gate.block).ringRadius(), gate.block.itemCapacity,
            cost, gate.fundedOperators(cost));
        Draw.z(z);
    }

    public static void draw(WarpGateBuild gate, Tile end, float progress) {
        float x = gate.x, y = gate.y, radius = gate.block.size * tilesize * 0.305f;
        float span = (gate.block.size + 6f) * tilesize;
        float open = Interp.smooth.apply(gate.aperture());
        float aperture = radius * open;
        float cx = end.worldx(), cy = end.worldy();
        if (!gate.ground && end.build != null) {
            // Aim beyond the exit threshold so the view is not filled by the other gate.
            cx += Mathf.cosDeg(end.build.rotdeg()) * span * 0.355f;
            cy += Mathf.sinDeg(end.build.rotdeg()) * span * 0.355f;
        }
        // Offset opposite the observer, bounded to avoid jumping when the camera pans.
        float px = cx - span * Mathf.clamp((Core.camera.position.x - x) / Core.camera.width, -0.42f, 0.42f) * 0.74f;
        float py = cy - span * Mathf.clamp((Core.camera.position.y - y) / Core.camera.height, -0.42f, 0.42f) * 0.74f;
        float layer = Draw.z();
        Draw.draw(Layer.blockOver - 0.1f, () -> {
            renderScene(gate.team, px, py, span * Math.max(0.05f, open));
            drawLens(x, y, aperture);
            rim(x, y, aperture, gate.ground ? ember : ice, progress);
            Draw.flush();
        });
        Draw.z(layer);
    }

    private static void renderScene(Team team, float cx, float cy, float span) {
        if (view == null) {
            view = new FrameBuffer(256, 256);
            batch = new SpriteBatch(384);
        }
        Draw.flush();
        var worldBatch = Core.batch;
        float z = Draw.z();
        view.begin(shade);
        try {
            Core.batch = batch;
            Draw.reset();
            Draw.proj(cx - span / 2f, cy - span / 2f, span, span);
            int r = Mathf.ceil(span / (2f * tilesize)) + 1;
            int tx = Math.round(cx / tilesize), ty = Math.round(cy / tilesize);
            // Only sample cells visible to this team. Do not draw a nested portal,
            // effects, selection UI, or entities hidden behind the fog of war.
            for (int pass = 0; pass < 2; pass++) {
                for (int ix = tx - r; ix <= tx + r; ix++) for (int iy = ty - r; iy <= ty + r; iy++) {
                    Tile t = Vars.world.tile(ix, iy);
                    if (t == null || (Vars.state.rules.fog && !Vars.fogControl.isVisibleTile(team, ix, iy))) continue;
                    if (pass == 0) {
                        t.floor().drawBase(t);
                    } else if (t.block() != Blocks.air && t.isCenter()) {
                        drawBuilding(t, team);
                    }
                }
            }
            Groups.unit.intersect(cx - span / 2f, cy - span / 2f, span, span, u -> {
                if (!u.isValid() || u.inFogTo(team)) return;
                Draw.color(0.04f, 0.03f, 0.1f, 0.45f);
                Draw.rect(u.type.fullIcon, u.x - 1.1f, u.y - 1.5f, u.rotation - 90f);
                Draw.reset();
                Draw.rect(u.type.fullIcon, u.x, u.y, u.rotation - 90f);
            });
            Draw.flush();
        } finally {
            Core.batch = worldBatch;
            view.end();
            Draw.z(z);
            Draw.reset();
        }
    }

    private static void drawBuilding(Tile t, Team team) {
        Building b = t.build;
        if (b == null) {
            t.block().drawBase(t);
        } else if (!b.inFogTo(team)) {
            if (b instanceof WarpGateBuild g) {
                WarpGateBlock gate = (WarpGateBlock)g.block;
                g.drawBase();
                Draw.rect(gate.topRegion, g.x, g.y);
            } else if (b.block instanceof Conveyor || b.block instanceof Turret) {
                b.draw();
            } else {
                Draw.rect(b.block.fullIcon, b.x, b.y, b.block.rotate && b.block.rotateDraw ? b.rotdeg() : 0f);
            }
        }
        Draw.reset();
    }

    // Map an octagonal aperture onto the destination texture. A second ring
    // compresses the outer field of view, leaving the center sharp and untinted.
    private static void drawLens(float x, float y, float radius) {
        Texture texture = view.getTexture();
        float white = Color.white.toFloatBits();
        float edge = Color.toFloatBits(0.52f, 0.36f, 0.82f, 1f);
        for (int i = 0; i < 8; i++) {
            float a = i * 45f + 22.5f, b = a + 45f;
            vertex(0, x, y, a, 0f, 0f, white);
            vertex(1, x, y, a, radius * 0.8f, 0.345f, white);
            vertex(2, x, y, b, radius * 0.8f, 0.345f, white);
            vertex(3, x, y, b, 0f, 0f, white);
            Draw.vert(texture, quad, 0, quad.length);
            vertex(0, x, y, a, radius * 0.8f, 0.345f, white);
            vertex(1, x, y, a, radius, 0.5f, edge);
            vertex(2, x, y, b, radius, 0.5f, edge);
            vertex(3, x, y, b, radius * 0.8f, 0.345f, white);
            Draw.vert(texture, quad, 0, quad.length);
        }
    }

    private static void vertex(int index, float x, float y, float angle, float radius, float uv, float tint) {
        int i = index * 6;
        float dx = Mathf.cosDeg(angle), dy = Mathf.sinDeg(angle);
        quad[i] = x + dx * radius;
        quad[i + 1] = y + dy * radius;
        quad[i + 2] = tint;
        quad[i + 3] = 0.5f + dx * uv;
        quad[i + 4] = 0.5f + dy * uv;
        quad[i + 5] = Color.clear.toFloatBits();
    }

    // Fixed pitch, one tick per operator. Only the requested amount lights up.
    // The inner rim advances with time, never with inventory.
    private static void drawCost(float x, float y, float ring, int capacity, int cost, int stock) {
        if (cost <= 0 || capacity <= 0) return;
        Draw.color(bezel);
        Lines.stroke(2.65f);
        Lines.poly(x, y, 128, ring);
        Draw.color(band);
        Lines.stroke(2.15f);
        Lines.poly(x, y, 128, ring);
        int slots = Math.max(capacity, Math.min(cost, 2 * capacity));
        float pitch = 360f / slots;
        for (int i = 0; i < slots; i++) {
            float angle = 90f - (i + 0.5f) * pitch;
            boolean lit = i < cost, fifth = (i + 1) % 5 == 0;
            float px = x + ring * Mathf.cosDeg(angle), py = y + ring * Mathf.sinDeg(angle);
            if (lit) {
                Draw.color(i >= stock ? missing : violet);
                Fill.rect(px, py, 2.15f, 1.52f, angle);
                Draw.color(i >= stock ? missing : tick);
                Fill.rect(px, py, fifth ? 2.65f : 1.8f, 1.1f, angle);
            } else {
                Draw.color(tick, fifth ? 0.6f : 0.32f);
                Fill.rect(px, py, fifth ? 1.6f : 0.92f, 0.48f, angle);
            }
        }
        Draw.reset();
    }

    private static void rim(float x, float y, float radius, Color color, float progress) {
        Draw.color(color, 0.14f + progress * 0.16f);
        Lines.stroke(3.2f);
        Lines.poly(x, y, 8, radius, 22.5f);
        Draw.color(shade);
        Lines.stroke(1.35f);
        Lines.poly(x, y, 8, radius, 22.5f);
        Draw.color(violet, color, 0.38f + Mathf.absin(15f, 0.35f));
        Lines.stroke(0.54f);
        Lines.poly(x, y, 8, radius, 22.5f);
        for (int i = 0; i < 8; i++) {
            float a = i * 45f + 22.5f;
            float px = x + Mathf.cosDeg(a) * radius, py = y + Mathf.sinDeg(a) * radius;
            float k = Mathf.clamp(progress * 8f - i);
            Draw.color(violet, color, k);
            Fill.square(px, py, 0.69f, 45f);
            Draw.color(Color.white, 0.5f + k * 0.5f);
            Fill.square(px, py, 0.34f, 45f);
            float pos = (Time.time * 0.012f + i * 0.5f) % 1f;
            Draw.color(color, 0.8f);
            Lines.stroke(0.7f);
            float dx = x + Mathf.cosDeg(a + 45f) * radius - px;
            float dy = y + Mathf.sinDeg(a + 45f) * radius - py;
            float start = progress > 0f ? 0f : pos * 0.78f;
            float end = progress > 0f ? k : start + 0.22f;
            if (end > start) Lines.line(px + start * dx, py + start * dy, px + end * dx, py + end * dy);
        }

        Draw.reset();
    }
}
