package detunedstring.graphics;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.struct.Seq;
import arc.util.Time;
import detunedstring.world.blocks.payloads.WarpGateBlock;
import detunedstring.world.blocks.payloads.WarpGateBlock.WarpGateBuild;
import mindustry.Vars;
import mindustry.graphics.Layer;

/** Ground-only targeting. The destination must remain visible when the camera
 * leaves the entrance, so this pass is independent of building draw culling. */
public final class WarpGroundGuide {
    private static final Color shadow = Color.valueOf("241936");
    private static final Color amber = Color.valueOf("ffa457");
    private static final Color light = Color.valueOf("ffedb8");

    private WarpGroundGuide() {}

    public static void draw(Seq<WarpGateBuild> gates) {
        if (gates.isEmpty() || Vars.player == null || Vars.control == null || Vars.control.input == null) return;
        var input = Vars.control.input;
        var hovered = Core.scene.hasMouse() ? null : Vars.world.buildWorld(Core.input.mouseWorld());
        float z = Draw.z();
        Draw.z(Layer.overlayUI - 1f);
        for (WarpGateBuild gate : gates) {
            if (!gate.ground || gate.team != Vars.player.team() || !gate.isValid()) continue;
            boolean charging = gate.windup > 0f && gate.previewReady();
            if (!charging && hovered != gate && !(input.commandMode && input.commandBuildings.contains(gate))) continue;
            var end = gate.endpoint();
            if (end == null) continue;
            var block = (WarpGateBlock)gate.block;
            float progress = charging ? Mathf.clamp(gate.windup / block.windupTicks) : 0f;
            float radius = block.ringRadius() + 3.5f;
            float x = end.worldx(), y = end.worldy();
            float target = Math.min(radius * 0.7f, 21f);
            beam(gate.x, gate.y, x, y, radius, target, progress);
            if (charging) charge(gate.x, gate.y, radius, progress);
            landing(x, y, target, progress);
        }
        Draw.reset();
        Draw.z(z);
    }

    private static void beam(float x, float y, float tx, float ty, float radius, float target, float p) {
        float angle = Mathf.angle(tx - x, ty - y);
        float dx = Mathf.cosDeg(angle), dy = Mathf.sinDeg(angle);
        float span = Mathf.dst(x, y, tx, ty) - radius - target - 4f;
        if (span <= 0f) return;
        x += dx * radius;
        y += dy * radius;
        float ex = x + dx * span, ey = y + dy * span;
        Draw.color(shadow, 0.74f);
        Lines.stroke(1.65f);
        Lines.line(x, y, ex, ey);
        Draw.color();
        Lines.stroke(0.56f);
        Lines.line(x, y, WarpPortal.violet, ex, ey, amber);
        if (p <= 0f) return;
        // A moving train of short diamonds, with a brighter wave following the charge.
        int count = Mathf.clamp((int)(span / 28f), 1, 32);
        float shift = (Time.time / 32f) % 1f;
        for (int i = 0; i < count; i++) {
            float t = (i + shift) / count;
            float px = x + dx * span * t, py = y + dy * span * t;
            Draw.color(WarpPortal.violet, amber, t);
            Fill.square(px, py, 1.3f, angle + 45f);
            Draw.color(light);
            Fill.square(px, py, 0.65f, angle + 45f);
        }
        float a = Math.max(0f, p * span - 14f);
        Draw.color(light);
        Lines.stroke(1f);
        Lines.line(x + a * dx, y + a * dy, x + p * span * dx, y + p * span * dy);
        Fill.square(x + p * span * dx, y + p * span * dy, 1.65f, angle + 45f);
    }

    private static void charge(float x, float y, float r, float p) {
        Draw.color(shadow, 0.9f);
        Lines.stroke(2f);
        Lines.circle(x, y, r);
        Draw.color(WarpPortal.violet, amber, p);
        Lines.stroke(1.1f);
        Lines.arc(x, y, r, p, 90f, 100);
        float angle = 90f + p * 360f;
        Draw.color(light);
        Fill.square(x + Mathf.cosDeg(angle) * r, y + Mathf.sinDeg(angle) * r, 1.55f, 45f);
        for (int i = 0; i < 12; i++) {
            float k = (Time.time / 44f + i * 0.37f) % 1f;
            float a = i * 30f + 12f * k;
            float d = r + (1f - k) * (6f + 6f * p);
            Draw.color(WarpPortal.violet, light, k);
            Draw.alpha(Mathf.sin(k * Mathf.pi));
            Fill.square(x + Mathf.cosDeg(a) * d, y + Mathf.sinDeg(a) * d, 0.65f + p * 0.45f, 45f);
        }
    }

    private static void landing(float x, float y, float radius, float p) {
        float r = radius * (1f - 0.2f * p);
        float pulse = Mathf.absin(6f, 1f);
        if (p > 0f) {
            Draw.color(amber, 0.07f + p * 0.13f);
            Fill.poly(x, y, 8, r, 22.5f);
            float wave = Time.time % 42f / 42f;
            Draw.color(light, 0.55f * (1f - wave));
            Lines.stroke(0.85f);
            Lines.poly(x, y, 8, r * (1f - 0.86f * wave), 22.5f);
        }
        Draw.color(shadow);
        Lines.stroke(1.8f);
        Lines.poly(x, y, 8, r, 22.5f);
        Draw.color(amber, light, p * 0.55f);
        Lines.stroke(0.8f);
        Lines.poly(x, y, 8, r, 22.5f);
        for (int i = 0; i < 4; i++) {
            float a = 90f * i;
            float d = r + 2.5f + (1f - p) * (2f + pulse * 2f);
            float px = x + Mathf.cosDeg(a) * d, py = y + Mathf.sinDeg(a) * d;
            Draw.color(shadow);
            Lines.stroke(2f);
            chevron(px, py, a);
            Draw.color(amber, light, pulse);
            Lines.stroke(0.95f);
            chevron(px, py, a);
        }
        Draw.color(amber);
        Fill.square(x, y, 2.1f, 45f);
        Draw.color(light);
        Fill.square(x, y, 1.1f, 45f);
    }

    private static void chevron(float x, float y, float angle) {
        Lines.lineAngle(x, y, angle + 45f, 3.7f);
        Lines.lineAngle(x, y, angle - 45f, 3.7f);
    }
}
