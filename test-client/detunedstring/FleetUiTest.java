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
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Table;
import arc.struct.StringMap;
import arc.util.Reflect;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Planets;
import mindustry.content.UnitTypes;
import mindustry.game.EventType;
import mindustry.game.Difficulty;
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
    private int rulesFrame;
    private float raidDistance;
    private Unit raider;
    private Sector origin, target;
    private Vec3 dragStart;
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
        Core.settings.remove("detuned-string-chorda-sea-raids");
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

    private void drag(int dx, int dy) {
        int x = Core.graphics.getWidth() / 2, y = Core.graphics.getHeight() / 2;
        Core.scene.touchDown(x, y, 0, KeyCode.mouseLeft);
        Core.scene.touchDragged(x + dx, y + dy, 0);
        Core.scene.touchUp(x + dx, y + dy, 0, KeyCode.mouseLeft);
    }

    private void dragToPole(int dy) {
        for (int i = 0; i < 10; i++) drag(0, dy);
    }

    private void click(String name) {
        click(Core.scene.find(name), name);
    }

    private void click(Element el, String name) {
        check(el instanceof Button b && !b.isDisabled(), "missing/disabled " + name);
        Vec2 p = el.localToStageCoordinates(new Vec2(el.getWidth() / 2f, el.getHeight() / 2f));
        Element hit = Core.scene.hit(p.x, p.y, true);
        if (hit == null || !hit.isDescendantOf(el)) {
            shot("obscured");
            throw new AssertionError("Frame " + frame + " " + name + " obscured at " + p + " by " + hit);
        }
        Core.scene.getViewport().project(p);
        tap(p.x, p.y);
    }

    private Button nativeButton(String text) {
        Button button = Core.scene.getDialog().find(e -> e instanceof TextButton b && text.contentEquals(b.getText()));
        check(button != null, "missing native button " + text);
        return button;
    }

    private void difficulty() {
        String option = "detuned-string-sea-raids";
        switch (++rulesFrame) {
            case 1 -> {
                var button = nativeButton(Core.bundle.get("campaign.difficulty"));
                Element fleets = Core.scene.find("detuned-string-fleets");
                var a = button.localToStageCoordinates(new Vec2());
                var b = fleets.localToStageCoordinates(new Vec2());
                check(Math.abs(a.x - b.x) < 1 && b.y + fleets.getHeight() <= a.y && a.y - b.y < 1.5f * button.getHeight(),
                    "fleet entry is not directly below difficulty " + a + " " + b);
                shot("management");
                click(button, "difficulty");
            }
            case 20 -> {
                check(Core.scene.getDialog() == ui.campaignRules && !((Button)Core.scene.find(option)).isChecked(), "raid default");
                click(nativeButton(Difficulty.hard.localized()), "hard");
                click(option);
            }
            case 23 -> {
                check(((Button)Core.scene.find(option)).isChecked(), "raid switch");
                shot("difficulty");
                ui.campaignRules.hide(null);
            }
            case 40 -> {
                check(state.rules.waveTeam.rules().unitHealthMultiplier == Difficulty.hard.enemyHealthMultiplier, "difficulty unapplied");
                origin.planet.loadRules();
                check(origin.planet.campaignRules.difficulty == Difficulty.hard, "difficulty did not persist");
                ui.campaignRules.show(Planets.serpulo);
            }
            case 55 -> {
                check(ui.campaignRules.find(option) == null, "Chorda option leaked to Serpulo");
                ui.campaignRules.hide(null);
            }
            case 72 -> click(nativeButton(Core.bundle.get("campaign.difficulty")), "reopen difficulty");
            case 88 -> Events.fire(new EventType.ResizeEvent());
            case 93 -> {
                check(((Button)Core.scene.find(option)).isChecked(), "setting lost on resize or reopen");
                click(option);
                click(nativeButton(Difficulty.normal.localized()), "normal");
                ui.campaignRules.hide(null);
            }
            case 110 -> {
                check(state.rules.waveTeam.rules().unitHealthMultiplier == 1f, "failed to restore normal");
                System.out.println("[PASS] Native difficulty, fleet entry, live rule change, resize, persistence and planet isolation");
            }
        }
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
        if (!"passage".equals(phase)) return;
        if (++securedFrames == 1) {
            survivors = stationed();
            check(!Groups.bullet.contains(b -> b.team == Team.crux), "enemy shots still live after victory");
        }
        check(stationed() == survivors, "survivors changed after victory");
        if (securedFrames < 15) return;
        check(survivors > 0 && foe == null && enemies.size() == 5 && closeShot, "bad victory " + enemies + " shot " + closeShot);
        check(sea.save.meta.rules.tags.get("detuned-string-sea-encounter", "").equals("passage"), "victory not saved");
        shot("secured");
        System.out.println("[PASS] Actual naval battle and mid-wave return, five unique enemies, surviving ships " + survivors);
        Time.setDeltaProvider(() -> 1f);
        fighting = false;
        ui.planet.show();
    }

    private int landingId;
    private double experimentStart;

    /** Private origin fixture, unmodified destination map, native campaign dialog and loadout. */
    private void landing() throws Exception {
        // Logic advances state.tick from real frame time, independently of Time.delta.
        if (frame == 569 && !state.rules.tags.containsKey("detuned-string-story-cleared")
            && state.tick - experimentStart < 540) return;
        switch (++frame) {
            case 12 -> {
                start();
                Core.settings.put("skipcoreanimation", true);
                origin.info.wasCaptured = true;
                state.rules.waves = state.rules.attackMode = false;
                for (var item : content.items()) player.team().core().items.set(item, 3800);
                target = origin.planet.sectors.get(15);
                target.clearInfo();
                target.preset.unlock();
                target.info.shown = true;
                origin.planet.sectors.get(2).preset.clearUnlock();
                wake.set(90f, 448f);
                wake.health = hp = 137.5f;
            }
            case 35 -> {
                control.input.commandMode = true;
                control.input.selectedUnits.clear().add(wake);
                Events.fire(EventType.Trigger.unitCommandChange);
            }
            case 54 -> click("detuned-string-dispatch");
            case 76 -> pick(target);
            case 82 -> click("fleet-save");
            case 89 -> click("fleet-save");
            case 310 -> {
                check(!wake.isAdded(), "ship failed to sail " + wake.x + " " + wake.y);
                universe.setSeconds(universe.secondsf() + 31);
                ui.planet.show();
            }
            case 336 -> click("detuned-string-fleets");
            case 350 -> click("fleet-enter");
            case 440 -> {
                check(state.isPlaying() && state.getSector() == target && !target.hasBase() && !target.isCaptured()
                    && stationed() == 1 && player.team().core() == null, "no fleet-first landing " + state.getSector()
                    + " " + state.getState() + " over=" + state.gameOver + " base=" + target.hasBase() + " capture="
                    + target.isCaptured() + " ships=" + stationed() + " core=" + player.team().core());
                Unit lead = Groups.unit.find(u -> u.type == content.unit("detuned-string-wake"));
                check(lead.health == hp, "health reset");
                landingId = lead.id;
                Core.camera.position.set(lead.x - 125f, lead.y);
                // Operate F1 from RTS before the first core arrives. The native trial lasts 480 ticks.
                experimentStart = state.tick;
                world.build(378, 115).configTapped();
                check(state.rules.tags.containsKey("detuned-string-ebb-assimilation"), "F1 did not start from RTS");
            }
            case 463 -> shot("landing");
            case 570 -> {
                Time.setDeltaProvider(() -> 1f);
                check(!target.isCaptured() && state.rules.tags.containsKey("detuned-string-story-cleared")
                    && !origin.planet.sectors.get(2).preset.unlocked(), "experiment did not reach waiting state");
                control.playSector(origin);
            }
            case 655 -> {
                check(state.getSector() == origin && stationed() == 0 && !target.hasBase(), "duplicate at source");
                ui.planet.show();
            }
            case 685 -> ui.planet.selectSector(target);
            case 700 -> {
                shot("resume");
                click("fleet-resume");
            }
            case 785 -> {
                check(state.getSector() == target && stationed() == 1 && player.team().core() == null
                    && Groups.unit.getByID(landingId).health == hp && !target.isCaptured(), "resume regenerated map");
                ui.planet.show();
            }
            case 814 -> click("detuned-string-fleets");
            case 832 -> {
                shot("waiting");
                click("fleet-launch-core");
            }
            case 850 -> click("fleet-source-41");
            case 873 -> {
                shot("loadout");
                click(nativeButton(Core.bundle.get("launch.text")), "launch");
            }
            case 950 -> {
                check(state.getSector() == target && target.hasBase() && target.isCaptured() && stationed() == 1
                    && Groups.unit.getByID(landingId).health == hp && player.team().cores().size == 1
                    && origin.info.items.get(Items.copper) < 3800 && origin.planet.sectors.get(2).preset.unlocked(),
                    "late core failed " + target.info.wasCaptured + " " + player.team().cores().size);
                Core.camera.position.set(player.team().core());
            }
            case 980 -> {
                shot("occupied");
                System.out.println("[PASS] Fleet-first story map, experiment, coreless return, native loadout and occupation");
                System.exit(0);
            }
        }
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded) return;
            if (dir.name().startsWith("landing-ui")) {
                landing();
                return;
            }
            if (frame == 229 && rulesFrame < 110) {
                difficulty();
                return;
            }
            if (frame == 2534 && ui.hudfrag.hasToast()) return;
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
                    check(ui.planet.mode == PlanetDialog.Mode.look && ui.planet.selected == null, "native map changed");
                    click("detuned-string-fleets");
                }
                case 250 -> {
                    shot("roster");
                    check(label("fleet-count").contains("1/1") && label("fleet-target").contains("86")
                        && Core.scene.find("fleet-ship-" + wake.id) != null,
                        "missing remaining fleet");
                    dragStart = origin.planet.project(origin, renderer.planets.cam, new Vec3());
                    drag(100, 100);
                }
                case 251 -> {
                    Vec3 moved = origin.planet.project(origin, renderer.planets.cam, new Vec3()).sub(dragStart);
                    check(moved.x > 5f && moved.y > 5f, "sector did not follow upper-right drag " + moved);
                    drag(-100, -100);
                }
                case 252 -> {
                    Vec3 back = origin.planet.project(origin, renderer.planets.cam, new Vec3());
                    check(back.dst(dragStart) < 3f, "opposite drag drifted " + back + " from " + dragStart);
                    dragToPole(-240);
                }
                case 253 -> {
                    float y = renderer.planets.cam.direction.y;
                    check(y < -.999f && y > -1f, "north pole crossed or unreachable " + y);
                    shot("north");
                    drag(0, 120);
                }
                case 254 -> {
                    check(renderer.planets.cam.direction.y > -.99f, "stuck at north pole");
                    shot("north-return");
                    dragToPole(240);
                }
                case 255 -> {
                    float y = renderer.planets.cam.direction.y;
                    check(y > .999f && y < 1f, "south pole crossed or unreachable " + y);
                    drag(0, -120);
                }
                case 256 -> {
                    check(renderer.planets.cam.direction.y < .99f, "stuck at south pole");
                    check(label("fleet-target").contains("86"), "drag changed destination");
                    System.out.println("[PASS] Fleet map follows the pointer and reverses from both poles");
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
                    control.input.commandMode = true;
                    control.input.selectedUnits.clear().add(Groups.unit.find(u -> u.type == content.unit("detuned-string-wake")));
                    Events.fire(EventType.Trigger.unitCommandChange);
                }
                case 960 -> click("detuned-string-dispatch");
                case 974 -> click("fleet-seas");
                case 985 -> {
                    shot("reinforce");
                    click("fleet-reinforce-40");
                }
                case 996 -> {
                    check(label("fleet-target").contains("40"), "reinforcement did not target the encounter");
                    click("fleet-seas");
                }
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
                    ui.planet.show();
                }
                case 1440 -> click("detuned-string-fleets");
                case 1455 -> click("fleet-disband");
                case 1460 -> click("fleet-close");
                case 1470 -> ui.planet.hide();
                // Sail through the cleared sea. Retreat must go to 40, not all the way back to 41.
                case 1495 -> {
                    control.input.commandMode = true;
                    control.input.selectedUnits.clear();
                    for (int i = 0; i < 5; i++) {
                        sailing[i] = ship("wake", 1030 - i * 14, 382 + i * 29);
                        control.input.selectedUnits.add(sailing[i]);
                    }
                    Events.fire(EventType.Trigger.unitCommandChange);
                }
                case 1506 -> click("detuned-string-dispatch");
                case 1522 -> pick(target);
                case 1526 -> click("fleet-save");
                case 1532 -> click("fleet-save");
                case 1810 -> {
                    for (Unit u : sailing) check(!u.isAdded(), "second fleet blocked");
                    universe.setSeconds(universe.secondsf() + 61);
                    ui.planet.show();
                }
                case 1834 -> click("detuned-string-fleets");
                case 1849 -> click("fleet-enter");
                case 1910 -> {
                    check(state.getSector() == target && stationed() == 5, "wrong onward fleet");
                    Unit last = Groups.unit.find(u -> u.type == content.unit("detuned-string-wake"));
                    last.set(1024f, 1024f);
                    ui.planet.show();
                }
                case 1935 -> click("detuned-string-fleets");
                case 1950 -> {
                    check(label("fleet-target").contains("40"), "retreat skipped last neighbour");
                    shot("retreat");
                    click("fleet-retreat");
                }
                case 2070 -> {
                    check(stationed() == 1, "expected one straggler, got " + stationed());
                    ui.paused.show();
                }
                case 2085 -> click("fleet-pause-abandon");
                case 2100 -> click("fleet-keep");
                case 2115 -> {
                    check(stationed() == 1 && "fighting".equals(state.rules.tags.get("detuned-string-sea-encounter")),
                        "cancel abandoned the fleet");
                    ui.paused.hide();
                    ui.planet.show();
                }
                case 2140 -> click("detuned-string-fleets");
                case 2155 -> {
                    check(label("fleet-status").contains("4/5"), "retreat progress");
                    shot("partial-retreat");
                    click("fleet-seas");
                }
                case 2170 -> click("fleet-sea-40");
                case 2230 -> {
                    check(state.getSector() == sea && stationed() == 0, "partial order was delivered early");
                    ui.planet.show();
                }
                case 2255 -> click("detuned-string-fleets");
                case 2270 -> click("fleet-seas");
                case 2285 -> click("fleet-sea-86");
                case 2345 -> {
                    check(state.getSector() == target && stationed() == 1, "lost or copied the straggler on reload");
                    ui.planet.show();
                }
                case 2370 -> click("detuned-string-fleets");
                case 2385 -> {
                    check(label("fleet-status").contains("4/5"), "lost partial retreat on reload");
                    click("fleet-abandon");
                }
                case 2400 -> {
                    shot("abandon");
                    click("fleet-confirm-abandon");
                }
                case 2420 -> {
                    check(stationed() == 0 && "abandoned".equals(target.save.meta.rules.tags.get("detuned-string-sea-encounter")),
                        "abandon result not saved");
                    universe.setSeconds(universe.secondsf() + 31);
                    click("detuned-string-fleets");
                }
                case 2435 -> click("fleet-enter");
                case 2495 -> {
                    check(state.getSector() == sea && stationed() == 4
                        && "passage".equals(state.rules.tags.get("detuned-string-sea-encounter")),
                        "lost evacuees or revoked previous passage");
                    System.out.println("[PASS] Reinforcement picker, retreat to previous sea, pause cancel and 4/5 reload before abandonment");
                    ui.campaignRules.show(sea.planet);
                }
                case 2515 -> {
                    check(!((Button)Core.scene.find("detuned-string-sea-raids")).isChecked(), "raid switch was not saved");
                    click("detuned-string-sea-raids");
                    ui.campaignRules.hide();
                }
                case 2535 -> {
                    // Put the garrison in the centre so every possible edge has
                    // enough approach distance to exercise the raid AI.
                    int index = 0;
                    for (Unit u : Groups.unit) if (u.team == Team.sharded) {
                        u.set(960f + index++ * 32f, 1024f);
                    }
                    for (int t = 0; t < 100 && !Groups.unit.contains(u -> u.team == Team.crux); t++) universe.runTurn();
                    raider = Groups.unit.find(u -> u.team == Team.crux && u.type == UnitTypes.minke);
                    check(raider != null && Groups.unit.count(u -> u.team == Team.crux) == 2, "no isolated raid");
                    raidDistance = raider.dst(Groups.unit.find(u -> u.team == Team.sharded));
                    Core.camera.position.set(raider);
                }
                case 2665 -> {
                    check(raider.isValid() && raider.dst(Groups.unit.find(u -> u.team == Team.sharded)) < raidDistance - 10f
                        && "passage".equals(state.rules.tags.get("detuned-string-sea-encounter"))
                        && state.rules.mission.contains(Core.bundle.get("detuned-string.fleet.raids")), "raid movement or passage");
                    shot("raid");
                    ui.planet.show();
                }
                case 2685 -> click("detuned-string-fleets");
                case 2705 -> {
                    shot("raid-map");
                    System.out.println("[PASS] Live optional sea raid approaching the garrison without reopening passage combat");
                    System.exit(0);
                }
            }
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }
}
