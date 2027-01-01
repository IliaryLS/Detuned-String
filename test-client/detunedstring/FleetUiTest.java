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
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.graphics.g3d.PlanetRenderer;
import mindustry.type.Sector;
import mindustry.ui.dialogs.PlanetDialog;
import mindustry.world.Tile;

import java.util.HashSet;
import java.util.Set;

import static mindustry.Vars.*;

/** A private desktop campaign profile, real command selection, planet projections and Scene input. */
public final class FleetUiTest extends ClientLauncher {
    private static Fi dir;
    private int frame;
    private Sector origin, target;
    private Unit wake, flux, shortRange;
    private float hp;
    private final Unit[] sailing = new Unit[5];
    private Sector sea;
    private boolean firstWave, fighting, closeShot;
    private int elapsed, firstEnemy, survivors, securedFrames;
    private final Set<Integer> enemies = new HashSet<>();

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
        saveDirectory = dir.child("test-saves").child(java.util.UUID.randomUUID().toString());
        saveDirectory.mkdirs();
        for (Sector sector : origin.planet.sectors) sector.save = null;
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

    private int stationed() {
        return Groups.unit.count(u -> u.type == content.unit("detuned-string-wake") && u.team == Team.sharded);
    }

    /** Run native movement, targeting, damage and deaths. No scripted kills or spawn commands. */
    private void battle() {
        String phase = state.rules.tags.get("detuned-string-sea-encounter");
        check(!state.gameOver && !sea.hasBase() && !sea.isCaptured() && !"lost".equals(phase),
            "unexpected result " + phase + " ships " + stationed() + " enemies " + enemies.size());
        check(++elapsed < 4000, "combat stalled " + state.rules.mission + " ships " + stationed());
        Groups.unit.each(u -> u.team == Team.crux, u -> enemies.add(u.id));
        Unit foe = Groups.unit.find(u -> u.team == Team.crux);
        if (firstWave) {
            if (foe == null) return;
            check(enemies.size() == 1 && stationed() == 5, "bad initial wave");
            firstEnemy = foe.id;
            firstWave = false;
            Time.setDeltaProvider(() -> 1f);
            ui.planet.show();
            return;
        }
        Unit hull = Groups.unit.find(u -> u.type == content.unit("detuned-string-wake"));
        if (hull != null && foe != null && hull.within(foe, 320f)) {
            Core.camera.position.set((hull.x + foe.x) / 2f, (hull.y + foe.y) / 2f);
            if (!closeShot && hull.within(foe, 158f) && !Groups.bullet.isEmpty()) {
                closeShot = true;
                shot("ambush");
            }
        }
        if (!"passage".equals(phase) || ++securedFrames < 15) return;
        survivors = stationed();
        check(survivors > 0 && foe == null && enemies.size() == 5 && closeShot, "bad victory " + enemies + " shot " + closeShot);
        check(sea.save.meta.rules.tags.get("detuned-string-sea-encounter", "").equals("passage"), "victory not saved");
        shot("secured");
        System.out.println("[PASS] Actual naval battle and mid-wave return, five unique enemies, surviving ships " + survivors);
        Time.setDeltaProvider(() -> 1f);
        fighting = false;
        ui.planet.show();
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded) return;
            if (firstWave || fighting) {
                battle();
                return;
            }
            if (frame > 12 && frame < 369) Core.camera.position.set(576f, 455f);
            if (frame >= 369 && frame <= 610) Core.camera.position.set(984f, 448f);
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
                    ui.planet.show();
                }
                case 329 -> click("detuned-string-fleets");
                case 337 -> click("fleet-disband");
                case 339 -> click("fleet-close");
                case 345 -> ui.planet.hide();
                case 365 -> {
                    var input = control.input;
                    input.commandMode = true;
                    input.selectedUnits.clear().add(wake);
                    for (int i = 0; i < sailing.length; i++) {
                        sailing[i] = ship("wake", 1050 - i * 14, 382 + i * 29);
                        input.selectedUnits.add(sailing[i]);
                    }
                    sailing[0].health = 131.5f;
                    Events.fire(EventType.Trigger.unitCommandChange);
                }
                case 377 -> control.input.commandMode = true;
                case 383 -> click("detuned-string-dispatch");
                case 398 -> {
                    sea = origin.planet.sectors.get(40);
                    pick(target);
                }
                case 402 -> click("fleet-save");
                case 408 -> click("fleet-save");
                case 450 -> {
                    check(state.isPlaying() && wake.command().targetPos != null && sailing[0].x > 1054f,
                        "did not sail " + wake.command().targetPos + " " + sailing[0].x);
                    shot("rally");
                }
                case 660 -> {
                    for (var u : sailing) check(!u.isAdded(), "blocked at " + u.x + "," + u.y + " " + u.command().targetPos);
                    check(wake.isValid(), "straggler vanished");
                    ui.planet.show();
                }
                case 686 -> click("detuned-string-fleets");
                case 705 -> {
                    check(label("fleet-status").contains("5/6"), "wrong crossing count " + label("fleet-status"));
                    shot("progress");
                    click("fleet-early");
                }
                case 713 -> {
                    check(label("fleet-status").contains("30") && wake.isValid() && wake.command().targetPos == null,
                        "early departure " + label("fleet-status"));
                    shot("underway");
                    click("fleet-close");
                }
                case 722 -> ui.planet.hide();
                case 740 -> {
                    universe.setSeconds(universe.secondsf() + 31);
                    ui.planet.show();
                }
                case 765 -> click("detuned-string-fleets");
                case 779 -> {
                    shot("arrived");
                    click("fleet-enter");
                }
                case 838 -> {
                    check(state.isPlaying() && state.getSector() == sea && !state.gameOver && !sea.hasBase()
                        && !sea.isCaptured() && Groups.unit.count(u -> u.type == content.unit("detuned-string-wake")) == 5,
                        "bad sea landing " + state.getSector() + " units " + Groups.unit.size() + " gameOver " + state.gameOver);
                    check(Groups.unit.contains(u -> u.health == 131.5f), "damaged hull lost");
                    shot("sea");
                    ui.minimapfrag.toggle();
                    Reflect.set(ui.minimapfrag, "zoom", Core.graphics.getHeight() / (world.height() * 6.5f));
                    Reflect.set(ui.minimapfrag, "panx", 0f);
                    Reflect.set(ui.minimapfrag, "pany", 0f);
                }
                case 843 -> {
                    shot("hex");
                    ui.minimapfrag.hide();
                    firstWave = true;
                    Time.setDeltaProvider(() -> 3f);
                }
                case 864 -> click("detuned-string-fleets");
                case 880 -> {
                    check(label("fleet-count").contains("5/5"), "fleet no longer grouped");
                    check(label("fleet-encounter").contains("1/3"), "missing wave progress");
                    shot("landed");
                    click("fleet-close");
                }
                case 894 -> {
                    ui.planet.hide();
                    control.playSector(origin);
                }
                case 950 -> {
                    check(state.getSector() == origin && Groups.unit.count(u -> u.type == content.unit("detuned-string-wake")) == 1,
                        "departure map duplicated units");
                    ui.planet.show();
                }
                case 975 -> click("detuned-string-fleets");
                case 988 -> click("fleet-seas");
                case 1000 -> click("fleet-sea-40");
                case 1060 -> {
                    check(state.getSector() == sea && !state.gameOver && !sea.isCaptured() && !sea.hasBase()
                        && Groups.unit.count(u -> u.type == content.unit("detuned-string-wake")) == 5,
                        "coreless sector overwritten or duplicated");
                    System.out.println("[PASS] Native movement, 5/6 early departure, sea entry and round trip without duplication");
                    check(Groups.unit.count(u -> u.team == Team.crux) == 1 && Groups.unit.getByID(firstEnemy) != null,
                        "first wave missing or duplicated after real sector switch");
                    fighting = true;
                    Time.setDeltaProvider(() -> 3f);
                }
                case 1086 -> click("detuned-string-fleets");
                case 1102 -> {
                    check(label("fleet-count").contains(survivors + "/" + survivors), "lost surviving members");
                    shot("passage");
                    pick(target);
                }
                case 1105 -> {
                    check(label("fleet-route").contains("86"), "onward route still locked");
                    pick(origin);
                }
                case 1108 -> click("fleet-save");
                case 1115 -> click("fleet-save");
                case 1300 -> {
                    check(Groups.unit.count(u -> u.type == content.unit("detuned-string-wake")) == 0,
                        "ships failed to cross the hex boundary");
                    universe.setSeconds(universe.secondsf() + 31);
                    ui.planet.show();
                }
                case 1326 -> click("detuned-string-fleets");
                case 1342 -> click("fleet-enter");
                case 1415 -> {
                    check(state.getSector() == origin && stationed() == survivors + 1,
                        "physical return failed");
                    System.out.println("[PASS] Every survivor sailed home across the hex edge with the straggler still present");
                    System.exit(0);
                }
            }
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }
}
