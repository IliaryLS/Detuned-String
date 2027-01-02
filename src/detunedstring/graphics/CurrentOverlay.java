package detunedstring.graphics;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.math.geom.Point2;
import arc.math.geom.Rect;
import arc.struct.IntSet;
import arc.util.Time;
import detunedstring.input.McvDeployPlacement;
import detunedstring.type.DetunedMcvUnitType;
import detunedstring.world.blocks.power.CurrentGenerator;
import detunedstring.world.water.OceanCurrents;
import detunedstring.world.water.WaterSurface;
import mindustry.core.World;
import mindustry.game.EventType.Trigger;
import mindustry.gen.Unit;
import mindustry.world.Tile;

import static mindustry.Vars.*;

/** World-anchored current tracers. Independent of the optional water shaders. */
public final class CurrentOverlay {
    private static final Color slow = Color.valueOf("c7a2ff"), medium = Color.valueOf("5dffef"), fast = Color.valueOf("ffbb52");
    private static final Rect view = new Rect();
    private static final OceanCurrents.Flow flow = new OceanCurrents.Flow();

    private CurrentOverlay() {}

    public static void install(WaterRenderer renderer) {
        renderer.waves.exposure.current = CurrentOverlay::packedCurrent;
        Events.run(Trigger.draw, () -> renderer.waves.streamlines(state.isGame() && player != null &&
            control != null && control.input != null && requested(), CurrentOverlay::draw));
        Events.on(WaterInteraction.class, water -> {
            if (!WaterVisibility.buildings() || player == null || !state.isGame()) return;
            Core.camera.bounds(view);
            indexer.eachBlock(player.team(), view, b -> b instanceof CurrentGenerator.CurrentBuild && b.enabled, b -> {
                var stream = ((CurrentGenerator.CurrentBuild)b).flow;
                float amplitude = .085f * stream.efficiency();
                float offset = 5f + Mathf.sin(water.time() + b.pos() % 32, 6f, 1f);
                water.pressure(b.x - stream.x * 4f, b.y - stream.y * 4f, 4f, amplitude);
                water.pressure(b.x + stream.x * offset, b.y + stream.y * offset, 4f, -amplitude);
            });
        });
    }

    private static boolean requested() {
        Unit deploying = McvDeployPlacement.cursorVehicle();
        var input = control.input;
        var unit = player.unit();
        return input.block instanceof CurrentGenerator
            || (input.config.isShown() && input.config.getSelected() instanceof CurrentGenerator.CurrentBuild)
            || (unit != null && unit.isValid() && unit.type instanceof DetunedMcvUnitType && unit.type.naval)
            || (deploying != null && deploying.type.naval);
    }

    // Bias each signed component around 128. The lighting-only jar supplies neutral GB.
    private static int packedCurrent(Tile tile) {
        OceanCurrents.sample(tile, player.team(), flow);
        float gain = 64f * flow.efficiency();
        return ((128 + Math.round(flow.x * gain)) << 8) | (128 + Math.round(flow.y * gain));
    }

    private static final int middle = 160;
    private static final float step = tilesize * .5f;
    private static final float[] xs = new float[2 * middle + 1], ys = new float[xs.length];
    private static final float[] speeds = new float[xs.length], travel = new float[xs.length];
    private static final IntSet occupied = new IntSet();
    private static final Color tint = new Color();
    private static float gap, pixel;

    private static int cell(float x, float y) {
        return Point2.pack(Mathf.floor(x / gap), Mathf.floor(y / gap));
    }

    private static void draw() {
        float stroke = Lines.getStroke();
        Core.camera.bounds(view);
        pixel = view.width / Core.graphics.getWidth();
        int stride = Math.max(2, Mathf.ceil(74f * pixel / tilesize));
        gap = stride * tilesize * .5f;
        // Seed in fixed world bands so moving the camera a few tiles doesn't
        // restart every streamline or move the arrows to a different phase.
        float band = gap * 8f;
        float rightEdge = view.x + view.width, topEdge = view.y + view.height;
        view.x = Mathf.floor(view.x / band) * band - gap;
        view.y = Mathf.floor(view.y / band) * band - gap;
        view.width = Mathf.ceil(rightEdge / band) * band + gap - view.x;
        view.height = Mathf.ceil(topEdge / band) * band + gap - view.y;
        int left = Math.max(0, World.toTile(view.x)), bottom = Math.max(0, World.toTile(view.y));
        int right = Math.min(world.width() - 1, World.toTile(view.x + view.width));
        int top = Math.min(world.height() - 1, World.toTile(view.y + view.height));
        occupied.clear();
        // Trace each seed in both directions. Previously traced paths reserve
        // a narrow corridor so converging streamlines don't draw over one another.
        for (int y = bottom - bottom % stride; y <= top; y += stride) {
            for (int x = left - left % stride; x <= right; x += stride) {
                float wx = x * tilesize, wy = y * tilesize;
                if (!visibleWater(world.tile(x, y)) || occupied.contains(cell(wx, wy))) continue;
                xs[middle] = wx;
                ys[middle] = wy;
                travel[middle] = Mathf.randomSeed(world.tile(x, y).pos()) * 60f;
                int first = trace(-1), last = trace(1);
                if (last - first < 5) continue;
                for (int i = first; i <= last; i++) occupied.add(cell(xs[i], ys[i]));
                render(first, last);
            }
        }
        Draw.reset();
        Lines.stroke(stroke);
    }

    private static boolean visibleWater(Tile t) {
        return WaterSurface.water(t) && (!state.rules.fog || fogControl.isVisibleTile(player.team(), t.x, t.y));
    }

    private static int trace(int direction) {
        float dx = 0f, dy = 0f;
        int i = middle;
        for (int n = 0; n < middle; n++) {
            float x = xs[i], y = ys[i];
            OceanCurrents.sample(world.tileWorld(x, y), player.team(), flow);
            float speed = flow.efficiency();
            if (n > 0 && dx * flow.x + dy * flow.y < -.2f) break;
            dx = Mathf.lerp(dx, flow.x, .42f);
            dy = Mathf.lerp(dy, flow.y, .42f);
            float inv = 1f / Math.max(.001f, Mathf.len(dx, dy));
            dx *= inv;
            dy *= inv;
            float nx = x + step * direction * dx, ny = y + step * direction * dy;
            if (!view.contains(nx, ny) || !visibleWater(world.tileWorld(nx, ny)) || occupied.contains(cell(nx, ny))) break;
            // Integrate travel time along the curve, so the arrow accelerates in a strait.
            int j = i + direction;
            xs[j] = nx;
            ys[j] = ny;
            speeds[Math.min(i, j)] = speed;
            travel[j] = travel[i] + direction * step / (.16f + .3f * speed);
            i = j;
        }
        return i;
    }

    private static void render(int first, int last) {
        float weight = Math.max(.18f, 1.2f * pixel);
        float period = Math.max(98f, 540f * pixel);
        float speed = speeds[first];
        for (int i = first; i < last; i++) {
            float x = xs[i], y = ys[i], nx = xs[i + 1], ny = ys[i + 1];
            speed = Mathf.lerp(speed, speeds[i], .55f);
            if (speed < 1f) tint.set(slow).lerp(medium, Mathf.clamp((speed - .55f) / .45f));
            else tint.set(medium).lerp(fast, Mathf.clamp((speed - 1f) / .43f));
            float fade = Mathf.clamp(Math.min(i - first + .5f, last - i - .5f) / 4f);
            if (world.tileWorld(x, y).build != null) fade *= .15f;
            float age = Mathf.mod(Time.time - travel[i], period);
            float pulse = Mathf.clamp(1f - age / (period * .25f));
            Lines.stroke(weight * (1f + pulse * .55f));
            Draw.color(tint, fade * (.43f + .50f * pulse));
            Lines.line(x, y, nx, ny, false);
            float dt = travel[i + 1] - travel[i];
            if (age >= dt || fade < .32f) continue;
            float tipX = Mathf.lerp(x, nx, age / dt), tipY = Mathf.lerp(y, ny, age / dt);
            float length = Math.max(1.55f, 7f * pixel) / step;
            float dx = (nx - x) * length, dy = (ny - y) * length;
            Lines.stroke(weight * 1.8f);
            Draw.color(tint, fade);
            Lines.line(tipX - dx + .62f * dy, tipY - dy - .62f * dx, tipX, tipY);
            Lines.line(tipX - dx - .62f * dy, tipY - dy + .62f * dx, tipX, tipY);
        }
    }
}
