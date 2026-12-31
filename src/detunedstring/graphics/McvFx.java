package detunedstring.graphics;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Interp;
import arc.math.Mathf;
import mindustry.Vars;
import mindustry.entities.Effect;
import mindustry.gen.Call;
import mindustry.graphics.Layer;
import mindustry.world.Block;

/**
 * Native visuals for MCV packing, deploying, and footprint/progress overlays.
 */
public final class McvFx {
    public static final Color COLOR_VALID = Color.valueOf("7cf3a0");
    public static final Color COLOR_WARN = Color.valueOf("ffc16b");
    public static final Color COLOR_BLOCKED = Color.valueOf("ff7771");
    public static final Color COLOR_ACCENT = Color.valueOf("8abcd1");

    public static final Effect packEffect = new Effect(24f, e -> {
        Draw.color(e.color, Color.white, e.fin() * 0.35f);
        Lines.stroke(2.0f * e.fout());
        float s = 22f * (1f - e.fin(Interp.pow2Out) * 0.72f);
        Lines.square(e.x, e.y, s, e.fin() * 45f);
        Draw.alpha(e.fout() * 0.55f);
        Lines.circle(e.x, e.y, 4f + e.fin(Interp.pow2Out) * 18f);
    });

    public static final Effect deployEffect = new Effect(28f, e -> {
        Draw.color(e.color, Color.white, e.fin() * 0.3f);
        Lines.stroke(2.2f * e.fout());
        Lines.square(e.x, e.y, 6f + e.fin(Interp.pow2Out) * 20f, 0f);
        Draw.alpha(e.fout() * 0.7f);
        Lines.circle(e.x, e.y, 5f + e.fin(Interp.pow2Out) * 24f);
    });

    private McvFx() {}

    public static void playEffect(Effect effect, float x, float y, Color color) {
        if (Vars.net.server()) {
            Call.effect(effect, x, y, 0f, color);
        } else if (!Vars.headless) {
            effect.at(x, y, 0f, color);
        }
    }

    /**
     * Draws a crisp translucent deployment footprint and circular charge progress arc.
     */
    public static void drawFootprintPreview(int anchorX, int anchorY, int size, boolean valid, float progress) {
        if (Vars.headless) return;
        int offset = -(size - 1) / 2;
        int minX = anchorX + offset;
        int minY = anchorY + offset;
        float cx = (minX + size * 0.5f - 0.5f) * Vars.tilesize;
        float cy = (minY + size * 0.5f - 0.5f) * Vars.tilesize;
        float span = size * Vars.tilesize;
        Color col = valid ? COLOR_VALID : COLOR_BLOCKED;

        float prevZ = Draw.z();
        Draw.z(Layer.overlayUI - 0.5f);

        Draw.color(col);
        Draw.alpha(valid ? 0.18f : 0.24f);
        Fill.rect(cx, cy, span, span);

        Draw.alpha(0.85f);
        Lines.stroke(1.4f);
        Lines.rect(cx - span * 0.5f, cy - span * 0.5f, span, span);

        if (progress > 0f) {
            float clamped = Mathf.clamp(progress);
            Draw.color(COLOR_ACCENT, COLOR_VALID, clamped);
            Draw.alpha(0.95f);
            Lines.stroke(2.2f);
            Lines.arc(cx, cy, span * 0.38f, clamped, 90f);
        }

        Draw.reset();
        Draw.z(prevZ);
    }

    /**
     * Draws a contracting square and progress ring around a core being packed into an MCV.
     */
    public static void drawPackProgress(float x, float y, int size, float progress) {
        if (Vars.headless) return;
        float clamped = Mathf.clamp(progress);
        float span = size * Vars.tilesize;
        float prevZ = Draw.z();
        Draw.z(Layer.overlayUI - 0.5f);

        Draw.color(COLOR_ACCENT);
        Draw.alpha(0.20f);
        Fill.rect(x, y, span, span);

        Draw.alpha(0.9f);
        Lines.stroke(1.6f);
        float inner = span * (1f - clamped * 0.45f);
        Lines.rect(x - inner * 0.5f, y - inner * 0.5f, inner, inner);

        Draw.color(COLOR_WARN, COLOR_ACCENT, clamped);
        Lines.stroke(2.2f);
        Lines.arc(x, y, span * 0.36f, clamped, 90f);

        Draw.reset();
        Draw.z(prevZ);
    }

    /**
     * Draws a building-placement ghost for MCV core deployment (either cursor preview
     * or a confirmed pending blueprint awaiting the MCV's arrival).
     */
    public static void drawDeployGhost(Block coreBlock, int anchorX, int anchorY, boolean valid, boolean isCursorPreview, float mcvX, float mcvY) {
        if (Vars.headless || coreBlock == null) return;
        int size = coreBlock.size;
        int offset = -(size - 1) / 2;
        int minX = anchorX + offset;
        int minY = anchorY + offset;
        float cx = (minX + size * 0.5f - 0.5f) * Vars.tilesize;
        float cy = (minY + size * 0.5f - 0.5f) * Vars.tilesize;
        float span = size * Vars.tilesize;
        Color col = valid ? COLOR_VALID : COLOR_BLOCKED;

        float prevZ = Draw.z();
        Draw.z(Layer.overlayUI - 0.6f);

        // Dashed path guide line from MCV to target core blueprint
        Draw.color(col, isCursorPreview ? 0.68f : 0.42f);
        Lines.stroke(isCursorPreview ? 1.4f : 1.1f);
        Lines.dashLine(mcvX, mcvY, cx, cy, Math.max(4, (int)(Mathf.dst(mcvX, mcvY, cx, cy) / 8f)));

        // Translucent footprint fill & border
        Draw.color(col, isCursorPreview ? (valid ? 0.18f : 0.24f) : 0.11f);
        Fill.rect(cx, cy, span, span);

        Draw.color(col, isCursorPreview ? 0.88f : 0.58f);
        Lines.stroke(isCursorPreview ? 1.5f : 1.1f);
        Lines.rect(cx - span * 0.5f, cy - span * 0.5f, span, span);

        // Translucent core sprite ghost
        if (coreBlock.fullIcon != null && coreBlock.fullIcon.found()) {
            Draw.color(col, isCursorPreview ? 0.62f : 0.36f);
            Draw.rect(coreBlock.fullIcon, cx, cy, span, span);
        }

        // Preview fog-of-war buildable radius when placing a valid core blueprint
        if (isCursorPreview && valid && Vars.state != null && Vars.state.rules != null
            && Vars.state.rules.fog && Vars.state.rules.enemyCoreBuildRadius > 0f) {
            Draw.color(COLOR_VALID, 0.32f);
            Lines.stroke(1.2f);
            Lines.dashCircle(cx, cy, Vars.state.rules.enemyCoreBuildRadius);
        }

        Draw.reset();
        Draw.z(prevZ);
    }
}
