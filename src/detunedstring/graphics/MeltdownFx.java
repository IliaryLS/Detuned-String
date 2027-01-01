package detunedstring.graphics;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.util.Time;
import mindustry.Vars;
import mindustry.entities.Effect;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;

/** Illuminate only the native damage mask until the building ruptures. */
public final class MeltdownFx {
    private static final Color scale = Color.valueOf("8d2e1f");
    private static final Color molten = Color.valueOf("ff5327");
    private static final Color amber = Color.valueOf("ffae42");
    private static final Color whiteHot = Color.valueOf("fff4bf");
    private static final Color vapor = Color.valueOf("e6edff");

    private MeltdownFx() {}
    public static void load() {}

    /** Same atlas row, damage step and tile rotation as Building.drawCracks(). */
    public static void draw(Building b, float excess) {
        if (excess <= 0f || !b.block.drawCracks || !b.damaged() || b.block.size > Vars.renderer.blocks.cracks.length) return;
        var cracks = Vars.renderer.blocks.cracks[b.block.size - 1];
        float damage = Mathf.clamp(1f - b.healthf());
        int stage = Math.min((int)(damage * cracks.length), cracks.length - 1);
        float rotation = (b.pos() % 4) * 90f;
        float pulse = Mathf.absin(Time.time + b.pos() % 71, 5f, 1f);
        float intensity = 0.35f * pulse + 0.3f * damage + 0.25f * Mathf.clamp(excess);

        float z = Draw.z();
        // DrawHeatRegion can leave later pieces of a multipart crafter on blockAdditive.
        // Keep the glow above those pieces and below the rotating turret assembly.
        Draw.z(Layer.blockAdditive + 0.01f);
        Draw.color(molten, whiteHot, intensity);
        Draw.rect(cracks[stage], b.x, b.y, rotation);
        Drawf.light(b.x, b.y, cracks[stage], rotation, Draw.getColor(), 0.55f + 0.45f * intensity);
        Draw.color();
        Draw.z(z);
    }

    private static final Effect burst = new Effect(52f, 160f, e -> {
        float size = e.rotation;
        float p = e.fin(), out = e.fout();
        float front = 1f - out * out * out;
        if (p < 0.56f) {
            float glow = 1f - p / 0.56f;
            Draw.color(whiteHot, amber, p * 2.5f);
            Draw.alpha(glow);
            Fill.poly(e.x, e.y, 8, glow * 9f * size, 22.5f);
            Lines.stroke(glow * 1.55f);
            Lines.circle(e.x, e.y, (6f + front * 18f) * size);
        }
        for (int i = 0; i < 8; i++) {
            float a = 45f * i + 22.5f;
            float d = size * front * Mathf.randomSeed(e.id + i, 11f, 17f);
            Draw.color(whiteHot, vapor, Mathf.clamp(p * 5f));
            Draw.alpha(0.68f * out * out);
            Fill.poly(e.x + Mathf.cosDeg(a) * d, e.y + Mathf.sinDeg(a) * d + p * 6f,
                8, 1.5f + p * 6f, 22.5f);
        }
        for (int i = 0; i < 26; i++) {
            float a = Mathf.randomSeed(e.id * 31L + i, 0f, 360f);
            float d = Mathf.randomSeed(e.id + i, 12f, 27f) * front * size;
            float x = e.x + Mathf.cosDeg(a) * d, y = e.y + Mathf.sinDeg(a) * d + p * (10f - 18f * p);
            Draw.color(amber, scale, p);
            Fill.square(x, y, (i % 3 == 0 ? 1.6f : 0.95f) * out, 45f);
            Draw.color(whiteHot, molten, p);
            Fill.square(x, y, 0.65f * out, 45f);
        }
        Drawf.light(e.x, e.y, 48f * size, molten, out * out);
    });

    public static void rupture(float x, float y, int blockSize) {
        float size = Mathf.sqrt(blockSize / 2f);
        if (Vars.net.server()) Call.effect(burst, x, y, size, molten);
        if (!Vars.headless) burst.at(x, y, size);
    }
}
