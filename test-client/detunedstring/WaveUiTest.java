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
import mindustry.content.Fx;
import mindustry.content.UnitTypes;
import mindustry.core.ContentLoader;
import mindustry.entities.Damage;
import mindustry.entities.bullet.ArtilleryBulletType;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.entities.bullet.ExplosionBulletType;
import mindustry.game.Team;
import mindustry.gen.Bullet;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.graphics.CacheLayer;
import mindustry.type.Liquid;
import mindustry.world.Tile;

import java.nio.ByteBuffer;
import java.util.Arrays;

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
    private static final String[] scenes = {"caliber", "splash", "splash+fx", "shells", "blasts", "artillery",
        "land/absorbed/control/removed/air", "ship/aircraft", "instant blasts"};
    private static final int[] pair = {-7, 7}, exclusions = {-9, -3, 0, 3, 9};
    private final int[][] peaks = new int[scenes.length][], injections = new int[scenes.length][];
    private ContentLoader vanilla;
    private Bullet absorbed, removed;
    private final Unit[] targets = new Unit[2];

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
        map(moving, bank, false);
    }

    private void map(boolean moving, boolean bank, boolean range) {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Wave tank"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.unitCap = 20;
        world.loadGenerator(128, 104, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                boolean land = (bank && x == 68) || (x < 25 && y > 70);
                var floor = land ? Blocks.sand : Blocks.deepwater;
                if (range && !land) {
                    int depth = 67 - Math.abs(x - 64) * 2 / 3 + Math.round((float)Math.sin(x * 0.65)) - y;
                    floor = depth < 0 ? Blocks.sand : depth == 0 ? Blocks.sandWater :
                        depth < 3 ? Blocks.water : Blocks.deepwater;
                }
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
                boolean rocks = range && floor == Blocks.sand && y >= 60 && Math.abs(x - 64) >= 13;
                tiles.set(x, y, new Tile(x, y, floor, Blocks.air, rocks ? Blocks.sandWall : Blocks.air));
            }
            tiles.getn(19, 77).setBlock(Blocks.coreShard, Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        ui.hudfrag.shown = false;
        renderer.setScale(5f);
        renderer.camerascale = renderer.getScale();
        if (range) return;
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

    private void liquids() {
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
    }

    private void wake() {
        read("input");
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

    private final float[] coastNear = new float[duration], coastFar = new float[duration];
    private int forced, released;
    private float stopX;

    private void stopping(int t) {
        if (t == 0) stopX = ship.x;
        ship.vel.setZero();
        check(Math.abs(ship.x - stopX) < 0.01f, "ship did not stop");
        if (Boolean.getBoolean("detuned.recordWater") && t < 100) shot("stop-%03d".formatted(40 + t));
        read("input");
        int drive = 0, release = 0;
        for (int i = 0; i < pixels.limit(); i += 4) {
            drive += (pixels.get(i) & 255) + (pixels.get(i + 1) & 255);
            release += pixels.get(i + 2) & 255;
        }
        if (drive > 0) forced++;
        if (release > 0) released++;
        read("current");
        int x = Math.round((stopX - cx) / spacing);
        coastNear[t] = height(x + 3 * density, 0);
        coastFar[t] = height(x + 7 * density, 0);
        if (t == 22) shot("wave-stop");
        if (t != duration - 1) return;
        float near = 0, far = 0, tail = 0;
        for (int i = 0; i < duration; i++) {
            near = Math.max(near, Math.abs(coastNear[i]));
            far = Math.max(far, Math.abs(coastFar[i]));
            if (i > 90) tail = Math.max(tail, Math.abs(coastFar[i]));
        }
        int first = arrival(coastNear, near), second = arrival(coastFar, far);
        System.out.printf("[GPU] stopped forced=%d release=%d near=%.6f at %d far=%.6f at %d tail=%.6f%n",
            forced, released, near, first, far, second, tail);
        check(forced <= 4 && released == 1, "stationary ship keeps driving the wave");
        check(near > far && far > 0.005f && first < second && second < 64 && tail < far * 0.2f,
            "wake did not travel and fade after stopping");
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
        if (vanilla != null) {
            content = vanilla;
            vanilla = null;
        }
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
    }

    // Test-only content is registered through the normal constructor in a copy
    // of the vanilla content loader. The live registry is restored between maps.
    private Bullet shell(int dx, float size, float radius, boolean visual, boolean airOnly) {
        return shell(new BasicBulletType(1f, 15f), dx, size, radius, visual, airOnly);
    }

    private Bullet shell(BasicBulletType type, int dx, float size, float radius, boolean visual, boolean airOnly) {
        type.lifetime = 10f;
        type.width = type.height = type.hitSize = size;
        type.shrinkY = 0f;
        type.collidesGround = !airOnly;
        type.collidesAir = airOnly;
        type.splashDamage = radius > 0 ? 15f : 0f;
        type.splashDamageRadius = radius;
        type.trailEffect = Fx.none;
        type.hitEffect = visual ? Fx.massiveExplosion : Fx.none;
        type.despawnEffect = Fx.none;
        type.init();
        type.load();
        check(content.bullets().get(type.id) == type, "unregistered shell");
        // The first update of a new bullet does not move it.
        return type.create(null, Team.sharded, cx + dx * tilesize, cy + type.lifetime - 1, 270f);
    }

    private void launch(int scene) {
        switch (scene) {
            case 0 -> {
                shell(-7, 3f, 0f, false, false);
                shell(7, 15f, 0f, false, false);
            }
            case 1, 2 -> {
                // Identical physical payloads with and without an oversized visual.
                shell(-7, 6f, 8f, scene == 2, false);
                shell(7, 6f, 40f, scene == 2, false);
            }
            case 3 -> {
                shell(-7, 10f, 0f, false, false);
                shell(7, 10f, 40f, true, false);
            }
            case 5 -> {
                shell(new ArtilleryBulletType(1f, 15f), -7, 6f, 8f, true, false);
                shell(new ArtilleryBulletType(1f, 15f), 7, 6f, 40f, true, false);
            }
            case 7 -> {
                // Crossing three tiles in one tick puts the end of the shot well
                // past its true contact point. Both targets take splash and direct damage.
                for (int i = 0; i < pair.length; i++) {
                    int x = cx + pair[i] * tilesize;
                    Unit u = targets[i] = (i == 0 ? UnitTypes.risso : UnitTypes.flare).spawn(Team.sharded, x, cy - 6);
                    u.command().setStance(UnitStance.holdFire);
                    var type = new BasicBulletType(26f, 3f);
                    type.lifetime = 8f;
                    type.splashDamage = 4f;
                    type.splashDamageRadius = 18f;
                    type.hitEffect = Fx.blastExplosion;
                    type.despawnEffect = Fx.none;
                    type.init();
                    type.load();
                    type.create(null, Team.crux, x, cy + 12, 272f);
                }
            }
            case 8 -> {
                for (int dx : pair) {
                    var type = new ExplosionBulletType(15f, dx < 0 ? 8f : 40f);
                    type.init();
                    type.load();
                    type.create(null, Team.sharded, cx + dx * tilesize, cy, 0f);
                }
            }
            case 6 -> {
                world.tile(55, 52).setFloor(Blocks.sand.asFloor());
                shell(-9, 6f, 24f, true, false);
                absorbed = shell(-3, 6f, 24f, true, false);
                shell(0, 6f, 24f, true, false);
                removed = shell(3, 6f, 24f, true, false);
                shell(9, 6f, 24f, true, true);
            }
        }
    }

    private void ordnance(int elapsed) {
        int scene = elapsed / 40, t = elapsed % 40;
        boolean negative = scene == 6;
        if (t == 0) {
            map(false, false, true);
            peaks[scene] = new int[negative ? exclusions.length : pair.length];
            injections[scene] = new int[peaks[scene].length];
            vanilla = content;
            content = vanilla.copy();
        }
        if (t == 8) launch(scene);
        if (negative && t == 13) {
            check(absorbed.isAdded() && removed.isAdded(), "premature bullet expiry");
            absorbed.absorb();
            removed.remove();
        }
        if (scene == 4 && t == 18) {
            check(Groups.bullet.isEmpty(), "unexpected projectile at independent explosion");
            Damage.dynamicExplosion(cx - 7 * tilesize, cy, 0f, 0f, 0f, 8f, true);
            Damage.dynamicExplosion(cx + 7 * tilesize, cy, 0f, 0f, 0f, 24f, true);
        }
        if (t >= 9 && t <= 30 && Reflect.get(waves, "input") != null) {
            read("input");
            int[] locations = negative ? exclusions : pair;
            for (int i = 0; i < locations.length; i++) {
                int x0 = locations[i] * density;
                int peak = 0;
                for (int y = -density; y < 2 * density; y++) for (int x = x0 - density; x < x0 + density; x++) {
                    peak = Math.max(peak, pixels.get(index(x, y) + 2) & 255);
                }
                peaks[scene][i] = Math.max(peaks[scene][i], peak);
                if (peak > 0) injections[scene][i]++;
            }
        }
        if (t == 23 && scene == 0) shot("wave-spray");
        if (t == 36 && scene == 3) shot("wave-shells");
        if (t == 36 && scene == 1) shot("wave-size");
        if (t == 30 && scene == 4) shot("wave-blasts");
        if (t != 39) return;
        check(Groups.bullet.isEmpty(), "projectiles did not expire");
        restore();
        System.out.printf("[GPU] %s peaks=%s frames=%s%n", scenes[scene],
            Arrays.toString(peaks[scene]), Arrays.toString(injections[scene]));
        if (scene == 7) {
            for (Unit u : targets) check(u.damaged(), "projectile missed " + u.type.name);
            check(peaks[7][0] > 0 && injections[7][0] == 1 && peaks[7][1] == 0, "direct hit filtering");
        }
        if (scene != scenes.length - 1) return;
        for (int n : new int[]{0, 1, 2, 3, 4, 5, 8}) {
            check(peaks[n][0] > 0 && peaks[n][1] > peaks[n][0], "missing size response: " + scenes[n]);
            check(injections[n][0] == 1 && injections[n][1] == 1, "duplicate pulse: " + scenes[n]);
        }
        check(Arrays.equals(peaks[1], peaks[2]), "visual explosion changed the shell's splash");
        check(peaks[6][2] > 0, "missing positive control");
        for (int n : new int[]{0, 1, 3, 4}) check(peaks[6][n] == 0, "unexpected impact at " + exclusions[n]);
        System.out.println("[PASS] Natural shell expiry, splash radius, visual de-duplication, independent blasts and exclusions");
    }

    // Run a concentrated salvo even when capture is off. Recording at 30 fps
    // shows each simulation tick and makes the travelling fronts easier to see.
    private void salvo(int t) {
        boolean record = Boolean.getBoolean("detuned.recordWater");
        if (t == 0) {
            map(false, false, true);
            vanilla = content;
            content = vanilla.copy();
        }
        if (t == 8) {
            for (int dx = -10; dx <= 10; dx += 2) shell(dx, 6, 20 + dx, false, false);
        }
        if (t == 18) {
            read("input");
            int sources = 0;
            for (int x = -10; x <= 10; x += 2) {
                if ((pixels.get(index(x * density, 0) + 2) & 255) > 0) {
                    sources++;
                    check(x >= -4, "weakest impacts displaced strong sources");
                }
            }
            check(sources == 8, "salvo budget: " + sources);
            System.out.println("[PASS] Kept the eight strongest impacts in a salvo of eleven");
            restore();
            if (!record) System.exit(0);
        }
        if (t == 20) {
            map(false, false, true);
            vanilla = content;
            content = vanilla.copy();
        }
        if (!record || t < 26) return;
        int k = t - 26;
        if (k == 4 || k == 94) {
            for (int dx : pair) {
                int size = k == 4 ? (dx < 0 ? 5 : 17) : 9;
                int radius = k == 4 ? 0 : dx < 0 ? 8 : 40;
                Bullet b = shell(dx, size, radius, false, false);
                b.set(b.x, cy + 39);
                b.vel.set(0, -3f);
                b.lifetime = 14f;
                if (radius > 0) b.type.hitEffect = dx < 0 ? Fx.explosion : Fx.massiveExplosion;
            }
        }
        if (k == 168) {
            ship = UnitTypes.risso.spawn(Team.sharded, cx - 136, cy + 10);
            ship.command().setStance(UnitStance.holdFire);
        }
        if (k >= 168) {
            ship.rotation = 0;
            ship.vel.set(1.52f, 0);
            if (k >= 182 && k <= 234 && (k - 182) % 13 == 0) {
                int j = (k - 182) / 13;
                Bullet b = shell(-9 + j * 4, 8, j == 4 ? 40 : 16, false, false);
                b.set(b.x, cy - 80f);
                b.vel.set(0, 4f);
                b.lifetime = 14f + (j % 2) * 3f;
                b.type.hitEffect = j == 4 ? Fx.massiveExplosion : Fx.explosion;
            }
        }
        shot("salvo-%03d".formatted(k));
        if (k == 299) {
            restore();
            System.exit(0);
        }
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
            if (frame == 28) {
                liquids();
                for (int x = 62; x <= 66; x++) world.tile(x, 54).setFloor(Blocks.deepwater.asFloor());
            }
            if (frame < 72) {
                ship.rotation = 0f;
                ship.vel.set(1.05f, 0f);
                if (frame >= 32 && Boolean.getBoolean("detuned.recordWater")) shot("stop-%03d".formatted(frame - 32));
            } else if (frame == 72) {
                wake();
            }
            if (frame >= 72 && frame < 72 + duration) stopping(frame - 72);
            // The first and third maps differ only in the viscosity of the same
            // deepwater floor's liquid. Stop before the secondary sinking pulse.
            int tick = frame - 90 - duration, interval = duration + 20;
            impact(tick, false, 0.5f, open, through);
            impact(tick - interval, true, 0.5f, coast, blocked);
            impact(tick - 2 * interval, false, 0.9f, null, thick);
            int extra = tick - 2 * interval - duration;
            if (extra == 0) {
                restore();
                verify();
            }
            if (extra >= scenes.length * 40) salvo(extra - scenes.length * 40);
            else if (extra >= 0) ordnance(extra);
        } catch (Throwable t) {
            restore();
            t.printStackTrace();
            System.exit(1);
        }
    }
}
