package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.g2d.Draw;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import arc.util.ScreenUtils;
import mindustry.ClientLauncher;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.game.EventType.Trigger;
import mindustry.game.Team;
import mindustry.graphics.Layer;
import mindustry.type.Sector;

import static mindustry.Vars.*;

/** Read the actual terrain pass before and after directional shadows, with a paused campaign. */
public class IslandShadowsTest extends ClientLauncher {
    private static Fi dir;
    private int frame;
    private byte[] before, after;
    private Sector home;
    private Class<?> clock, sky;
    private double dawn;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        var cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 800;
        new SdlApplication(new IslandShadowsTest(), cfg);
    }

    private byte[] pixels() {
        return ScreenUtils.getFrameBufferPixels(0, 0, Core.graphics.getWidth(), Core.graphics.getHeight(), false);
    }

    private void land() throws Exception {
        logic.reset();
        var loader = mods.locateMod("detuned-string").loader;
        clock = loader.loadClass("detunedstring.world.planet.TidalEphemeris");
        sky = loader.loadClass("detunedstring.world.planet.SkyRingLayout");
        home = content.sector("detuned-string-broken-moon-islands").sector;
        home.clearInfo();
        home.info.attempts = 1;
        Core.settings.remove("detuned-string-chorda-epoch");
        Core.settings.put("detuned-string-astronomical-clock", false);
        Core.settings.put("detuned-string-side-shadows", true);
        world.loadSector(home);
        logic.play();
        player.team(Team.sharded);
        var core = player.team().core();
        player.unit(UnitTypes.alpha.spawn(player.team(), core.x + 32, core.y - 20));
        ui.hudfrag.shown = false;
        renderer.setScale(7f);
        renderer.camerascale = renderer.getScale();
        state.set(GameState.State.paused);
        dawn = (double)clock.getMethod("currentEpochDays").invoke(null);
        Events.run(Trigger.draw, () -> {
            if (frame < 44 || frame % 10 != 4) return;
            Draw.draw(Layer.block - .98f, () -> before = pixels());
            Draw.draw(Layer.block - .92f, () -> after = pixels());
        });
    }

    private final Vec2 light = new Vec2(), elevation = new Vec2();
    private final Vec3 tide = new Vec3(), frost = new Vec3();

    private void position(double days) throws Exception {
        clock.getMethod("setEpochDays", double.class).invoke(null, days);
        sky.getMethod("lighting", Sector.class, Vec2.class, Vec2.class, Vec3.class, Vec3.class)
            .invoke(null, home, light, elevation, tide, frost);
    }

    private void night(boolean tideUp, boolean frostUp) throws Exception {
        for (int i = 0; i < 90; i++) {
            position(dawn + .8325 + i * 1.11);
            if (Math.max(elevation.x, elevation.y) > -.5f) continue;
            if (tideUp ? tide.z < .65f : tide.y >= 0f) continue;
            if (frostUp ? frost.z < .65f : frost.y >= 0f) continue;
            if (!tideUp || !frostUp || Math.abs(tide.x - frost.x) > .7f) return;
        }
        throw new AssertionError("Missing lunar alignment");
    }

    private record Sample(int dark, int peak, float reach) {}

    private Sample sample(String name) throws Exception {
        ScreenUtils.saveScreenshot(dir.child(name + ".png"));
        position((double)clock.getMethod("currentEpochDays").invoke(null));
        int dark = 0, peak = 0;
        for (int i = 1; i < before.length; i += 4) {
            int diff = (before[i] & 255) - (after[i] & 255);
            if (diff > 12) dark++;
            peak = Math.max(peak, diff);
        }
        // Probe the grass south of the core before cables and the night overlay.
        // Normalize against the frame's peak to separate reach from contrast.
        var core = player.team().core();
        var p = new Vec2();
        float reach = 0f;
        for (int j = 1; j <= 100; j++) {
            Core.camera.project(p.set(core.x - .5f * tilesize, core.y - (1.5f + j * .02f) * tilesize));
            int i = ((int)p.y * Core.graphics.getWidth() + (int)p.x) * 4 + 1;
            if ((before[i] & 255) - (after[i] & 255) > peak * .1f) reach = j * .02f;
        }
        System.out.printf("[ISLAND] %s elevation=%s transmission=%s tide=%s frost=%s pixels=%d peak=%d reach=%.2f%n",
            name, elevation, light, tide, frost, dark, peak, reach);
        before = after = null;
        return new Sample(dark, peak, reach);
    }

    private Sample morning, noon, dusk, moon;
    @Override public void update() {
        try {
            if (home != null) Core.camera.position.set(player.team().core());
            super.update();
            if (!clientLoaded) return;
            switch (++frame) {
                case 35 -> land();
                case 45 -> {
                    morning = sample("dawn");
                    position(dawn + .2775);
                }
                case 55 -> {
                    noon = sample("noon");
                    position(dawn + .555);
                }
                case 65 -> {
                    dusk = sample("dusk");
                    night(true, true);
                }
                case 75 -> {
                    moon = sample("moon");
                    night(false, false);
                }
                case 85 -> {
                    Sample dark = sample("night");
                    if (morning.dark < 500 || noon.dark < 500 || dusk.dark < 500 || dark.peak > 1)
                        throw new AssertionError("Island shadow contrast");
                    if (noon.reach < .2f || Math.min(morning.reach, dusk.reach) < noon.reach + .15f)
                        throw new AssertionError("Low suns did not lengthen the core shadow");
                    if (moon.peak <= 2 || moon.peak > noon.peak * .32f || moon.reach >= noon.reach)
                        throw new AssertionError("Lunar shadow strength or length");
                    night(true, false);
                }
                case 95 -> {
                    Sample single = sample("tide");
                    if (single.peak <= 2 || single.peak >= moon.peak) throw new AssertionError("Tide Moon alone");
                    night(false, true);
                }
                case 105 -> {
                    Sample single = sample("frost");
                    if (single.peak <= 2 || single.peak >= moon.peak) throw new AssertionError("Frost Moon alone");
                    position(dawn);
                    state.rules.solarMultiplier = 0f;
                }
                case 115 -> {
                    Sample dim = sample("zero-solar");
                    if (Math.abs(dim.reach - morning.reach) > .04f) throw new AssertionError("Solar output changed reach");
                    position(dawn + .13875);
                }
                case 125 -> {
                    float middle = sample("morning").reach;
                    if (middle <= noon.reach || middle >= morning.reach) throw new AssertionError("Solar height curve");
                    System.out.println("[PASS] Broken Moon altitude curve, zero solar output, each moon, both and neither");
                    position(dawn + .2775);
                    renderer.setScale(4f);
                    renderer.camerascale = renderer.getScale();
                }
                case 135 -> {
                    ScreenUtils.saveScreenshot(dir.child("sea.png"));
                    System.exit(0);
                }
            }
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
