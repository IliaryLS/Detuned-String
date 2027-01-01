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
import mindustry.gen.Unit;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.type.UnitType;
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

    public static void load() {}

    public static void playEffect(Effect effect, float x, float y, Color color) {
        if (Vars.net.server()) {
            Call.effect(effect, x, y, 0f, color);
        } else if (!Vars.headless) {
            effect.at(x, y, 0f, color);
        }
    }

    /** The factory shader needs an immediate draw callback when the world batch is sorted. */
    public static void drawPlayerBuild(Unit vehicle, UnitType ship, float progress) {
        if (Vars.headless || ship.fullIcon == null || !ship.fullIcon.found()) return;
        float x = vehicle.x, y = vehicle.y;
        float span = vehicle.hitSize + 4f;
        float half = Math.max(ship.fullIcon.width, ship.fullIcon.height) * Draw.scl / 2f + 1.5f;
        Draw.draw(Layer.flyingUnitLow - 0.1f, () -> {
            Draw.color(Color.black, 0.57f);
            Fill.square(x, y, half);
            Draw.reset();
            Drawf.construct(x, y, ship.fullIcon, Pal.accent, 0f, progress, 0.38f, progress * 180f);
            // Reveal the finished hull up to the scan line, including on clients
            // where the build shader leaves a solid silhouette until completion.
            var icon = ship.fullIcon;
            int rows = Math.round(icon.height * progress);
            if (rows > 0) {
                var built = arc.util.Tmp.tr1;
                built.set(icon, 0, icon.height - rows, icon.width, rows);
                Draw.rect(built, x, y - (icon.height - rows) * Draw.scl / 2f);
            }
            Draw.color(Pal.accent);
            Lines.stroke(0.6f);
            for (int dx : Mathf.signs) {
                for (int dy : Mathf.signs) {
                    float cx = x + dx * half, cy = y + dy * half;
                    Lines.line(cx, cy, cx - dx * 2f, cy);
                    Lines.line(cx, cy, cx, cy - dy * 2f);
                }
            }
            float scan = y - half + 2f * half * progress;
            Draw.color(Pal.accent, 0.8f);
            Lines.line(x - half, scan, x + half, scan);
            float barY = y - span / 2f - 2.1f;
            Draw.color(Color.black, 0.8f);
            Fill.rect(x, barY, span + 1f, 2.1f);
            Draw.color(Pal.accent);
            Fill.rect(x - span * (1f - progress) / 2f, barY, span * progress, 1.2f);
            Draw.reset();
        });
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

    /** mcv-display-wp runs the same front and bar inward when the core folds up. */
    public static void drawPackCommand(float x, float y, int size, float progress) {
        if (Vars.headless) return;
        float prevZ = Draw.z();
        Draw.z(Layer.overlayUI - 0.5f);
        float span = size * Vars.tilesize;
        Draw.color(COLOR_ACCENT, 0.58f);
        Lines.stroke(1.1f);
        Lines.square(x, y, span / 2f);
        drawCommandProgress(x, y, span, 1f - Mathf.clamp(progress));
        Draw.reset();
        Draw.z(prevZ);
    }

    private static void drawCommandProgress(float cx, float cy, float span, float part) {
        float edge = span * part;
        Draw.color(COLOR_VALID, 0.11f * part);
        Fill.square(cx, cy, edge / 2f);
        Draw.color(COLOR_VALID, Color.white, 0.7f);
        Lines.stroke(0.8f);
        Lines.square(cx, cy, edge / 2f);
        float left = cx - span / 2f, barY = cy - span / 2f - 2.1f;
        Draw.color(Color.black, 0.75f);
        Fill.rect(cx, barY, span + 1f, 2.1f);
        Draw.color(COLOR_ACCENT, COLOR_VALID, part);
        Fill.rect(left + edge / 2f, barY, edge, 1.2f);
    }

    /**
     * Draws a building-placement ghost for MCV core deployment (either cursor preview
     * or a confirmed pending blueprint awaiting the MCV's arrival).
     */
    public static void drawDeployGhost(Block coreBlock, int anchorX, int anchorY, boolean valid,
                                       boolean isCursorPreview, float mcvX, float mcvY, float progress) {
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

        // mcv-display-wp: the confirmed blueprint solidifies as a square expands
        // from its center. The bar follows the actual charge, not render time.
        float part = valid && !isCursorPreview ? Mathf.clamp(progress) : 0f;
        if (coreBlock.fullIcon != null && coreBlock.fullIcon.found()) {
            Draw.color(col, isCursorPreview ? 0.62f : 0.36f + 0.42f * Interp.smooth.apply(part));
            Draw.rect(coreBlock.fullIcon, cx, cy, span, span);
        }
        if (part > 0f) drawCommandProgress(cx, cy, span, part);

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
