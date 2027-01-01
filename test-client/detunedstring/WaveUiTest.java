package detunedstring;

import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Gl;
import arc.graphics.gl.FrameBuffer;
import arc.graphics.gl.Shader;
import arc.struct.StringMap;
import arc.util.Buffers;
import arc.util.Reflect;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.ai.UnitStance;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.graphics.CacheLayer;
import mindustry.type.Liquid;
import mindustry.world.Tile;

import java.nio.ByteBuffer;

import static mindustry.Vars.*;

/** Sample the actual GPU fields in an isolated vanilla client with only the lighting JAR. */
public class WaveUiTest extends ClientLauncher {
    private static final int cx = 64 * tilesize, cy = 52 * tilesize, duration = 105;
    private static Fi dir;
    private final float[] open = new float[duration], coast = new float[duration];
    private final float[] through = new float[duration], blocked = new float[duration], thick = new float[duration];
    private Liquid water;
    private float originalViscosity;
    private int frame, density, half, spacing;
    private Object waves;
    private Shader original;
    private Unit ship;
    private ByteBuffer pixels;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 800;
        new SdlApplication(new WaveUiTest(), cfg);
    }

    private void check(boolean ok, String why) {
        if (!ok) throw new AssertionError("frame " + frame + " " + why);
    }

    private void install() {
        var mod = mods.locateMod("detuned-string-lighting");
        check(mod != null && mod.meta.hidden && !mod.hasContentErrors()
            && mods.locateMod("detuned-string") == null, "expected standalone lighting");
        Object effects = Reflect.get(mod.main, "renderer");
        waves = Reflect.get(effects, "waves");
        density = Reflect.get(waves, "density");
        check(density > 0 && tilesize % density == 0, "invalid grid density");
        spacing = tilesize / density;
        half = 12 * density;
        pixels = Buffers.newByteBuffer(2 * half * 6 * density * 4);
        original = ((CacheLayer.ShaderLayer)CacheLayer.water).shader;
        water = Blocks.deepwater.asFloor().liquidDrop;
        originalViscosity = water.viscosity;
        Core.settings.put("detach-camera", true);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("screenshake", 0);
        Core.settings.put("fpscap", 0);
        Core.settings.put("animatedwater", true);
        Core.settings.put("effects", true);
        Time.setDeltaProvider(() -> 1f);
    }

    private void map(boolean moving, boolean bank) {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Wave tank"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.unitCap = 20;
        world.loadGenerator(128, 104, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                boolean land = (bank && x == 68) || (x < 25 && y > 70);
                var floor = land ? Blocks.sand : Blocks.deepwater;
                // A stripe of each vanilla liquid away from the vessel's path.
                if (moving && y == 54 && x >= 62 && x <= 66) {
                    floor = switch (x) {
                        case 62 -> Blocks.tar;
                        case 63 -> Blocks.cryofluid;
                        case 65 -> Blocks.slag;
                        case 66 -> Blocks.arkyciteFloor;
                        default -> Blocks.deepwater;
                    };
                }
                tiles.set(x, y, new Tile(x, y, floor, Blocks.air, Blocks.air));
            }
            tiles.getn(19, 77).setBlock(Blocks.coreShard, Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        ui.hudfrag.shown = false;
        renderer.setScale(5f);
        renderer.camerascale = renderer.getScale();
        ship = UnitTypes.risso.spawn(Team.sharded, cx - (moving ? 8 * tilesize : 0), cy);
        ship.rotation = 0f;
        ship.command().setStance(UnitStance.holdFire);
    }

    // Read a fixed world rectangle, irrespective of the viewport padding of the FBO.
    // beginBind/endBind preserve the previous framebuffer without changing the viewport.
    private void read(String name) {
        FrameBuffer target = Reflect.get(waves, name);
        check(target != null, "missing GPU field " + name);
        int left = Reflect.get(waves, "left"), bottom = Reflect.get(waves, "bottom");
        int x = (cx - left) / spacing - half, y = (cy - bottom) / spacing - 3 * density;
        int w = 2 * half, h = 6 * density;
        check(x >= 0 && x + w <= target.getWidth() && y >= 0 && y + h <= target.getHeight(), "probe bounds");
        pixels.clear();
        target.beginBind();
        try {
            Gl.readPixels(x, y, w, h, Gl.rgba, Gl.unsignedByte, pixels);
        } finally {
            target.endBind();
        }
    }

    private int index(int x, int y) {
        return ((y + 3 * density) * 2 * half + x + half) * 4;
    }

    private float height(int x, int y) {
        int i = index(x, y);
        return (((pixels.get(i) & 255) << 8) + (pixels.get(i + 1) & 255) - 32768) / 32768f;
    }

    private void wake() {
        read("input");
        for (int x = 62; x <= 66; x++) {
            var floor = world.tile(x, 54).floor();
            int code = pixels.get(index((x - 64) * density, 2 * density) + 3) & 255;
            float viscosity = (code - 2f) / 252f;
            System.out.printf("[GPU] liquid=%s viscosity=%.3f encoded=%.3f%n",
                floor.liquidDrop.name, floor.liquidDrop.viscosity, viscosity);
            check(code > 0 && Math.abs(viscosity - floor.liquidDrop.viscosity) < 0.009f,
                "wrong viscosity in field for " + floor.name);
        }
        int bow = 0, stern = 0;
        float front = 0f, rear = 0f;
        for (int y = -3 * density; y < 3 * density; y++) for (int x = -half; x < half; x++) {
            int i = index(x, y);
            int r = pixels.get(i) & 255, g = pixels.get(i + 1) & 255;
            float distance = cx + (x + 0.5f) * spacing - ship.x;
            bow += r;
            stern += g;
            front += distance * r;
            rear += distance * g;
        }
        check(bow > 0 && stern > 0, "missing bow or stern source");
        read("current");
        float ahead = 0, aft = 0;
        for (int y = -3 * density; y < 3 * density; y++) for (int x = -half; x < half; x++) {
            float amplitude = Math.abs(height(x, y));
            if (cx + (x + 0.5f) * spacing > ship.x) ahead = Math.max(ahead, amplitude);
            else aft = Math.max(aft, amplitude);
        }
        System.out.printf("[GPU] bow=%d stern=%d centers=%.2f/%.2f heights=%.5f/%.5f%n",
            bow, stern, front / bow, rear / stern, ahead, aft);
        check(front / bow > rear / stern && ahead > 0.0001f && aft > 0.0001f, "ship wave field");
        shot("wave-wake");
    }

    private void shot(String name) {
        ScreenUtils.saveScreenshot(dir.child(name + ".png"));
    }

    private void impact(int tick, boolean bank, float viscosity, float[] near, float[] far) {
        if (tick == -15) {
            water.viscosity = viscosity;
            map(false, bank);
        }
        if (tick == -1) {
            check(ship.within(cx, cy, 0.1f), "impact moved");
            ship.kill();
        }
        if (tick < 0 || tick >= duration) return;
        if (tick == 12) {
            read("input");
            check(((pixels.get(index(4 * density, 0) + 3) & 255) == 0) == bank, "coast mask");
        }
        if (tick == 32) shot(bank ? "wave-shore" : viscosity == 0.5f ? "wave-open" : "wave-viscous");
        if (bank && tick == duration - 1) shot("wave-tail");
        read("current");
        if (near != null) near[tick] = height(2 * density, 0);
        far[tick] = height(6 * density, 0);
    }

    // Compare arrival as a fraction of each signal's own peak so attenuation
    // alone cannot delay a fixed absolute threshold crossing.
    private int arrival(float[] signal, float peak) {
        for (int i = 0; i < duration; i++) if (Math.abs(signal[i]) >= peak * 0.2f) return i;
        return duration;
    }

    private void restore() {
        if (water != null) water.viscosity = originalViscosity;
    }

    private void verify() {
        // Compare two otherwise identical impacts. The first wave crosses the
        // near probe before reaching the bank. A reflected wave returns later.
        int peakTick = 0, bounce = 0;
        float near = 0, echo = 0, tail = 0, far = 0, leak = 0, viscous = 0;
        for (int i = 0; i < duration; i++) {
            float delta = Math.abs(open[i] - coast[i]);
            if (Math.abs(open[i]) > near) {
                near = Math.abs(open[i]);
                peakTick = i;
            }
            if (delta > echo) {
                echo = delta;
                bounce = i;
            }
            far = Math.max(far, Math.abs(through[i]));
            leak = Math.max(leak, Math.abs(blocked[i]));
            viscous = Math.max(viscous, Math.abs(thick[i]));
            if (i >= duration - 20) tail = Math.max(tail, Math.abs(coast[i]));
        }
        System.out.printf("[GPU] near=%.6f at %d echo=%.6f at %d tail=%.6f far=%.6f blocked=%.6f%n",
            near, peakTick, echo, bounce, tail, far, leak);
        check(near > 0.001f && far > 0.0001f && far < near, "propagation into open water");
        check(leak <= 1f / 32768f, "wave crossed the sand bank");
        check(echo > 0.0001f && bounce > peakTick + 4, "no delayed shore echo");
        check(tail < near * 0.35f, "wave failed to subside");
        int thinTick = arrival(through, far), thickTick = arrival(thick, viscous);
        System.out.printf("[GPU] viscosity=0.5 arrival=%d peak=%.6f viscosity=0.9 arrival=%d peak=%.6f%n",
            thinTick, far, thickTick, viscous);
        check(viscous > 0 && viscous < far && thickTick > thinTick, "viscosity must slow and attenuate waves");
        check(water.viscosity == originalViscosity, "water viscosity not restored");
        System.out.println("[PASS] GPU bow and stern, shore echo, blockage, viscosity, fade and shader restoration");
        System.exit(0);
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded) return;
            frame++;
            if (frame >= 8 && frame < 22 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (frame == 8) {
                install();
                map(true, false);
            }
            if (frame < 8) return;
            Core.camera.position.set(cx, cy);
            if (!player.dead()) player.unit().set(150, 650);
            check(((CacheLayer.ShaderLayer)CacheLayer.water).shader == original, "water shader not restored");
            if (frame < 72) {
                ship.rotation = 0f;
                ship.vel.set(1.05f, 0f);
            } else if (frame == 72) {
                wake();
            }
            // The first and third maps differ only in the viscosity of the same
            // deepwater floor's liquid. Stop before the secondary sinking pulse.
            int tick = frame - 90, interval = duration + 20;
            impact(tick, false, 0.5f, open, through);
            impact(tick - interval, true, 0.5f, coast, blocked);
            impact(tick - 2 * interval, false, 0.9f, null, thick);
            if (tick == 2 * interval + duration) {
                restore();
                verify();
            }
        } catch (Throwable t) {
            restore();
            t.printStackTrace();
            System.exit(1);
        }
    }
}
