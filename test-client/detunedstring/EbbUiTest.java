package detunedstring;

import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.math.geom.Vec2;
import arc.scene.ui.Button;
import arc.util.ScreenUtils;
import mindustry.ClientLauncher;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.game.Team;
import mindustry.gen.Call;
import mindustry.type.Sector;

import static mindustry.Vars.*;

/** Drive the shipped desktop mod in a disposable campaign. */
public final class EbbUiTest extends ClientLauncher {
    private static Fi dir;
    private int step, frame;
    private Sector sector;
    private double start;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        var cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 800;
        new SdlApplication(new EbbUiTest(), cfg);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private void press(String id) {
        var el = Core.scene.find(id);
        check(el instanceof Button && el.visible, "Missing button " + id);
        var pos = el.localToStageCoordinates(new Vec2(el.getWidth()/2, el.getHeight()/2));
        var hit = Core.scene.hit(pos.x, pos.y, true);
        check(hit != null && hit.isDescendantOf(el), "Obscured " + id + " by " + hit);
        ((Button)el).fireClick();
    }

    private void land() throws Exception {
        check(dataDirectory.file().getCanonicalFile().equals(dir.child("game").file().getCanonicalFile()), "UI profile");
        logic.reset();
        sector = content.sector("detuned-string-after-the-ebb").sector;
        if (sector.save != null) sector.save.delete();
        sector.save = null;
        sector.clearInfo();
        content.sector("detuned-string-eclipse-shoal").clearUnlock();
        Core.settings.remove("detuned-string.ebb.follow");
        world.loadSector(sector);
        logic.play();
        player.team(Team.sharded);
        player.unit(UnitTypes.alpha.spawn(Team.sharded, 240 * tilesize, 94 * tilesize));
        ui.hudfrag.shown = true;
        state.set(GameState.State.playing);
        Core.camera.position.set(player.unit());
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded || ++frame < 35) return;
            switch (step) {
                case 0 -> land();
                case 1 -> {
                    check(!sector.isCaptured() && state.rules.limitMapArea, "premature capture");
                    ScreenUtils.saveScreenshot(dir.child("coast.png"));
                    press("ebb-targets");
                }
                case 2 -> {
                    ScreenUtils.saveScreenshot(dir.child("brief.png"));
                    check(Core.scene.find("ebb-course") == null, "electives exposed early");
                    press("ebb-F1");
                }
                case 3 -> {
                    check(Math.abs(Core.camera.position.x - 378 * tilesize) < tilesize, "location " + Core.camera.position);
                    player.unit().set(378 * tilesize, 112 * tilesize);
                    player.set(player.unit());
                    Core.camera.position.set(378 * tilesize, 109 * tilesize);
                    renderer.setScale(5f);
                }
                case 4 -> {
                    ScreenUtils.saveScreenshot(dir.child("before.png"));
                    Call.tileConfig(player, world.build(378,115), true);
                    start = state.tick;
                }
                case 5 -> {
                    if (state.tick - start < 275 && frame < 3000) return;
                    check(!sector.isCaptured(), "early unlock");
                    ScreenUtils.saveScreenshot(dir.child("mineral.png"));
                }
                case 6 -> {
                    if (state.tick - start < 680 && frame < 3000) return;
                    check(sector.isCaptured() && !state.rules.limitMapArea && !state.rules.disableWorldProcessors
                        && content.sector("detuned-string-eclipse-shoal").unlocked(), "missing route");
                    check(!Core.settings.getBool("detuned-string-heat-exchanger-unlocked")
                        && !Core.settings.getBool("detuned-string-glint-unlocked"), "practice saved research");
                    ScreenUtils.saveScreenshot(dir.child("result.png"));
                    press("ebb-targets");
                }
                case 7 -> {
                    for (String id : new String[]{"course","A","B","C","D","E","F1","F2"})
                        check(Core.scene.find("ebb-" + id) != null, "missing " + id);
                    ScreenUtils.saveScreenshot(dir.child("routes.png"));
                    press("ebb-course");
                }
                case 8 -> {
                    check(Math.abs(Core.camera.position.x - 248 * tilesize) <= tilesize, "bridge " + Core.camera.position);
                    ScreenUtils.saveScreenshot(dir.child("bridge.png"));
                    System.out.println("[PASS] Coastal guide, F1, capture, post-capture lessons and camera navigation");
                    System.exit(0);
                }
            }
            step++;
            frame = 0;
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
