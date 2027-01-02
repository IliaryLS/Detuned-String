package detunedstring.graphics;

import mindustry.content.Blocks;

import java.lang.reflect.AccessibleObject;

import static mindustry.Vars.*;

/** Compare the same impact in open water, behind a breakwater and across a continuous shore. */
public final class WaterRippleTest {
    private static final int x = 36, y = 34;
    private static final float cx = x * tilesize, cy = y * tilesize;
    private static final int steps = 200;

    private static final class Probe {
        final float[] amplitude = new float[steps];
        float peak, tail, crest, trough;

        void record(int tick, float height) {
            check(Float.isFinite(height), "non-finite wave sample at step " + tick);
            crest = Math.max(crest, height);
            trough = Math.min(trough, height);
            amplitude[tick] = Math.abs(height);
            peak = Math.max(peak, amplitude[tick]);
            if (tick >= steps * 3 / 4) tail = Math.max(tail, amplitude[tick]);
        }

        // Ignore the tiny numerical precursor ahead of a finite-difference wave front.
        int arrival() {
            for (int i = 0; i < steps; i++) if (amplitude[i] > peak * 0.05f) return i;
            return steps;
        }
    }

    private record Trace(Probe near, Probe far, Probe slope) {
        void checkBlocked(String obstacle) {
            check(near.peak > 0f, "impact suppressed near " + obstacle);
            check(far.peak == 0f, "wave crossed " + obstacle + " at step " + far.arrival() + ", peak " + far.peak);
        }
    }

    private static Trace observe(Class<?> ripple) throws ReflectiveOperationException {
        return observe(ripple, cx, cy, cx + 6 * tilesize, cy);
    }

    private static Trace observe(Class<?> ripple, float impactX, float impactY, float farX, float farY)
        throws ReflectiveOperationException {
        // The packaged mod and its tests belong to different class loaders.
        var surface = ripple.getClassLoader().loadClass("detunedstring.graphics.WaterProjection");
        var projection = surface.getDeclaredConstructor();
        var constructor = ripple.getDeclaredConstructor(float.class, float.class, float.class, surface);
        var disturb = ripple.getDeclaredMethod("disturb", float.class, float.class, float.class);
        var step = ripple.getDeclaredMethod("step");
        var height = ripple.getDeclaredMethod("height", float.class, float.class);
        var slope = ripple.getDeclaredMethod("slope", float.class, float.class);
        AccessibleObject.setAccessible(new AccessibleObject[]{projection, constructor, disturb, step, height, slope}, true);
        var field = constructor.newInstance(cx, cy, 30f, projection.newInstance());
        var trace = new Trace(new Probe(), new Probe(), new Probe());
        disturb.invoke(field, impactX, impactY, 1f);
        check((float)slope.invoke(field, cx - 40 * tilesize, cy) == 0f, "slope outside wave field");
        for (int tick = 0; tick < steps; tick++) {
            trace.near.record(tick, (float)height.invoke(field, cx + 2 * tilesize, cy));
            trace.far.record(tick, (float)height.invoke(field, farX, farY));
            trace.slope.record(tick, (float)slope.invoke(field, farX, farY));
            step.invoke(field);
        }
        return trace;
    }

    public static void run(ClassLoader loader) throws ReflectiveOperationException {
        state.rules.fog = false;
        Class<?> ripple = loader.loadClass("detunedstring.graphics.WaterRipple");
        Trace open = observe(ripple);
        check(open.far.peak > 0f && open.near.peak > open.far.peak, "wave did not spread and weaken");
        check(open.far.crest > 0f && open.far.trough < 0f, "missing crest or trough at the far probe");
        int delay = open.far.arrival() - open.near.arrival();
        check(open.near.arrival() > 0 && delay >= 16 && delay <= 40, "incorrect travel time across four tiles " + delay);
        check(open.near.tail < open.near.peak * 0.5f && open.far.tail < open.far.peak * 0.5f,
            "wave did not subside");
        check(open.slope.amplitude[0] == 0f && open.slope.arrival() > open.near.arrival(),
            "reflection shifted before the wave arrived");
        check(open.slope.crest > 0f && open.slope.trough < 0f, "reflection did not bend both ways");
        check(open.slope.tail < open.slope.peak * 0.5f, "reflection distortion did not subside");

        // The source and both probes stay on water. Only the route between them changes.
        for (int row = y - 2; row <= y + 2; row++) world.tile(x + 3, row).setFloor(Blocks.stone.asFloor());
        Trace around = observe(ripple);
        check(around.far.peak > open.far.peak * 0.001f && around.far.arrival() > open.far.arrival() + 2
            && around.far.arrival() < 100,
            "no delayed wave around short breakwater");

        for (int row = 0; row < world.height(); row++) world.tile(x + 3, row).setFloor(Blocks.stone.asFloor());
        Trace blocked = observe(ripple);
        blocked.checkBlocked("continuous shore");
        check(blocked.slope.peak == 0f, "reflection distorted beyond a continuous shore");

        // Hit just inside the last wet tile. Sample the first wet cell across the bank
        // before the first step as well as during propagation.
        float edge = cx + 2.5f * tilesize, top = cy + 0.5f * tilesize;
        observe(ripple, edge - 0.125f, cy + 1f, edge + tilesize + 1f, cy + 1f).checkBlocked("one-tile bank");

        // Move the upper bank one tile left. Two water cells now touch only at a corner.
        for (int row = y + 1; row < world.height(); row++) {
            world.tile(x + 3, row).setFloor(world.tile(x + 2, row).floor());
            world.tile(x + 2, row).setFloor(Blocks.stone.asFloor());
        }
        observe(ripple, edge - 0.125f, top - 0.125f, edge + 1f, top + 1f).checkBlocked("diagonal bank");
        checkIceRegistry(loader);
        System.out.println("[PASS] Ripple delay and decay, steps near=" + open.near.arrival() + " far="
            + open.far.arrival() + " detour=" + around.far.arrival() + " dry bank and diagonal corner sealed");
    }

    private static void checkIceRegistry(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> surfaces = loader.loadClass("detunedstring.graphics.SurfaceEffects");
        var iceMethod = surfaces.getMethod("ice", mindustry.world.Tile.class);
        var surfaceMethod = surfaces.getMethod("iceSurface", mindustry.world.blocks.environment.Floor.class);
        var registerMethod = surfaces.getMethod("registerIce", mindustry.world.blocks.environment.Floor.class, float.class, boolean.class);
        var unregisterMethod = surfaces.getMethod("unregisterIce", mindustry.world.blocks.environment.Floor.class);

        var iceSpec = surfaceMethod.invoke(null, Blocks.ice.asFloor());
        var redSpec = surfaceMethod.invoke(null, Blocks.redIce.asFloor());
        var snowSpec = surfaceMethod.invoke(null, Blocks.iceSnow.asFloor());
        check(iceSpec != null && redSpec != null && snowSpec != null, "default vanilla ice surfaces missing");
        check(iceSpec.getClass().getField("highlightBands").getBoolean(iceSpec), "ice should enable highlight bands");
        check(!snowSpec.getClass().getField("highlightBands").getBoolean(snowSpec), "iceSnow should stay smooth frosted");

        var stone = Blocks.stone.asFloor();
        world.tile(12, 12).setFloor(stone);
        check(!(boolean)iceMethod.invoke(null, world.tile(12, 12)), "stone must not default to ice");
        registerMethod.invoke(null, stone, 0.72f, true);
        try {
            check((boolean)iceMethod.invoke(null, world.tile(12, 12)), "registered custom floor must reflect as ice");
            var custom = surfaceMethod.invoke(null, stone);
            check(Math.abs(custom.getClass().getField("gloss").getFloat(custom) - 0.72f) < 0.001f, "custom ice gloss");
        } finally {
            unregisterMethod.invoke(null, stone);
        }
        check(!(boolean)iceMethod.invoke(null, world.tile(12, 12)), "unregistered custom floor still reflected");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
