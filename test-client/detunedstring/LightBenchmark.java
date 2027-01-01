package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Gl;
import arc.graphics.gl.FrameBuffer;
import arc.math.Mathf;
import arc.struct.FloatSeq;
import arc.struct.Seq;
import arc.struct.StringMap;
import arc.util.Reflect;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.entities.units.AIController;
import mindustry.game.EventType.Trigger;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.world.Tile;
import mindustry.world.blocks.power.LightBlock.LightBuild;

import java.util.Arrays;
import java.util.Locale;

import static mindustry.Vars.*;

/** Opt-in desktop benchmark. Measure complete SDL frames, not just the CPU submission time. */
public class LightBenchmark extends ClientLauncher {
    private record Scene(int air, int lamps, boolean fog) {}
    private static final Scene[] loads = {
        new Scene(64, 8, false), new Scene(256, 32, false), new Scene(512, 64, false),
        new Scene(512, 8, false), new Scene(64, 64, false), new Scene(512, 64, true)
    };
    // Each mode appears once in every position and follows every other mode once.
    private static final int[][] order = {{0, 1, 3, 2}, {1, 2, 0, 3}, {2, 3, 1, 0}, {3, 0, 2, 1}};
    private static final String[] modes = {"base", "rays", "bounce", "both"};
    private static final boolean quick = Boolean.getBoolean("detuned.quickBench");
    private static final int samples = quick ? 60 : 240, warm = quick ? 40 : 72;
    private static final int startupWarmup = quick ? 240 : 1920;
    private static Fi dir;
    private final Seq<Unit> planes = new Seq<>();
    private final Seq<LightBuild> lamps = new Seq<>();
    private final long[] nanos = new long[samples];
    private int startup, pass, group, slot, mode, tick, counted;
    private long start, previous;
    private boolean running;
    private Object water;

    public static void main(String[] args) {
        Fi profile = new Fi(args[0]);
        dir = quick ? profile.child("quick") : profile;
        dir.mkdirs();
        System.setProperty("mindustry.data.dir", profile.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.width = 1920;
        cfg.height = 1080;
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        new SdlApplication(new LightBenchmark(), cfg);
    }

    private void check(boolean value, String why) {
        if (!value) throw new AssertionError(why);
    }

    private void harbour() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Harbour lights"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.lighting = state.rules.unitLight = true;
        state.rules.ambientLight.set(.055f, .08f, .17f, .82f);
        state.rules.unitCap = 1500;
        state.rules.fog = false;
        world.loadGenerator(256, 192, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                int u = (x + 5) % 14, v = y % 8;
                boolean sea = v < 3 || u < 2;
                tiles.set(x, y, new Tile(x, y, sea ? (v == 1 ? Blocks.deepwater : Blocks.water) :
                    (v == 3 ? Blocks.darksand : Blocks.metalFloor), Blocks.air, Blocks.air));
            }
            tiles.getn(12, 16).setBlock(Blocks.coreShard, Team.sharded);
            for (int x = 72; x < 184; x++) for (int y = 64; y < 128; y++) {
                int u = (x + 5) % 14, v = y % 8;
                if ((v == 3 && u >= 3 && u <= 10 && u != 7) || (u == 10 && v >= 4 && v <= 6)) {
                    tiles.getn(x, y).setBlock(Blocks.titaniumWall, Team.sharded);
                }
            }
        });
        player.team(Team.sharded);
        logic.play();
        Time.setDeltaProvider(() -> 1f);
        Core.graphics.setVSync(false);
        Core.settings.put("vsync", false);
        Core.settings.put("fpscap", 0);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("detach-camera", true);
        Core.settings.put("screenshake", 0);
        Core.settings.put("animatedwater", true);
        Core.settings.put("pixelate", false);
        Core.settings.put("drawlight", true);
        Core.settings.put("detuned-string-water-enabled", true);
        Core.settings.put("detuned-string-reflections", true);
        Core.settings.put("detuned-string-reflection-light", true);
        Core.settings.put("detuned-string-side-shadows", true);
        ui.hudfrag.shown = false;
        renderer.setScale(2f);
        renderer.camerascale = renderer.getScale();
        water = Reflect.get(mods.locateMod("detuned-string-lighting").main, "renderer");
        Events.run(Trigger.preDraw, this::replay);
        dir.child("frames.csv").writeString("pass,air,lamps,fog,mode,frame,ns\n", false);
        dir.child("runs.csv").writeString("pass,air,lamps,fog,mode,timestamp_ms,frames,total_ns,p50_ns,p95_ns,p99_ns,max_ns\n", false);
        System.out.printf("[BENCH] %s %dx%d%n", Gl.getString(Gl.renderer), Core.graphics.getWidth(), Core.graphics.getHeight());
    }

    private void load(int air, int ground) {
        while (planes.size > air) planes.pop().remove();
        while (planes.size < air) {
            var type = switch (planes.size % 8) {
                case 0 -> UnitTypes.antumbra;
                case 1, 2, 3 -> UnitTypes.zenith;
                default -> UnitTypes.flare;
            };
            Unit unit = type.spawn(Team.sharded, 128 * tilesize, 96 * tilesize);
            unit.controller(new AIController() {
                @Override public void updateUnit() {}
            });
            planes.add(unit);
        }
        while (lamps.size > ground) lamps.pop().tile.setAir();
        while (lamps.size < ground) {
            int i = (lamps.size * 19) % 64;
            var tile = world.tile(72 + 14 * (i % 8) + 5, 64 + 8 * (i / 8) + 5);
            tile.setBlock(Blocks.illuminator, Team.sharded);
            lamps.add((LightBuild)tile.build);
        }
    }

    private void replay() {
        Core.camera.position.set(128 * tilesize, 96 * tilesize);
        if (!running) return;
        if (!player.dead()) player.unit().set(12 * tilesize, 16 * tilesize);
        // Fixed tracks and full power, with stock light radii and opacity.
        // Keep the normal game update and water simulation running.
        for (int i = 0; i < planes.size; i++) {
            Unit plane = planes.get(i);
            int n = (i * 173) % 512;
            float a = (tick + 13 * n) * (2f * Mathf.PI / 240f);
            plane.set((73.75f + 3.5f * (n % 32) + 2f * Mathf.cos(a)) * tilesize,
                (66f + 4f * (n / 32) + 2f * Mathf.sin(a)) * tilesize);
            plane.rotation = 90f + a * Mathf.radDeg;
            plane.vel.setZero();
        }
        for (LightBuild lamp : lamps) lamp.smoothTime = lamp.efficiency = lamp.power.status = 1f;
        if (tick == -8) renderer.lights.add(this::countLights);
    }

    // Check the active prefix of the native pool while its FBO is bound.
    private void countLights() {
        Seq<?> circles = Reflect.get(renderer.lights, "circles");
        int count = Reflect.get(renderer.lights, "circleIndex");
        int ground = 0, air = 0;
        for (int i = 0; i < count; i++) {
            Object lamp = circles.get(i);
            float r = Reflect.get(lamp, "radius"), c = Reflect.get(lamp, "color");
            if ((Float.floatToRawIntBits(c) >>> 24) == 0) continue;
            if (Mathf.equal(r, Blocks.illuminator.lightRadius)) ground++;
            else if (Mathf.equal(r, UnitTypes.flare.lightRadius) || Mathf.equal(r, UnitTypes.antumbra.lightRadius)) air++;
        }
        check(air == planes.size && ground == lamps.size, "active lamps " + air + "/" + ground + " total " + count);
        counted = count;
    }

    private void validate() {
        check(counted > 0 && !state.isPaused() && renderer.lights.enabled() && renderer.animateWater, "inactive scene");
        check(Mathf.equal(Core.camera.width, 960f) && Mathf.equal(Core.camera.height, 540f), "unexpected viewport");
        Object rays = Reflect.get(water, "rays"), bounce = Reflect.get(water, "bounce");
        if ((mode & 1) != 0) {
            Object flights = Reflect.get(rays, "flights");
            FloatSeq tags = Reflect.get(flights, "lamps");
            int matched = 0;
            for (int i = 4; i < tags.size; i += 5) if (tags.get(i) == 0f) matched++;
            check(matched == planes.size, "aircraft light tags " + matched + "/" + planes.size);
            // Run the same harness against a pre-cache JAR for paired timing.
            if (!Boolean.getBoolean("detuned.baseline")) {
                Object cache = Reflect.get(rays, "lamps");
                int hits = Reflect.get(cache, "hits"), builds = Reflect.get(cache, "builds");
                int full = Reflect.get(rays, "fullMaskUpdates"), partial = Reflect.get(rays, "partialMaskUpdates");
                System.out.printf("[CACHE] %d/%d fog=%s hits=%d builds=%d full=%d partial=%d fast=%d%n",
                    planes.size, lamps.size, state.rules.fog, hits, builds, full, partial, Reflect.<Integer>get(cache, "fast"));
                check(hits > 0, "no cached building light");
            }
            check(Reflect.<Boolean>get(rays, "occupied") && Reflect.<Boolean>get(flights, "sampled")
                && Reflect.get(rays, "trace") != null, "ray tracing bypassed");
        } else {
            check(Reflect.get(rays, "trace") == null, "stale ray shader");
        }
        if ((mode & 2) != 0) {
            check(Reflect.get(bounce, "shader") != null && Reflect.<Boolean>get(Reflect.<Object>get(water, "light"), "sample"),
                "bounce or native light map unavailable");
        }
        if (state.rules.fog) check(fogControl.isVisibleTile(player.team(), 128, 96), "fog hid the harbour");
        if (pass == 0 && slot == 0) {
            FrameBuffer map = Reflect.get(renderer.lights, "buffer");
            System.out.printf("[BENCH] lightmap=%dx%d circles=%d radii=%.1f/%.1f/%.1f%n",
                map.getWidth(), map.getHeight(), counted, UnitTypes.flare.lightRadius,
                UnitTypes.antumbra.lightRadius, Blocks.illuminator.lightRadius);
        }
    }

    private void next() {
        if (slot == 4) {
            slot = 0;
            if (++group == loads.length || quick) {
                group = 0;
                if (++pass == order.length || quick) {
                    System.out.println("[PASS] Mixed airborne lights and illuminators benchmark");
                    System.exit(0);
                }
            }
        }
        int index = quick ? loads.length - 1 : pass % 2 == 0 ? group : loads.length - 1 - group;
        Scene scene = loads[index];
        load(scene.air(), scene.lamps());
        state.rules.fog = scene.fog();
        mode = order[pass][slot];
        Core.settings.put("detuned-string-light-rays", (mode & 1) != 0);
        Core.settings.put("detuned-string-light-bounce", (mode & 2) != 0);
        tick = -(pass == 0 && slot == 0 && group == 0 ? startupWarmup : warm);
        counted = 0;
        running = true;
    }

    private void report(long total) {
        String prefix = (pass + 1) + "," + planes.size + "," + lamps.size + "," + state.rules.fog + "," + modes[mode] + ",";
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < samples; i++) rows.append(prefix).append(i).append(',').append(nanos[i]).append('\n');
        dir.child("frames.csv").writeString(rows.toString(), true);
        Arrays.sort(nanos);
        String line = prefix + System.currentTimeMillis() + "," + samples + "," + total;
        for (int pc : new int[]{50, 95, 99, 100}) line += "," + nanos[(samples * pc + 99) / 100 - 1];
        dir.child("runs.csv").writeString(line + "\n", true);
        System.out.printf(Locale.ROOT, "[BENCH] %s %.2f fps %.3f ms%n", prefix, samples * 1e9 / total, total * 1e-6 / samples);
    }

    @Override public void update() {
        try {
            long now = System.nanoTime();
            if (running) {
                if (tick > 0) nanos[tick - 1] = now - previous;
                if (tick == samples) {
                    Gl.finish();
                    report(System.nanoTime() - start);
                    slot++;
                    next();
                }
                // Drain only at the two boundaries. Per-frame times include the SDL swap.
                if (tick == 0) {
                    Gl.finish();
                    start = now = System.nanoTime();
                }
                previous = now;
                tick++;
            }
            super.update();
            if (running && tick == -7) {
                validate();
                if (pass == 0 && planes.size == 512 && lamps.size == 64) {
                    ScreenUtils.saveScreenshot(dir.child((state.rules.fog ? "fog-" : "") + modes[mode] + ".png"));
                }
            }
            if (!clientLoaded || running) return;
            if (++startup < 22 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (startup == 8) harbour();
            if (startup == 32) next();
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
