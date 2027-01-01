package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.input.KeyCode;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import arc.scene.Element;
import arc.scene.ui.Button;
import arc.scene.ui.Label;
import arc.scene.ui.layout.Table;
import arc.struct.StringMap;
import arc.util.Reflect;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.game.EventType;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.graphics.g3d.PlanetRenderer;
import mindustry.type.Sector;
import mindustry.ui.dialogs.PlanetDialog;
import mindustry.world.Tile;

import static mindustry.Vars.*;

/** A private desktop campaign profile, real command selection, planet projections and Scene input. */
public final class FleetUiTest extends ClientLauncher {
    private static Fi dir;
    private int frame;
    private Sector origin, target;
    private Unit wake, flux, shortRange;
    private float hp;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        var cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        boolean compact = "en".equals(System.getProperty("user.language"));
        cfg.width = compact ? 1088 : 1440;
        cfg.height = compact ? 680 : 900;
        new SdlApplication(new FleetUiTest(), cfg);
    }

    private void check(boolean ok, String cause) {
        if (!ok) throw new AssertionError("Frame " + frame + " " + cause);
    }

    private void start() throws Exception {
        check(dataDirectory.file().getCanonicalFile().equals(dir.child("game").file().getCanonicalFile()), "profile");
        Core.settings.put("detach-camera", true);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("commandmodehold", false);
        Core.settings.put("campaignselect", true);
        Core.settings.put("fpscap", 0);
        Time.setDeltaProvider(() -> 1f);
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Chorda"));
        state.rules = new Rules();
        state.rules.canGameOver = false;
        state.rules.unitCap = 100;
        world.loadGenerator(144, 112, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                float coast = y + 4 * arc.math.Mathf.sin(x * .2f);
                var floor = coast < 69 ? Blocks.deepwater : coast < 73 ? Blocks.water :
                    coast < 75 ? Blocks.sandWater : coast < 78 ? Blocks.sand : Blocks.basalt;
                tiles.set(x, y, new Tile(x, y, floor, Blocks.air, Blocks.air));
            }
            tiles.getn(72, 81).setBlock(Blocks.coreShard, Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        origin = content.sector("detuned-string-broken-moon-islands").sector;
        origin.preset.unlock();
        content.sector("detuned-string-after-the-ebb").clearUnlock();
        origin.save = control.saves.new SaveSlot(control.saves.getSectorFile(origin));
        origin.info.hasCore = origin.info.shown = true;
        origin.planet.setLastSector(origin);
        state.rules.planet = origin.planet;
        state.rules.sector = origin;
        ui.hudfrag.shown = true;
        renderer.setScale(3f);
        Core.camera.position.set(576f, 455f);
        wake = ship("wake", 480, 478);
        flux = ship("flux", 530, 442);
        ship("momentum", 580, 410);
        ship("apex", 455, 373);
        ship("frontier", 620, 486);
        ship("cyanonorm", 602, 350);
        shortRange = UnitTypes.risso.spawn(player.team(), 440f, 441f);
    }

    private Unit ship(String type, int x, int y) {
        Unit unit = content.unit("detuned-string-" + type).spawn(player.team(), x, y);
        unit.rotation = 32f;
        return unit;
    }

    private Table commands() {
        return Reflect.get(ui.hudfrag.blockfrag, "commandTable");
    }

    private void select(boolean mixed) {
        var input = control.input;
        input.commandMode = true;
        input.selectedUnits.clear();
        if (mixed) {
            input.selectedUnits.addAll(input.selectedCommandUnits(380f, 290f, 300f, 250f));
            check(input.selectedUnits.size == 7, "mixed selection " + input.selectedUnits);
        } else {
            input.selectedUnits.add(shortRange);
        }
        Events.fire(EventType.Trigger.unitCommandChange);
    }

    private void tap(float x, float y) {
        Core.scene.touchDown(Math.round(x), Math.round(y), 0, KeyCode.mouseLeft);
        Core.scene.touchUp(Math.round(x), Math.round(y), 0, KeyCode.mouseLeft);
    }

    private void click(String name) {
        Element el = Core.scene.find(name);
        check(el instanceof Button b && !b.isDisabled(), "missing/disabled " + name);
        Vec2 p = el.localToStageCoordinates(new Vec2(el.getWidth() / 2f, el.getHeight() / 2f));
        Element hit = Core.scene.hit(p.x, p.y, true);
        check(hit != null && hit.isDescendantOf(el), name + " obscured at " + p);
        Core.scene.getViewport().project(p);
        tap(p.x, p.y);
    }

    private String label(String id) {
        Element item = Core.scene.find(id);
        check(item instanceof Label, "missing label " + id);
        return ((Label)item).getText().toString();
    }

    private void pick(Sector s) {
        var cam = renderer.planets.cam;
        Vec3 p = origin.planet.project(s, cam, new Vec3());
        check(origin.planet.getSector(cam.getPickRay(p.x, p.y), PlanetRenderer.outlineRad * origin.planet.radius) == s,
            "bad projection " + s + " at " + p);
        tap(p.x, p.y);
    }

    private void shot(String id) {
        ScreenUtils.saveScreenshot(dir.child(id + ".png"));
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded) return;
            if (frame > 12) Core.camera.position.set(576f, 455f);
            switch (++frame) {
                case 12 -> start();
                case 32 -> select(false);
                case 41 -> {
                    check(commands().find("detuned-string-dispatch") == null, "short range dispatch offered");
                    select(true);
                }
                case 53 -> {
                    wake.health = hp = wake.maxHealth * .57f;
                    shot("dispatch");
                    click("detuned-string-dispatch");
                }
                case 80 -> {
                    shot("draft");
                    check(state.isPaused() && label("fleet-count").contains("5/5") && label("fleet-excluded").contains("2"),
                        "incorrect selection");
                    pick(origin);
                }
                case 84 -> {
                    check(((Button)Core.scene.find("fleet-save")).isDisabled(), "same sector order");
                    pick(content.sector("detuned-string-after-the-ebb").sector);
                }
                case 88 -> {
                    check(((Button)Core.scene.find("fleet-save")).isDisabled() && label("fleet-target")
                        .contains(Core.bundle.get("detuned-string.fleet.locked")), "locked landing accepted");
                    target = origin.planet.sectors.get(86);
                    pick(target);
                    pick(target);
                }
                case 96 -> {
                    shot("route");
                    check(label("fleet-target").contains("86") && label("fleet-route").contains("40"), "wrong destination");
                    check(!ui.planet.loadouts.isShown() && target.save == null, "double tap launched a core");
                    click("fleet-save");
                }
                case 100 -> click("fleet-all");
                case 103 -> {
                    check(((Button)Core.scene.find("fleet-save")).isDisabled(), "empty split");
                    click("fleet-all");
                }
                case 107 -> click("fleet-ship-" + wake.id);
                case 112 -> {
                    check(label("fleet-count").contains("4/5"), "deselection");
                    shot("split");
                    click("fleet-save");
                }
                case 120 -> {
                    check(label("fleet-count").contains("4/4"), "new fleet");
                    pick(origin.planet.sectors.get(40));
                }
                case 124 -> click("fleet-save");
                case 129 -> {
                    check(label("fleet-target").contains("40"), "new destination not accepted");
                    pick(origin);
                }
                case 133 -> click("fleet-close");
                case 154 -> {
                    check(state.isPlaying() && state.getSector() == origin && wake.isValid() && shortRange.isValid(),
                        "preview changed world");
                    control.input.commandMode = true;
                    control.input.selectedUnits.clear().add(flux);
                    Events.fire(EventType.Trigger.unitCommandChange);
                }
                case 159 -> click("detuned-string-dispatch");
                case 180 -> {
                    check(label("fleet-count").contains("1/4") && label("fleet-target").contains("40"), "expanded RTS subset");
                    click("fleet-close");
                }
                case 202 -> {
                    wake.health = hp = wake.maxHealth * .4f;
                    ui.planet.show();
                }
                case 230 -> {
                    shot("management");
                    check(ui.planet.mode == PlanetDialog.Mode.look && ui.planet.selected == null, "native map changed");
                    click("detuned-string-fleets");
                }
                case 250 -> {
                    shot("roster");
                    check(label("fleet-count").contains("1/1") && label("fleet-target").contains("86")
                        && Core.scene.find("fleet-ship-" + wake.id) != null,
                        "missing remaining fleet");
                    click("fleet-next");
                }
                case 258 -> {
                    check(label("fleet-count").contains("4/4") && label("fleet-target").contains("40"),
                        "missing second fleet or uncommitted change applied");
                    click("fleet-disband");
                }
                case 263 -> {
                    check(label("fleet-count").contains("1/1") && Core.scene.find("fleet-next") == null, "disband");
                    click("fleet-close");
                }
                case 283 -> {
                    check(Core.scene.getDialog() == ui.planet && ui.planet.selected == null && ui.planet.state.renderer == ui.planet,
                        "native map not restored");
                    ui.planet.hide();
                }
                case 308 -> {
                    check(state.isPlaying() && wake.health == hp && wake.isValid() && !target.hasBase(), "ship or base changed");
                    System.out.println("[PASS] Fleet dispatch, map tap, split, live roster, disband and return to native campaign");
                    System.exit(0);
                }
            }
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }
}
