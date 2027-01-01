package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.g2d.Draw;
import arc.math.geom.Vec2;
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
        state.set(GameState.State.paused);
        dawn = (double)clock.getMethod("currentEpochDays").invoke(null);
        Events.run(Trigger.draw, () -> {
            if (frame != 44 && frame != 54 && frame != 64) return;
            Draw.draw(Layer.block - .98f, () -> before = pixels());
            Draw.draw(Layer.block - .92f, () -> after = pixels());
        });
    }

    private int sample(String name) throws Exception {
        ScreenUtils.saveScreenshot(dir.child(name + ".png"));
        Vec2 light = new Vec2(), elevation = new Vec2();
        sky.getMethod("daylight", Sector.class, Vec2.class, Vec2.class).invoke(null, home, light, elevation);
        int dark = 0, peak = 0;
        for (int i = 1; i < before.length; i += 4) {
            int diff = (before[i] & 255) - (after[i] & 255);
            if (diff > 12) dark++;
            peak = Math.max(peak, diff);
        }
        System.out.printf("[ISLAND] %s elevation=%s transmission=%s lighting=%s ambient=%s pixels=%d peak=%d%n",
            name, elevation, light, state.rules.lighting, state.rules.ambientLight, dark, peak);
        before = after = null;
        return dark;
    }

    private int morning, noon;
    @Override public void update() {
        try {
            if (home != null) Core.camera.position.set(player.team().core());
            super.update();
            if (!clientLoaded) return;
            switch (++frame) {
                case 35 -> land();
                case 45 -> {
                    morning = sample("dawn");
                    clock.getMethod("setEpochDays", double.class).invoke(null, dawn + .2775);
                }
                case 55 -> {
                    noon = sample("noon");
                    clock.getMethod("setEpochDays", double.class).invoke(null, dawn + .8325);
                }
                case 65 -> {
                    int night = sample("night");
                    if (morning < 500 || noon < 500 || night > 50) throw new AssertionError("Island shadow contrast");
                    System.out.println("[PASS] Broken Moon dawn and noon shadows, no direct sunlight at midnight");
                    System.exit(0);
                }
            }
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
