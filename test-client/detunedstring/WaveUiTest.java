package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Gl;
import arc.graphics.Texture;
import arc.graphics.g2d.Draw;
import arc.graphics.gl.FrameBuffer;
import arc.graphics.gl.Shader;
import arc.math.geom.Vec2;
import arc.scene.ui.Slider;
import arc.scene.ui.layout.Table;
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
import mindustry.content.Weathers;
import mindustry.core.ContentLoader;
import mindustry.core.GameState.State;
import mindustry.entities.Damage;
import mindustry.entities.Effect;
import mindustry.entities.Puddles;
import mindustry.entities.abilities.Ability;
import mindustry.entities.bullet.ArtilleryBulletType;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.entities.bullet.ExplosionBulletType;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Bullet;
import mindustry.gen.EffectState;
import mindustry.gen.Groups;
import mindustry.gen.Legsc;
import mindustry.gen.Unit;
import mindustry.graphics.CacheLayer;
import mindustry.graphics.Layer;
import mindustry.type.Liquid;
import mindustry.type.UnitType;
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
    private Object effects, waves;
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
        effects = Reflect.get(mod.main, "renderer");
        waves = Reflect.get(effects, "waves");
        density = Reflect.get(waves, "density");
        check(density > 0 && tilesize % density == 0, "invalid grid density");
        spacing = tilesize / density;
        half = 12 * density;
        pixels = Buffers.newByteBuffer(2 * half * 2 * half * 4);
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
        if (moving) ship = spawn(UnitTypes.risso, -8);
    }

    private Unit spawn(UnitType type, int dx) {
        Unit u = type.spawn(Team.sharded, cx + dx * tilesize, cy);
        u.rotation = 0f;
        if (u.isCommandable()) u.command().setStance(UnitStance.holdFire);
        return u;
    }

    // Read a fixed world rectangle, irrespective of the viewport padding of the FBO.
    // beginBind/endBind preserve the previous framebuffer without changing the viewport.
    private void read(String name) {
        read(name, 1);
    }

    private void read(String name, int stride) {
        FrameBuffer target = Reflect.get(waves, name);
        check(target != null, "missing GPU field " + name);
        int left = Reflect.get(waves, "left"), bottom = Reflect.get(waves, "bottom");
        int x = ((cx - left) / spacing - half) / stride, y = ((cy - bottom) / spacing - half) / stride;
        int w = 2 * half / stride, h = w;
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
        return ((y + half) * 2 * half + x + half) * 4;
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
    private float stopX, sailingPeak;
    private final int[] crest = new int[3];

    private int section;
    private float runningReturn;

    // Hold one world-space cross-section still while the stern moves away.
    // Follow the two inner peaks until they meet at the centre of the wake.
    private void returnFlow(int t) {
        read("current");
        if (t == 0) section = Math.round((ship.x - cx) / spacing) - 9;
        for (int side : new int[]{1, -1}) {
            int offset = 0;
            float high = 0f;
            for (int d = 0; d <= 4; d++) {
                float h = height(section, side == 1 ? d : -1 - d);
                if (h > high) {
                    high = h;
                    offset = d;
                }
            }
            System.out.printf("[RETURN] sailing tick=%d side=%d offset=%d peak=%.5f%n", t, side, offset, high);
            check(high > 0.003f && (t == 0 ? offset >= 2 : t == 4 ? offset <= 3 : offset <= 1),
                "missing converging wake during motion");
        }
        if (t == 8) {
            runningReturn = height(section, 0);
            check(runningReturn > 0.007f, "return only appears after stop");
        }
    }

    // Independently follow a crest on each of the three outward rays.
    private void followCrest(int t, int ray, int x, int dx, int dy, int limit) {
        int best = 0;
        float high = 0f;
        for (int d = Math.max(8, crest[ray] - 1); d < limit; d++) {
            float h = height(x + d * dx, d * dy);
            if (h > high) {
                high = h;
                best = d;
            }
        }
        check(high > 0.003f && (t == 0 || best >= crest[ray] && best <= crest[ray] + 2),
            "lost travelling crest " + ray + " at tick " + t + " (" + crest[ray] + " -> " + best + ")");
        crest[ray] = best;
    }

    private void stopping(int t) {
        if (t == 0) stopX = ship.x;
        ship.vel.setZero();
        check(Math.abs(ship.x - stopX) < 0.01f, "ship did not stop");
        if (Boolean.getBoolean("detuned.recordWater") && t < 100) shot("stop-%03d".formatted(40 + t));
        read("input");
        int drive = 0, impact = 0;
        for (int i = 0; i < pixels.limit(); i += 4) {
            drive += (pixels.get(i) & 255) + (pixels.get(i + 1) & 255);
            impact += pixels.get(i + 2) & 255;
        }
        // t=0 was rendered before velocity was cleared. From the next
        // tick on the surface has neither a pressure source nor an impact.
        check((t == 0 ? drive > 0 : drive == 0) && impact == 0, "unexpected wake source at " + t);
        read("current");
        int x = Math.round((stopX - cx) / spacing);
        coastNear[t] = height(x + 3 * density, 0);
        coastFar[t] = height(x + 7 * density, 0);
        if (t <= 10) {
            float peak = 0f;
            for (int i = -half; i < half; i++) for (int j = -3 * density; j < 3 * density; j++) {
                peak = Math.max(peak, Math.abs(height(i, j)));
            }
            if (t == 0) sailingPeak = peak;
            check(peak <= sailingPeak * 1.05f, "stop generated a higher wave");
            followCrest(t, 0, x, 1, 0, 4 * density);
            followCrest(t, 1, x - 10, 0, 1, 5 * density);
            followCrest(t, 2, x - 10, 0, -1, 5 * density);
            System.out.printf("[GPU] Unforced wake tick=%d peak=%.5f crest=%s%n", t, peak, Arrays.toString(crest));
            if (t == 10) for (int d : crest) check(d >= 18, "stalled wake");
        }
        if (t == 7) {
            float centre = height(x - 10, 0);
            System.out.printf("[RETURN] sailing=%.6f stopped=%.6f%n", runningReturn, centre);
            check(centre > 0f && centre < 1.30f * runningReturn, "sudden centreline surge");
        }
        if (t == 22) shot("wave-stop");
        if (t != duration - 1) return;
        float near = 0, far = 0, tail = 0;
        for (int i = 0; i < duration; i++) {
            near = Math.max(near, Math.abs(coastNear[i]));
            far = Math.max(far, Math.abs(coastFar[i]));
            if (i > 90) tail = Math.max(tail, Math.abs(coastFar[i]));
        }
        int first = arrival(coastNear, near), second = arrival(coastFar, far);
        System.out.printf("[GPU] stopped near=%.6f at %d far=%.6f at %d tail=%.6f%n",
            near, first, far, second, tail);
        check(near > far && far > 0.005f && first < second && second < 64 && tail < far * 0.2f,
            "wake did not travel and fade after stopping");
    }

    // Full speed in deep water, then brake linearly for 18 ticks. Track the
    // strongest crest ahead of the hull and in a stationary stern section.
    private int brakeBow, brakeSide, brakeSection;

    private void braking(int tick) {
        if (tick == 0) {
            map(false, false);
            ship = spawn(UnitTypes.minke, -8);
        }
        int t = tick - 48;
        ship.rotation = 0f;
        ship.vel.set(ship.speed() * Math.min(1f, Math.max(0f, 1f - (t + 1) / 18f)), 0f);
        if (t != 0 && t != 9 && t != 16 && t != 18) return;
        read("input");
        int bow = source(1, 0), stern = source(-2, 1);
        if (t == 0) check(bow > 220 && stern > 210, "missing full-speed pressure");
        if (t == 9) check(bow > 80 && bow < 165 && stern > 70 && stern < 130, "half speed pressure");
        if (t == 16) check(bow > 0 && bow < 16 && stern > 0 && stern < 16, "slow hull still drives a high wave");
        if (t == 18) check(bow == 0 && stern == 0, "braking left a stationary source");
        read("current");
        int x = Math.round((ship.x - cx) / spacing);
        if (t == 0) brakeSection = x - 12;
        int front = 8, side = 6;
        for (int d = front + 1; d < 4 * density; d++) {
            if (height(x + d, 0) > height(x + front, 0)) front = d;
        }
        for (int d = side + 1; d < 5 * density; d++) {
            if (height(brakeSection, d) > height(brakeSection, side)) side = d;
        }
        System.out.printf("[BRAKE] tick=%d pressure=%d/%d bow=%d side=%d%n", t, bow, stern, front, side);
        if (t == 0) {
            brakeBow = front;
            brakeSide = side;
        }
        if (t == 16) {
            check(front >= brakeBow + 6 && height(x + front, 0) > 0.01f, "bow crest pinned while braking");
            check(side >= brakeSide + 6 && height(brakeSection, side) > 0.001f, "stern crest pinned while braking");
        }
    }

    private int[] cruiseRows;
    private boolean[] driven;
    private float pressureDrift;
    private final double[] stopSlope = new double[2], stopDistance = new double[2];
    private float idleWash;
    private boolean sampleWash;
    private byte[] clearWater, whiteWater;

    private byte[] sampleStern() {
        Draw.flush();
        var p = Core.camera.project(cx, cy);
        return ScreenUtils.getFrameBufferPixels((int)p.x - 90, (int)p.y - 24, 180, 48, false);
    }

    // Isolate the wash from both the water shader and the reflection beneath it.
    // A white overlay lifts all channels, including red over deep blue water.
    private float wash() {
        int red = 0, green = 0, blue = 0;
        for (int i = 0; i < clearWater.length; i += 4) {
            red += (whiteWater[i] & 255) - (clearWater[i] & 255);
            green += (whiteWater[i + 1] & 255) - (clearWater[i + 1] & 255);
            blue += (whiteWater[i + 2] & 255) - (clearWater[i + 2] & 255);
        }
        // Red and green can gain the same byte in a nearly faded trail.
        check(red >= green && green > blue && blue > 0, "tinted or missing stern foam");
        return (red + green + blue) * 4f / (3 * clearWater.length);
    }

    // Translation along X preserves each row's integrated pressure. Compare
    // R and G separately so a travelling band cannot hide in a signed sum.
    private void cruisePressure(int t) {
        read("input");
        if (t == 0) driven = new boolean[half * half];
        Arrays.fill(driven, false);
        int[] rows = new int[4 * half];
        int total = 0, delta = 0;
        for (int y = -half; y < half; y++) for (int x = -half; x < half; x++) {
            int i = index(x, y);
            int r = pixels.get(i) & 255, g = pixels.get(i + 1) & 255;
            if ((r | g | pixels.get(i + 2)) == 0) continue;
            check(y >= -6 * density && y < 6 * density, "forced distant wake");
            driven[(y + half) / 2 * half + (x + half) / 2] = true;
            rows[2 * (y + half)] += r;
            rows[2 * (y + half) + 1] += g;
            total += r + g;
        }
        if (t > 44) {
            check(total == 0, "stationary hull still driving waves");
            return;
        }
        // t=44 was rendered before the first zero-velocity command.
        check(total > 0 && (t == 44 || ship.vel.len() > 0.9f), "missing cruise pressure");
        if (t == 0) cruiseRows = rows;
        for (int i = 0; i < rows.length; i++) delta += Math.abs(rows[i] - cruiseRows[i]);
        pressureDrift = Math.max(pressureDrift, (float)delta / total);
    }

    // Each swell texel spans four pressure cells. Follow the distribution
    // of slope on each side, independent of crest spacing or phase.
    private void cruiseSwell(int t) {
        read("swell", 2);
        for (int side = 0; side < 2; side++) {
            double sum = 0, moment = 0, free = 0;
            for (int d = 0; d < half / 2; d++) {
                int y = side == 0 ? half / 2 + d : half / 2 - 1 - d;
                for (int x = 0; x < half; x++) {
                    int cell = y * half + x, i = cell * 4;
                    int dx = (pixels.get(i) & 255) - (pixels.get(i + 1) & 255);
                    int dy = (pixels.get(i + 2) & 255) - (pixels.get(i + 3) & 255);
                    double slope = Math.sqrt(dx * dx + dy * dy) / 255d;
                    sum += slope;
                    moment += slope * (2 * d + 1) * spacing;
                    if (!driven[cell] && 2 * d >= 4 * density) free += slope;
                }
            }
            double distance = sum == 0 ? 0 : moment / sum;
            System.out.printf("[CRUISE] t=%d side=%d x=%.2f pressureDrift=%.5f slope=%.3f free=%.3f distance=%.2f%n",
                t, side, ship.x - cx, pressureDrift, sum, free, distance);
            check(free > 0, "no unforced swell on side " + side);
            if (t == 44) {
                stopSlope[side] = sum;
                stopDistance[side] = distance;
            }
            if (t == 68) {
                check(distance > stopDistance[side] + 2f * spacing, "swell did not move out after stopping");
                check(sum < stopSlope[side], "swell did not decay after stopping");
            }
        }
    }

    // Sail at full speed, stop for 24 ticks and restart on the same heading.
    private void cruising(int tick) {
        if (tick == 0) {
            map(false, false);
            ship = spawn(UnitTypes.sei, -10);
            Events.run(EventType.Trigger.draw, () -> {
                if (!sampleWash) return;
                float z = Draw.z();
                Draw.draw(Layer.debris - 0.67f, () -> clearWater = sampleStern());
                Draw.draw(Layer.debris - 0.655f, () -> whiteWater = sampleStern());
                Draw.z(z);
            });
        }
        int t = tick - 96;
        ship.rotation = 0f;
        if (t < 44 || t >= 68) ship.vel.set(ship.speed(), 0f);
        else ship.vel.setZero();
        sampleWash = t == 67 || t == 68;
        if (t == 68) idleWash = wash();
        if (t == 69) {
            float resumed = wash();
            System.out.printf("[WASH] idle=%.2f restarted=%.2f%n", idleWash, resumed);
            check(idleWash > 1 && Math.abs(idleWash - resumed) < idleWash * 0.20f, "restart flashed or cleared old wash");
        }
        if (t < 0 || t > 68) return;
        cruisePressure(t);
        if (t == 0 || t == 16 || t == 32 || t >= 44 && (t - 44) % 8 == 0) cruiseSwell(t);
        if (t == 68) check(pressureDrift < 0.05f, "pulsing pressure on a constant-speed hull");
    }

    private static final int weatherFrames = 126;
    private int firstDrop = -1, rainyFrames;
    private boolean showWeather, drawWeather, splashSuppressed;
    private float weatherAlpha, initialRain, resumedRain;
    private boolean[] splash;

    // Stop after the first observed rain pulse and mark every cell it touched,
    // with room for the two solver steps in that frame. Waves outside this
    // mask must have travelled through the water after the rain was hidden.
    private void weather(int tick) {
        if (tick == 0) {
            map(false, true);
            Core.camera.position.set(cx, cy);
            showWeather = Core.settings.getBool("showweather");
            drawWeather = renderer.drawWeather;
            weatherAlpha = renderer.weatherAlpha;
            Core.settings.put("showweather", true);
            renderer.drawWeather = true;
            renderer.weatherAlpha = 1f;
            Weathers.rain.create(1f, 720f).opacity = 1f;
            var rain = (mindustry.type.weather.RainWeather)Weathers.rain;
            var frames = rain.splashes;
            Events.run(EventType.Trigger.drawOver, () -> {
                if (!rain.isActive() || !renderer.drawWeather || !Core.settings.getBool("showweather")) return;
                check(rain.splashes == frames, "rain atlas changed before weather pass");
                float z = Draw.z();
                Draw.draw(Layer.debris, () -> splashSuppressed = rain.splashes[0].width == 0);
                Draw.draw(Layer.debris + 0.01f, () -> check(rain.splashes == frames, "rain atlas not restored"));
                Draw.z(z);
            });
            return;
        }
        if (firstDrop < 0) {
            check(tick <= 28, "no rain on still water");
            if (Reflect.get(waves, "input") == null) return;
        }
        if (tick <= 118) {
            read("input");
            int peak = 0;
            for (int i = 0; i < pixels.limit(); i += 4) {
                int blue = pixels.get(i + 2) & 255;
                if (blue == 0) continue;
                check(pixels.get(i + 3) != 0, "rain source on land");
                peak = Math.max(peak, blue);
                if (firstDrop >= 0) continue;
                if (splash == null) splash = new boolean[pixels.limit() / 4];
                int x = i / 4 % (2 * half) - half, y = i / 4 / (2 * half) - half;
                for (int j = Math.max(-half, y - 4); j <= Math.min(half - 1, y + 4); j++) {
                    for (int k = Math.max(-half, x - 4); k <= Math.min(half - 1, x + 4); k++) {
                        splash[index(k, j) / 4] = true;
                    }
                }
            }
            if (firstDrop < 0) {
                if (peak == 0) return;
                firstDrop = tick;
                Core.settings.put("showweather", false);
            } else if (tick <= 64 || tick > 88) {
                check(peak == 0, "new drop after disabling or removing rain");
            } else if (peak > 0) rainyFrames++;

            int age = tick - firstDrop;
            if (age == 0 || age == 8 || age == 24 || tick == 88 || tick == 118) {
                read("current");
                float high = 0f, beyond = 0f;
                for (int y = -half; y < half; y++) for (int x = -half; x < half; x++) {
                    float h = Math.abs(height(x, y));
                    if (x >= 3.5f * density && x < 4.5f * density) check(h == 0f, "rain wave on sand");
                    high = Math.max(high, h);
                    if (!splash[index(x, y) / 4]) beyond = Math.max(beyond, h);
                }
                System.out.printf("[RAIN] tick=%d age=%d source=%d height=%.6f beyond=%.6f%n", tick, age, peak, high, beyond);
                if (age == 0) {
                    initialRain = high;
                    check(high > 0.001f && beyond == 0f, "missing or unlocalised first drop");
                }
                if (age == 8) check(beyond > 0.0001f, "rain did not propagate");
                if (age == 24) check(high < initialRain * 0.5f, "hidden rain did not fade");
                if (tick == 88) {
                    check(rainyFrames > 1 && high > 0f, "rain did not resume");
                    check(splashSuppressed, "stock splash circle still visible");
                    resumedRain = high;
                    shot("wave-rain");
                    Weathers.rain.remove();
                }
                if (tick == 118) check(high < resumedRain, "rain persisted after storm ended");
            }
            if (tick == 52) {
                Core.settings.put("showweather", true);
                renderer.drawWeather = false;
            }
            if (tick == 64) renderer.drawWeather = true;
            if (tick == 118) {
                var storm = Weathers.sandstorm.create(1f, 720f);
                storm.opacity = 1f;
                storm.windVector.set(1f, 0f);
            }
            return;
        }
        Object weather = Reflect.get(waves, "weather");
        Vec2 wind = Reflect.get(weather, "wind");
        if (tick == 120) {
            check(wind.x > 0f && wind.y == 0f, "missing storm wind");
            Weathers.sandstorm.instance().windVector.set(0f, -1f);
        }
        if (tick == 122) {
            check(wind.x == 0f && wind.y < 0f, "wind direction did not follow storm");
            Weathers.sandstorm.remove();
        }
        if (tick == weatherFrames - 1) {
            check(wind.isZero(), "lingering wind");
            Core.settings.put("showweather", showWeather);
            renderer.drawWeather = drawWeather;
            renderer.weatherAlpha = weatherAlpha;
            System.out.println("[PASS] Rain on still water, coast, propagation, weather switches and storm direction");
        }
    }

    private void shot(String name) {
        ScreenUtils.saveScreenshot(dir.child(name + ".png"));
    }

    private void impact(int tick, boolean bank, float viscosity, float[] near, float[] far) {
        if (tick == -15) {
            water.viscosity = viscosity;
            map(false, bank);
        }
        // Use a single impulse. A sinking hull continues pressing on the water.
        if (tick == -1) Damage.dynamicExplosion(cx, cy, 0f, 0f, 0f, 48f, false);
        if (tick < 0 || tick >= duration) return;
        if (tick == 0 || tick == 12) {
            read("input");
            check(((pixels.get(index(4 * density, 0) + 3) & 255) == 0) == bank, "coast mask");
            check(source(0, 1) == 0 && (source(0, 2) > 0) == (tick == 0), "isolated blast pulse");
        }
        if (tick == 32) shot(bank ? "wave-shore" : viscosity == 0.5f ? "wave-open" : "wave-viscous");
        if (bank && tick == duration - 1) shot("wave-tail");
        read("current");
        if (near != null) near[tick] = height(2 * density, 0);
        far[tick] = height(6 * density, 0);
    }

    private int source(int dx, int channel) {
        check((Math.abs(dx) + 2) * density <= half, "source outside readback window");
        int peak = 0;
        for (int y = -2 * density; y < 2 * density; y++) {
            for (int x = (dx - 2) * density; x < (dx + 2) * density; x++) {
                peak = Math.max(peak, pixels.get(index(x, y) + channel) & 255);
            }
        }
        return peak;
    }

    private Unit hover, walker, dry;
    private float minHeight = 1f, maxHeight = -1f;

    private void hovering(int t) {
        if (t == 0) {
            map(false, false, true);
            world.tile(55, 52).setFloor(Blocks.sand.asFloor());
            dry = spawn(UnitTypes.elude, -9);
            hover = spawn(UnitTypes.elude, -3);
            walker = spawn(UnitTypes.atrax, 9);
            check(walker instanceof Legsc && !(hover instanceof Legsc), "wrong hover controls");
        }
        if (t < 12) return;
        check(dry.isValid() && !dry.floorOn().isLiquid && walker.isValid() && walker.floorOn().isLiquid,
            "hover controls left the test surfaces");
        read("input");
        check(source(-9, 1) == 0 && source(9, 1) == 0, "pressure on land or under a legged unit");
        int total = 0;
        float weightedX = 0f;
        for (int y = -3 * density; y < 3 * density; y++) for (int x = -6 * density; x < 6 * density; x++) {
            int g = pixels.get(index(x, y) + 1) & 255;
            total += g;
            weightedX += (x + 0.5f) * spacing * g;
        }
        check(total > 0 && Math.abs(cx + weightedX / total - hover.x) < tilesize / 2f, "hover pressure lost the hull");
        check(source(Math.round((hover.x - cx) / tilesize), 2) == 0, "hovering injected an impact");
        if (t <= 100) {
            check(hover.within(cx - 3 * tilesize, cy, 0.1f), "stationary hover moved");
            if (t >= 45) {
                read("current");
                float h = height(-3 * density, 0);
                minHeight = Math.min(minHeight, h);
                maxHeight = Math.max(maxHeight, h);
                if (t == 72) {
                    check(maxHeight - minHeight > 0.0005f, "stationary hover produced a flat surface");
                    minHeight = maxHeight = h;
                }
            }
        }
        if (t >= 100) hover.vel.set(1.2f, 0f);
        if (t == 92) shot("wave-hover");
        if (t == 140) {
            System.out.printf("[GPU] hover height=%.6f..%.6f moving x=%.2f pressure x=%.2f%n",
                minHeight, maxHeight, hover.x - cx, weightedX / total);
            check(maxHeight - minHeight > 0.0005f && hover.x > cx + tilesize, "hover must oscillate and travel");
            shot("wave-hover-moving");
        }
    }

    // Finish the native fall on the next update so both aircraft touch
    // down on the same tick. A coincident explosion must retain its own ID.
    private void destroy(Unit u, boolean crash) {
        int original = -1;
        if (crash) {
            int count = Groups.effect.size();
            Fx.dynamicExplosion.at(u.x, u.y, (u.bounds() + u.type.legLength / 1.7f) / 16f);
            check(Groups.effect.size() == count + 1, "missing coincident explosion control");
            original = Groups.effect.index(Groups.effect.size() - 1).id;
        }
        u.kill();
        if (u.isAdded()) {
            u.elevation = 0f;
            u.update();
        }
        int flashes = 0;
        for (var e : Groups.effect) {
            if (e.effect == Fx.dynamicExplosion && e.x == u.x && e.y == u.y) {
                flashes++;
                check(!crash || e.id == original, "wrong explosion removed at sea");
            }
        }
        check(!u.isAdded() && flashes == 1, "death explosion filtering for " + u.type.name);
    }

    private arc.graphics.Texture testHull;

    // Use a magenta substitute for fullIcon. Neither native wreck should
    // draw it, while a hull with no stock art must show distinct pieces.
    private void breakProbe(UnitType type, int dx, boolean missing) {
        var icon = type.fullIcon;
        var parts = type.wreckRegions;
        boolean lights = type.drawCell;
        try {
            Unit u = spawn(type, dx);
            u.rotation = 90f;
            type.fullIcon = new arc.graphics.g2d.TextureRegion(testHull);
            if (missing) {
                type.wreckRegions = new arc.graphics.g2d.TextureRegion[0];
                type.drawCell = false;
            }
            u.kill();
            if (u.isAdded()) {
                u.elevation = 0f;
                u.update();
            }
            check(!u.isAdded(), "no impact from " + type);
        } finally {
            type.fullIcon = icon;
            type.wreckRegions = parts;
            type.drawCell = lights;
        }
    }

    private void firstFrame() {
        shot("break-probe");
        for (int dx : new int[]{-5, 0, 5}) {
            var p = Core.camera.project(cx + dx * tilesize, cy);
            byte[] rgba = ScreenUtils.getFrameBufferPixels((int)p.x - 120, (int)p.y - 120, 240, 240, false);
            int marked = 0, hull = 0, bands = 0;
            boolean inside = false;
            for (int k = 0; k < rgba.length; k += 4) {
                int r = rgba[k] & 255, g = rgba[k + 1] & 255, b = rgba[k + 2] & 255;
                boolean marker = r > 105 && g < 45 && b > 105;
                if (marker) marked++;
                if (r > 80 && r + 40 > b) hull++;
                if (k / 4 % 240 == 120) {
                    if (marker && !inside) bands++;
                    inside = marker;
                }
            }
            if (dx < 5) check(marked == 0 && hull > 250, "first frame needs stock fragments at " + dx);
            else check(marked > 1000 && bands >= 3, "uncut replacement hull, bands=" + bands);
        }
        System.out.println("[PASS] First rendered frame uses aircraft and ship fragments, three pieces without stock art");
    }

    // Run the same scene against either JAR with -Ddetuned.crashCells=true.
    private final Team[] crashTeams = {Team.crux, Team.green, Team.blue};
    private final Unit[] aircraft = new Unit[crashTeams.length];
    private byte[] beforeMirror, afterMirror;
    private boolean sampleFall, sampleWreck;
    private final byte[][] beforeWreck = new byte[3][], afterWreck = new byte[3][];

    private void readWreck(byte[][] lanes) {
        Draw.flush();
        for (int i = 0; i < lanes.length; i++) {
            var p = Core.camera.project(cx + (i - 1) * 40f, cy + 2.8f);
            lanes[i] = ScreenUtils.getFrameBufferPixels((int)p.x - 160, (int)p.y - 160, 320, 320, false);
        }
    }
    private float highDrop;

    // Read the centre lane on either side of the reflection pass in the same
    // frame. Native shadows, fire, falling sprites and debris cannot stand in
    // for the reflected aircraft.
    private byte[] mirrorLane() {
        Draw.flush();
        var p = Core.camera.project(cx, cy);
        return ScreenUtils.getFrameBufferPixels((int)p.x - 150, (int)p.y - 300, 300, 400, false);
    }

    private void fallingMirror(int t) {
        check(beforeMirror != null && afterMirror != null, "missing aircraft reflection sample");
        int changed = 0, total = 0;
        for (int k = 0; k < beforeMirror.length; k += 4) {
            if (beforeMirror[k] == afterMirror[k] && beforeMirror[k + 1] == afterMirror[k + 1]
                && beforeMirror[k + 2] == afterMirror[k + 2]) continue;
            changed++;
            total += 300 - k / 4 / 300;
        }
        beforeMirror = afterMirror = null;
        float drop = total / (float)Math.max(1, changed);
        System.out.printf("[FALL] t=%d reflected pixels=%d drop=%.1f%n", t, changed, drop);
        if (t == 11 || t == 13) {
            Unit u = aircraft[1];
            check(u.dead && u.isAdded() && changed > 1000 && drop > 0f, "missing falling hull reflection");
            if (t == 11) highDrop = drop;
            else check(!u.isFlying() && drop < highDrop - 25f, "reflection did not follow descent");
        } else {
            check(changed == 0, "whole hull reflected with water disabled or after impact");
            if (t == 14) check(!aircraft[1].isAdded(), "expected fragments on contact");
        }
    }

    private void crashCells(int t) {
        if (t < 0) return;
        if (t == 0) {
            for (UnitType type : new UnitType[]{UnitTypes.zenith, UnitTypes.risso}) {
                int n = 0;
                for (var r : type.wreckRegions) if (r != null && r.found()) n++;
                check(n == 3, "missing stock fragments for " + type);
            }
            Core.settings.put("detach-camera", true);
            Core.settings.put("backgroundpause", false);
            Core.settings.put("screenshake", 0);
            Core.settings.put("animatedwater", true);
            Core.settings.put("effects", true);
            Time.setDeltaProvider(() -> 1f);
            map(false, false);
            renderer.maxZoom = renderer.maxZoomInGame = 10f;
            renderer.setScale(10f);
            renderer.camerascale = renderer.getScale();
        }
        Core.camera.position.set(cx, cy);
        if (!player.dead()) player.unit().set(150, 650);
        if (t == 2) {
            renderer.enableEffects = false;
            var pixels = new arc.graphics.Pixmap(64, 72);
            pixels.fill(arc.graphics.Color.magenta);
            testHull = new arc.graphics.Texture(pixels);
            pixels.dispose();
            breakProbe(UnitTypes.zenith, -5, false);
            breakProbe(UnitTypes.risso, 0, false);
            breakProbe(UnitTypes.risso, 5, true);
        }
        if (t == 3) {
            firstFrame();
            renderer.enableEffects = true;
            map(false, false);
            testHull.dispose();
            renderer.setScale(10f);
            renderer.camerascale = renderer.getScale();
        }
        if (t == 10) {
            shot("engines");
            sampleFall = true;
            Core.settings.put("detuned-string-reflections", true);
            Events.run(EventType.Trigger.draw, () -> {
                if (sampleWreck) {
                    float z = Draw.z();
                    Draw.draw(Layer.debris - 0.41f, () -> readWreck(beforeWreck));
                    Draw.draw(Layer.debris - 0.39f, () -> readWreck(afterWreck));
                    Draw.z(z);
                }
                if (!sampleFall) return;
                float z = Draw.z();
                Draw.draw(Layer.debris - 0.71f, () -> beforeMirror = mirrorLane());
                Draw.draw(Layer.debris - 0.69f, () -> afterMirror = mirrorLane());
                Draw.z(z);
            });
        }
        if (t >= 11 && t <= 14) {
            fallingMirror(t);
            if (t == 11 || t == 13) shot("air-fall-" + t);
            if (t == 11 || t == 12) Core.settings.put("detuned-string-reflections", t == 12);
        }
        if (t == 14) {
            sampleFall = false;
            shot("air-contact");
        }
        if (t == 186) shot("naval-contact");
        if (t >= 185) {
            // The centre ship sinks. Both flanking units must keep their own flash.
            if (t == 185) {
                destroy(spawn(UnitTypes.risso, 0), false);
                overkill(spawn(UnitTypes.zenith, -5));
                overkill(spawn(UnitTypes.risso, 5));
            }
            if (t == 191 || t == 237 || t == 290) shot("crash-ships-" + t);
            if (t >= 290 && mods.locateMod("detuned-string") != null) {
                // Inspect the stock aircraft, stock ship and the mod's actual
                // uncut hull side by side. Suppress the flash for this shot.
                if (t == 290) {
                    map(false, false);
                    renderer.setScale(9f);
                    renderer.camerascale = renderer.getScale();
                }
                if (t == 310) {
                    renderer.enableEffects = false;
                    UnitType wake = content.unit("detuned-string-wake");
                    check(wake != null, "missing mod ship");
                    for (var r : wake.wreckRegions) check(!r.found(), "expected a ship without native wrecks");
                    int x = -5;
                    for (UnitType type : new UnitType[]{UnitTypes.zenith, UnitTypes.risso, wake}) {
                        Unit u = spawn(type, x);
                        u.rotation = 60f;
                        u.kill();
                        if (u.isAdded()) {
                            u.elevation = 0f;
                            u.update();
                        }
                        x += 5;
                    }
                }
                if (t == 311 || t == 332 || t == 404) shot("wreck-" + (t - 310));
                if (t == 311) renderer.enableEffects = true;
                if (t == 404) System.exit(0);
                return;
            }
            if (t == 290) install();
            if (t > 290) {
                sinking(t - 291);
                if (t == 515) System.exit(0);
            }
            return;
        }
        sampleWreck = t == 41 || t == 89 || t == 183;
        if (t != 4 && t != 10 && t != 12 && t != 42 && t != 90 && t != 184) return;
        if (t > 12) shot("crash-cells-" + t);
        for (int i = 0; i < crashTeams.length; i++) {
            float x = cx + (i - 1) * 40f;
            if (t == 4) {
                Unit u = aircraft[i] = UnitTypes.zenith.spawn(crashTeams[i], x, cy + 9f);
                u.rotation = 75f + i * 15f;
                if (u.isCommandable()) u.command().setStance(UnitStance.holdFire);
                continue;
            }
            if (t == 10) {
                Unit u = aircraft[i];
                u.set(x, cy);
                u.rotation = 30f + i * 60f;
                u.vel.setZero();
                u.kill();
                check(u.isAdded() && u.dead, "missing native fall");
                continue;
            }
            if (t == 12) {
                Unit u = aircraft[i];
                u.vel.set(0f, 0.2f);
                u.elevation = u.type.fallSpeed * 2f;
                continue;
            }
            check(!aircraft[i].isAdded(), "aircraft still active");
            // Compare just the wreck pass. A bright crest on deep water can
            // already be within the blue team's colour tolerance.
            byte[] base = beforeWreck[i], rgba = afterWreck[i];
            beforeWreck[i] = afterWreck[i] = null;
            var c = crashTeams[i].color;
            int count = 0;
            for (int j = 0; j < rgba.length; j += 4) {
                if (base[j] == rgba[j] && base[j+1] == rgba[j+1] && base[j+2] == rgba[j+2]) continue;
                if (Math.abs((rgba[j] & 255) - c.r * 255) < 45 &&
                    Math.abs((rgba[j+1] & 255) - c.g * 255) < 45 &&
                    Math.abs((rgba[j+2] & 255) - c.b * 255) < 45) count++;
            }
            System.out.printf("[CELL] t=%d team=%s color=%s pixels=%d%n", t, crashTeams[i], c, count);
            if (t == 42) check(count > 80, "missing crash lamp for " + crashTeams[i]);
            if (t == 184) check(count == 0, "lingering lamp for " + crashTeams[i]);
        }
        if (t == 184) {
            System.out.println("[PASS] Three teams retained their aircraft cell colours and sank without a residual lamp");
        }
    }

    private void overkill(Unit u) {
        u.rawDamage(u.health + u.maxHealth * u.type.wreckHealthMultiplier + 1f);
        if (u.isAdded()) u.update();
        check(!u.isAdded(), "overkill did not destroy " + u.type);
        int flashes = 0;
        for (var e : Groups.effect) {
            if (e.effect == u.type.deathExplosionEffect && e.x == u.x && e.y == u.y) flashes++;
        }
        check(flashes == 1, "lost or duplicated overkill explosion " + u.type);
        System.out.println("[PASS] Native overkill flash for " + u.type);
    }

    private void sinking(int t) {
        if (t == 0) {
            map(false, false, true);
            world.tile(71, 52).setFloor(Blocks.sand.asFloor());
        }
        if (t == 8) {
            destroy(spawn(UnitTypes.risso, -7), false);
            destroy(spawn(UnitTypes.zenith, 0), true);
            destroy(spawn(UnitTypes.zenith, 7), false);
        }
        if (t < 9) return;
        read("input");
        check(source(7, 1) == 0 && source(7, 2) == 0, "land crash reached the water");
        if (t <= 100) {
            check(source(-7, 1) > 0 && source(0, 1) > 0, "missing continuous ship or aircraft pressure");
        }
        if (t == 64) shot("wave-wrecks");
        if (t == 224) {
            check(source(-7, 1) == 0 && source(0, 1) == 0, "pressure outlived the wrecks");
            System.out.println("[PASS] Continuous sinking, sea crash, land and coincident explosion controls");
        }
    }

    private boolean[] raised;
    private int wetSteps, drySteps, independentId = -1;
    private EffectState ring, dust;

    // Observe the engine's own effects before the renderer replaces the ripple.
    private void captureFootEffects() {
        if (raised == null) return;
        ring = Groups.effect.find(e -> e.effect == Fx.ripple && e.time == 0f && e.within(walker, 24f));
        dust = Groups.effect.find(e -> e.effect == Fx.unitLandSmall && e.time == 0f && e.within(walker, 24f));
    }

    private void independentRipple() {
        if (raised == null || wetSteps != 0 || ring == null || dust == null) return;
        // Same frame, position, scale and colour, but created after game update.
        int count = Groups.effect.size();
        Fx.ripple.at(ring.x, ring.y, ring.rotation, ring.color);
        check(Groups.effect.size() == count + 1, "missing independent ripple control");
        independentId = Groups.effect.index(count).id;
    }

    // Atrax walks parallel to the shore. Each diagonal pair lands one foot
    // on sand and one in water. Observe the real gait without setting leg state.
    private void footsteps(int t) {
        if (t == 0) {
            map(false, false);
            for (int x = 44; x <= 84; x++) for (int y = 53; y <= 65; y++) {
                world.tile(x, y).setFloor(Blocks.sand.asFloor());
            }
            walker = spawn(UnitTypes.atrax, -3);
            raised = new boolean[((Legsc)walker).legs().length];
        }
        // Start off camera. A distant pulse keeps the input buffer fresh even
        // before the first footfall, outside the rectangle sampled by read().
        if (t < 6) {
            Core.camera.position.set(cx, cy - 36 * tilesize);
            if (t == 4) Damage.dynamicExplosion(cx, cy - 36 * tilesize, 0f, 0f, 0f, 8f, false);
            return;
        }
        if (t == 6) {
            Events.run(EventType.Trigger.afterGameUpdate, this::captureFootEffects);
            Events.run(EventType.Trigger.preDraw, this::independentRipple);
            return;
        }
        read("input");
        check((pixels.get(index(0, -density) + 3) & 255) > 0 && pixels.get(index(0, density) + 3) == 0,
            "missing shoreline in footfall probe");
        Vec2 splash = null;
        var legs = ((Legsc)walker).legs();
        for (int i = 0; i < legs.length; i++) {
            var foot = legs[i].base;
            if (raised[i] && !legs[i].moving) {
                if (world.tileWorld(foot.x, foot.y).floor().isLiquid) {
                    check(splash == null, "expected one water foot per stride");
                    check(ring != null && ring.within(foot, 0.5f) && !ring.isAdded(), "native water foot ring");
                    if (wetSteps == 0) check(independentId >= 0 && !Groups.effect.contains(e -> e.id == independentId),
                        "coincident water ring survived");
                    splash = foot;
                    wetSteps++;
                } else {
                    check(dust != null && dust.within(foot, 0.5f) && dust.isAdded(), "missing dry foot dust");
                    drySteps++;
                }
            }
            raised[i] = legs[i].moving;
        }
        int sum = 0, peak = 0;
        float mx = 0f, my = 0f;
        for (int y = -3 * density; y < 3 * density; y++) for (int x = -half; x < half; x++) {
            int blue = pixels.get(index(x, y) + 2) & 255;
            if (blue == 0) continue;
            float wx = (x + 0.5f) * spacing, wy = (y + 0.5f) * spacing;
            check(splash != null && splash.within(cx + wx, cy + wy, 10f), "unexpected or repeated footfall");
            sum += blue;
            peak = Math.max(peak, blue);
            mx += wx * blue;
            my += wy * blue;
        }
        if (t <= 18 || t >= 100) check(sum == 0, "footfall on first sight or at rest");
        if (splash != null) {
            check(sum > 0 && splash.within(cx + mx / sum, cy + my / sum, spacing), "missing or misplaced footfall");
            var foot = walker.type.footRegion;
            float size = foot != null && foot.found() ? foot.width * foot.scl() : walker.hitSize * 0.35f;
            float previous = (0.12f + size * 0.018f) * walker.type.rippleScale;
            System.out.printf("[GPU] Atrax foot=(%.3f,%.3f) blue peak=%d sum=%d previous=%.1f%n",
                splash.x, splash.y, peak, sum, previous * 255f);
            check(peak >= previous * 255f * 1.2f, "weak footfall impulse");
            float single = Math.min(0.80f, (0.29f + size * 0.033f) * walker.type.rippleScale);
            check(peak <= single * 255f + 1f, "duplicate footfall impulse");
            if (wetSteps == 4) shot("wave-footsteps");
        }
        walker.vel.set(t >= 18 && t < 96 ? walker.type.speed : 0f, 0f);
        if (t == 120) {
            Core.settings.put("animatedwater", false);
            check(wetSteps >= 4 && wetSteps == drySteps && !walker.moving(), "incomplete Atrax walk and stop");
            System.out.printf("[GPU] Atrax water=%d sand=%d, one pulse per wet foot only%n", wetSteps, drySteps);
        }
    }

    // Continue walking with native animated water disabled. The local solver
    // must take over without reviving the circle or using the shell queue.
    private void fallbackSteps(int t) {
        arc.struct.Seq<?> pulses = Reflect.get(effects, "footfalls");
        check(!renderer.animateWater, "water animation still active");
        if (ring != null) {
            check(!ring.isAdded() && !pulses.isEmpty(), "missing fallback or duplicate circle");
            Object pulse = pulses.peek();
            check(ring.within(Reflect.<Float>get(pulse, "x"), Reflect.<Float>get(pulse, "y"), 0.01f)
                && Reflect.get(pulse, "ripple") != null, "local wave not at foot");
        }
        walker.vel.set(t < 40 ? walker.type.speed : 0f, 0f);
        if (t == 40) {
            check(pulses.size >= 2 && Reflect.<arc.struct.Seq<?>>get(effects, "pulses").isEmpty(),
                "footsteps must have a separate queue");
            shot("wave-footsteps-local");
        }
        if (t == 106) {
            check(pulses.isEmpty(), "lingering local foot waves");
            raised = null;
            ring = dust = null;
            Core.settings.put("animatedwater", true);
            System.out.println("[PASS] Local foot waves without native rings or lingering pulses");
        }
    }

    private boolean ringAt(int dx, Effect effect) {
        return Groups.effect.contains(e -> e.effect == effect && e.within(cx + dx * tilesize, cy, 2f));
    }

    private void wade(int dx) {
        Unit wader = spawn(UnitTypes.dagger, dx);
        wader.splashTimer = 7f + wader.hitSize / 8f;
        wader.update();
        wader.remove();
    }

    private static final int presetFrames = 88;
    private static final String waterKey = "detuned-string-water-";
    private Table options;
    private float nativeTrail, drawnTrail;
    private int lightRain;
    private FrameBuffer pausedHeight;
    private Texture pausedSwell, exposureTexture;

    private Texture exposure() {
        Object exposure = Reflect.get(waves, "exposure");
        return Reflect.get(exposure, "texture");
    }

    // Change the actual preset controls with both a moving ship and active
    // rain. A postDraw check alone would always see the restored trail width.
    private void presets(int tick) {
        if (tick == 0) {
            map(false, false);
            Core.camera.position.set(cx, cy);
            world.tile(70, 52).setFloor(Blocks.water.asFloor());
            options = ui.settings.getCategories().find(c -> c.table.find(waterKey + "off") != null).table;
            ship = spawn(UnitTypes.risso, -8);
            nativeTrail = ship.type.trailScl;
            int slot = ship.abilities.length;
            ship.abilities = Arrays.copyOf(ship.abilities, slot + 1);
            ship.abilities[slot] = new Ability() {
                @Override public void draw(Unit u) {
                    drawnTrail = u.type.trailScl;
                }
            };
            Core.settings.put("showweather", true);
            renderer.drawWeather = true;
            renderer.weatherAlpha = 1f;
            Weathers.rain.create(1f, 720f).opacity = 1f;
        }
        ship.rotation = 0f;
        ship.vel.set(ship.speed(), 0f);
        if (tick == 12 || tick == 75 || tick == presetFrames - 1) {
            check(nativeTrail > 0f && drawnTrail == 0f && ship.type.trailScl == nativeTrail, "balanced trail suppression");
            FrameBuffer swell = Reflect.get(waves, "swell");
            check(splashSuppressed && swell != null && (boolean)Reflect.get(waves, "swellReady"),
                "missing balanced weather or swell");
            exposureTexture = exposure();
            check(exposureTexture != null && exposureTexture.getTextureObjectHandle() != 0, "missing sea exposure");
            if (tick == 12) {
                options.find(waterKey + "off").fireClick();
                wade(6);
            } else if (tick == 75) {
                pausedHeight = Reflect.get(waves, "current");
                pausedSwell = swell.getTexture();
                state.set(State.paused);
            } else {
                check(swell.getTexture() != pausedSwell && swell.getTexture().getTextureObjectHandle() != 0,
                    "balanced did not recreate the slope texture");
                Weathers.rain.remove();
                Core.settings.put("showweather", showWeather);
                renderer.drawWeather = drawWeather;
                renderer.weatherAlpha = weatherAlpha;
                System.out.printf("[PASS] Vanilla step, trail and rain restored. Light rain peak=%d, zero slider silent. " +
                    "Paused light switch freed slope texture and balanced recreated it%n", lightRain);
            }
        }
        if (tick == 16) {
            check(drawnTrail == nativeTrail && !splashSuppressed && ringAt(6, Fx.ripple), "missing stock water visuals");
            check(Reflect.get(waves, "input") == null && Reflect.get(waves, "swell") == null, "vanilla retained wave fields");
            check(exposure() == null && exposureTexture.getTextureObjectHandle() == 0, "vanilla retained sea exposure");
            options.find(waterKey + "light").fireClick();
        }
        if (tick >= 20 && tick <= 66) {
            check(drawnTrail == 0f && splashSuppressed && !ringAt(6, Fx.ripple), "light mode left stock water visuals");
            check(Reflect.get(waves, "swell") == null, "light mode allocated extra slope field");
            check(exposure() == null, "light mode allocated sea exposure");
            read("input");
            int hull = 0, rain = 0;
            for (int i = 0; i < pixels.limit(); i += 4) {
                hull += pixels.get(i) & 255;
                rain = Math.max(rain, pixels.get(i + 2) & 255);
            }
            check(hull > 0 && Weathers.rain.isActive(), "light mode lost hull pressure or weather");
            if (tick <= 42) lightRain = Math.max(lightRain, rain);
            else check(rain == 0, "zero rain slider still generated impulses");
            if (tick == 42) {
                check(lightRain > 0, "no light rain control");
                Slider slider = options.find(waterKey + "rain");
                slider.setValue(0f);
            }
            if (tick == 66) options.find(waterKey + "balanced").fireClick();
        }
        // Direct switch without the vanilla preset's full reset. The paused
        // wave height must survive even though the slope texture is released.
        if (tick == 76) {
            check(state.isPaused() && pausedHeight != null && pausedSwell.getTextureObjectHandle() != 0,
                "missing paused balanced field");
            options.find(waterKey + "light").fireClick();
        }
        if (tick == 77) {
            check(state.isPaused() && Reflect.get(waves, "current") == pausedHeight, "light reset paused height field");
            check(Reflect.get(waves, "swell") == null && !(boolean)Reflect.get(waves, "swellReady")
                && pausedSwell.getTextureObjectHandle() == 0, "paused light mode retained the slope texture");
            check(exposure() == null && exposureTexture.getTextureObjectHandle() == 0, "paused light retained sea exposure");
            options.find(waterKey + "balanced").fireClick();
        }
        if (tick == 78) state.set(State.playing);
        drawnTrail = -1f;
    }

    private static final int surfFrames = 90, distantFrames = 28;
    private float originalZoom, departure;
    private int distantPasses;
    private boolean checkDistant;

    // At 0.5x a 1280px window exceeds the local solver's size limit.
    // Check the installed floor shader, not just the setting or texture.
    private void distantSwell(int t) {
        if (t == 0) {
            originalZoom = Core.settings.getFloat("minzoomingamemultiplier", 1f);
            Core.settings.put("minzoomingamemultiplier", 3f);
            options.find(waterKey + "fine").fireClick();
            Events.run(EventType.Trigger.draw, () -> {
                if (!checkDistant) return;
                float z = Draw.z();
                Draw.draw(Layer.floor - 0.02f, () -> {
                    check(Core.camera.width > 1856f && Reflect.get(waves, "current") == null, "expected distant fallback");
                    check(((CacheLayer.ShaderLayer)CacheLayer.water).shader != original && exposure() != null,
                        "distant swell disappeared");
                    distantPasses++;
                });
                Draw.z(z);
            });
        }
        if (t == 2) {
            renderer.setScale(0.5f);
            renderer.camerascale = renderer.getScale();
            checkDistant = true;
        }
        if (t == 6) departure = ship.x;
        if (t >= 6 && t < 18) ship.vel.set(ship.speed(), 0f);
        else ship.vel.setZero();
        if (t == 18) check(ship.x - departure > 5f, "ship never moved in distant view");
        if (t == 20) state.set(State.paused);
        if (t == 22) state.set(State.playing);
        if (t == distantFrames - 1) {
            checkDistant = false;
            check(distantPasses == t - 2, "distant floor frames");
            Core.settings.put("minzoomingamemultiplier", originalZoom);
            options.find(waterKey + "balanced").fireClick();
            renderer.setScale(5f);
            renderer.camerascale = renderer.getScale();
            System.out.printf("[SURF] Distant swell stayed active for %d frames across sailing, stop and pause%n", distantPasses);
        }
    }

    private byte[] sea, sand, seaOff, sandOff, seaOn;
    private boolean sampleSurf, withShip;
    private float frozenTime;

    // Read the rendered surface before units and the pause overlay. The thin
    // sand stripe at x=68 is the same control used in the shore reflection test.
    private byte[] surfacePatch(float x, int width) {
        Draw.flush();
        Vec2 p = Core.camera.project(x, cy);
        return ScreenUtils.getFrameBufferPixels((int)p.x - width / 2, (int)p.y - 120, width, 240, false);
    }

    private void surf(int tick) {
        if (tick == 0) {
            map(false, true);
            Core.camera.position.set(cx, cy);
            options.<Slider>find(waterKey + "ocean").setValue(0f);
            options.<Slider>find(waterKey + "breakers").setValue(0f);
            Events.run(EventType.Trigger.draw, () -> {
                if (!sampleSurf) return;
                float z = Draw.z();
                Draw.draw(Layer.debris - 0.6f, () -> {
                    sea = withShip ? surfacePatch(ship.x, 360) : surfacePatch(cx - 11 * tilesize, 160);
                    sand = surfacePatch(cx + 4 * tilesize, 12);
                });
                Draw.z(z);
            });
        }
        if (tick == 18) {
            withShip = true;
            ship = spawn(UnitTypes.sei, -11);
        }
        if (withShip) {
            ship.rotation = 0f;
            ship.vel.set(ship.speed(), 0f);
        }
        boolean spray = tick >= 82;
        int t = tick - (spray ? 82 : withShip ? 74 : 10);
        if (t < 0) return;
        String key = spray ? "spray" : withShip ? "breakers" : "ocean";
        Slider control = options.find(waterKey + key);
        if (t == 0) {
            if (spray) control.setValue(0f);
            sampleSurf = true;
            frozenTime = Time.time;
            state.set(State.paused);
            return;
        }
        check(state.isPaused() && Time.time == frozenTime, key + " advanced during comparison");
        if (t == 1) {
            seaOff = sea;
            sandOff = sand;
            control.setValue(100f);
        } else if (t == 3) {
            seaOn = sea;
            int changed = 0;
            for (int i = 0; i < sea.length; i += 4) {
                for (int c = i; c < i + 3; c++) {
                    if (Math.abs((sea[c] & 255) - (seaOff[c] & 255)) < 2) continue;
                    changed++;
                    break;
                }
            }
            System.out.printf("[SURF] %s 0/100: %d of %d pixels changed, sand unchanged=%s%n",
                key, changed, sea.length / 4, Arrays.equals(sandOff, sand));
            check(changed >= (withShip ? 32 : 384), key + " did not visibly change water");
            check(Arrays.equals(sandOff, sand), key + " affected dry sand");
            if (!withShip) check(Reflect.get(waves, "current") == null, "open sea allocated a wave solver");
        } else if (t == 6) {
            check(Arrays.equals(seaOn, sea), key + " drifted while paused");
            control.setValue(0f);
        } else if (t == 7) {
            check(Arrays.equals(seaOff, sea), key + " did not return to baseline");
            sampleSurf = false;
            if (spray) options.find(waterKey + "balanced").fireClick();
            state.set(State.playing);
        }
    }

    // Real floor effects, a puddle on sand and matching controls on dry sand.
    // Retire the units immediately so the next frame cannot add another step.
    private void surfaceRings(int tick) {
        if (tick == 0) {
            map(false, false);
            Core.camera.position.set(cx, cy);
            world.tile(58, 52).setFloor(Blocks.water.asFloor());
            world.tile(54, 52).setFloor(Blocks.tar.asFloor());
            for (int x = 65; x <= 75; x++) for (int y = 49; y <= 55; y++) {
                world.tile(x, y).setFloor(Blocks.sand.asFloor());
            }
        }
        if (tick == 2) {
            wade(-6);

            Unit drowning = spawn(UnitTypes.dagger, -2);
            float delta = Time.delta;
            try {
                // Make the native 5% per-tick bubble certain for this update alone.
                Time.delta = 20f;
                drowning.updateDrowning();
            } finally {
                Time.delta = delta;
            }
            check(drowning.drownTime > 0f, "expected a drowning Dagger");
            drowning.remove();

            Tile tile = world.tile(67, 52);
            Puddles.deposit(tile, water, 40f);
            Puddles.get(tile).lastRipple = Time.time - 41f;
            Puddles.deposit(tile, water, 1f);
            Puddles.get(tile).lastRipple = Time.time - 41f;
            Puddles.deposit(tile, world.tile(68, 52), water, 1f);
            var tar = world.tile(54, 52);
            tar.floor().walkEffect.at(tar.worldx(), tar.worldy(), 1f, tar.getFloorColor());
            check(ringAt(-10, Fx.ripple) && ringAt(-6, Fx.ripple) && ringAt(-2, Fx.bubble) && ringAt(3, Fx.ripple),
                "missing native wading, drowning or puddle effect");
            check(Groups.effect.contains(e -> e.effect == Fx.ripple && e.within(tile.worldx() + 4f, cy, 1f)),
                "missing puddle edge ripple");
            Fx.ripple.at(cx + 8 * tilesize, cy, 1f, water.color);
            Fx.bubble.at(cx + 8 * tilesize, cy, 8f, water.color);
        }
        if (tick < 3) return;
        read("input");
        int step = source(-6, 2), bubble = source(-2, 2);
        System.out.printf("[RINGS] tick=%d wade=%d drown=%d puddle=%d dry=%d tar=%d%n",
            tick, step, bubble, source(3, 2), source(8, 2), source(-10, 2));
        check(!ringAt(-6, Fx.ripple) && !ringAt(-2, Fx.bubble) && !ringAt(3, Fx.ripple), "native wet rings survived");
        check(!ringAt(-10, Fx.ripple) && (tick == 3 ? source(-10, 2) > 0 : source(-10, 2) == 0),
            "tar floor ripple not replaced exactly once");
        check(!Groups.effect.contains(e -> e.effect == Fx.ripple && e.within(cx + 3.5f * tilesize, cy, 1f)),
            "puddle edge ripple survived");
        check(ringAt(8, Fx.ripple) && ringAt(8, Fx.bubble), "removed independent dry effects");
        check(Puddles.get(world.tile(67, 52)) != null && source(3, 2) == 0 && source(8, 2) == 0,
            "puddle lost or waves generated on sand");
        check(tick == 3 ? step > 0 && bubble > 0 : step == 0 && bubble == 0, "missing or repeated water impulses");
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
            if (!record) {
                map(false, false);
                ship = UnitTypes.omura.spawn(Team.sharded, cx, cy - 3 * tilesize);
                ship.rotation = 0f;
                if (ship.isCommandable()) ship.command().setStance(UnitStance.holdFire);
            }
        }
        if (!record && t > 18 && t <= 42) {
            // Shove Omura straight north while its bow stays pointed east.
            ship.rotation = 0f;
            ship.vel.set(0f, 1.0f);
            if (t == 42) {
                shot("wave-sideways-push");
                read("input");
                int bow = 0, stern = 0;
                float frontY = 0f, rearY = 0f, frontX = 0f;
                for (int y = -half; y < half; y++) for (int x = -half; x < half; x++) {
                    int i = index(x, y);
                    int r = pixels.get(i) & 255, g = pixels.get(i + 1) & 255;
                    float dx = cx + (x + 0.5f) * spacing - ship.x;
                    float dy = cy + (y + 0.5f) * spacing - ship.y;
                    bow += r;
                    stern += g;
                    frontY += dy * r;
                    rearY += dy * g;
                    frontX += dx * r;
                }
                System.out.printf("[SIDEWAYS] bow=%d stern=%d frontY=%.2f rearY=%.2f frontX=%.2f%n",
                    bow, stern, bow > 0 ? frontY / bow : 0f, stern > 0 ? rearY / stern : 0f, bow > 0 ? frontX / bow : 0f);
                check(bow > 0 && stern > 0 && frontY / bow > rearY / stern + 4f && Math.abs(frontX / bow) < 4f,
                    "sideways push wake aligned with bow instead of travel direction");
                System.out.println("[PASS] Sideways-pushed ship wake follows travel vector rather than bow rotation");
                System.exit(0);
            }
            return;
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
            if (Boolean.getBoolean("detuned.crashCells")) {
                crashCells(frame - 24);
                return;
            }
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
            if (frame == 64 || frame == 68 || frame == 72) returnFlow(frame - 64);
            if (frame < 72) {
                ship.rotation = 0f;
                ship.vel.set(1.05f, 0f);
                if (frame >= 32 && Boolean.getBoolean("detuned.recordWater")) shot("stop-%03d".formatted(frame - 32));
            } else if (frame == 72) {
                wake();
            }
            if (frame >= 72 && frame < 72 + duration) stopping(frame - 72);
            int brake = frame - 72 - duration;
            if (brake >= 0 && brake < 67) braking(brake);
            int cruise = brake - 67;
            if (cruise >= 0 && cruise < 166) cruising(cruise);
            int rain = cruise - 166;
            if (rain >= 0 && rain < weatherFrames) weather(rain);
            // The first and third blast maps differ only in the viscosity of the same liquid.
            int tick = rain - weatherFrames - 18, interval = duration + 20;
            impact(tick, false, 0.5f, open, through);
            impact(tick - interval, true, 0.5f, coast, blocked);
            impact(tick - 2 * interval, false, 0.9f, null, thick);
            int extra = tick - 2 * interval - duration;
            if (extra == 0) {
                restore();
                verify();
            }
            int pressure = extra - scenes.length * 40;
            int surface = pressure - 599 - presetFrames;
            if (surface >= surfFrames + distantFrames) salvo(surface - surfFrames - distantFrames);
            else if (surface >= surfFrames) distantSwell(surface - surfFrames);
            else if (surface >= 0) surf(surface);
            else if (pressure >= 599) presets(pressure - 599);
            else if (pressure >= 594) surfaceRings(pressure - 594);
            else if (pressure >= 487) fallbackSteps(pressure - 487);
            else if (pressure >= 366) footsteps(pressure - 366);
            else if (pressure >= 141) sinking(pressure - 141);
            else if (pressure >= 0) hovering(pressure);
            else if (extra >= 0) ordnance(extra);
        } catch (Throwable t) {
            restore();
            t.printStackTrace();
            System.exit(1);
        }
    }
}
