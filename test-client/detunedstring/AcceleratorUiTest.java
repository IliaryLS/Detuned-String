package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.math.geom.Vec2;
import arc.scene.ui.Button;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.TextButton;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Planets;
import mindustry.game.EventType.Trigger;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.type.Planet;
import mindustry.type.Sector;
import mindustry.ui.dialogs.PlanetDialog;
import mindustry.world.Tile;
import mindustry.world.blocks.campaign.Accelerator;
import mindustry.world.blocks.campaign.Accelerator.AcceleratorBuild;

import java.lang.reflect.Method;

import static mindustry.Vars.*;

/** Exercise the actual v160.8 dialog, launch callback, core loadout and sector saves in an isolated profile. */
public class AcceleratorUiTest extends ClientLauncher {
    private static Fi dir;
    private int frame, step;
    private long opened;
    private Planet chorda;
    private PlanetDialog dialog;
    private Sector origin, first;
    private Accelerator block;
    private AcceleratorBuild accelerator;
    private Method canSelect;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 800;
        new SdlApplication(new AcceleratorUiTest(), cfg);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private void setupCampaign() throws Exception {
        check(dataDirectory.file().getCanonicalFile().equals(dir.child("game").file().getCanonicalFile()),
            "accelerator test requires an isolated campaign profile");
        chorda = content.planet("detuned-string-chorda");
        dialog = ui.planet;
        canSelect = PlanetDialog.class.getDeclaredMethod("canSelect", Sector.class);
        canSelect.setAccessible(true);
        origin = Planets.serpulo.getStartSector();
        first = chorda.getStartSector();
        block = (Accelerator)Blocks.interplanetaryAccelerator;
        check(block.launchCandidates == null && origin.planet.launchCandidates.contains(chorda),
            "Chorda must be a Serpulo destination, not a global block override");
        check(!Planets.erekir.launchCandidates.contains(chorda), "Erekir gained an unintended route");
        logic.reset();
        for (Sector sector : new Sector[]{origin, first}) {
            if (sector.save != null) sector.save.delete();
            sector.save = null; // SaveSlot.delete() does not unlink the Sector on repeated test runs.
            sector.clearInfo();
        }
        first.preset.clearUnlock();
        for (var b : content.blocks()) if (b.name.startsWith("detuned-string-")) b.clearUnlock();
        content.unit("detuned-string-frontier").clearUnlock();
        content.sector("detuned-string-after-the-ebb").clearUnlock();
        block.unlock();
        Core.settings.put("lastplanet", origin.planet.name);
        state.map = new mindustry.maps.Map(StringMap.of("name", "Accelerator UI"));
        state.rules = new Rules();
        state.rules.sector = origin;
        state.rules.planet = origin.planet;
        state.rules.canGameOver = false;
        world.loadGenerator(80, 80, tiles -> {
            for (int x = 0; x < 80; x++) for (int y = 0; y < 80; y++) {
                tiles.set(x, y, new Tile(x, y, Blocks.stone, Blocks.air, Blocks.air));
            }
            tiles.getn(24, 40).setBlock(Blocks.coreShard, Team.sharded);
            tiles.getn(40, 40).setBlock(block, Team.sharded);
            for (int x = 45; x < 66; x += 3) for (int y = 34; y < 49; y += 3) {
                tiles.getn(x, y).setBlock(Blocks.batteryLarge, Team.sharded);
            }
        });
        player.team(Team.sharded);
        logic.play();
        accelerator = (AcceleratorBuild)world.build(40, 40);
        for (var stack : block.launchBlock.requirements) accelerator.items.add(stack.item, stack.amount);
        accelerator.items.add(Items.silicon, 137);
        accelerator.items.add(Items.thorium, 29);
        control.saves.saveSector(origin);
        Core.camera.position.set(accelerator);
        open();
    }

    private void open() {
        accelerator.power.graph.batteries.each(b -> b.power.status = 1f);
        accelerator.efficiency = accelerator.progress = 1f;
        check(accelerator.canLaunch(), "charged accelerator unavailable");
        control.input.config.showConfig(accelerator);
        opened = Time.millis();
        check(dialog.isShown() && dialog.mode == PlanetDialog.Mode.planetLaunch, "launch dialog missing");
    }

    private TextButton launchButton() throws Exception {
        check(dialog.state.planet == chorda && dialog.selected == first && first.id == 41, "wrong planet or landing");
        check(dialog.state.otherCamPos == null, "flyover crosses incompatible solar coordinate systems");
        check(first.preset.unlocked() && (boolean)canSelect.invoke(dialog, first), "PlanetDialog rejects #41");
        for (Sector other : chorda.sectors) {
            if (other != first) check(!(boolean)canSelect.invoke(dialog, other), "unintended landing #" + other.id);
        }
        TextButton launch = dialog.sectorTop.find(e -> e instanceof TextButton t
            && Core.bundle.get("sectors.launch").contentEquals(t.getText()));
        check(launch != null && !launch.isDisabled(), "missing launch button");
        return launch;
    }

    private void rejectedLaunches() throws Exception {
        launchButton();
        var callback = dialog.listener;
        int cargo = accelerator.items.total();
        float battery = accelerator.power.graph.getBatteryStored();
        Sector other = chorda.sectors.get(15);
        dialog.selectSector(other);
        callback.get(other);
        dialog.selectSector(first);
        state.rules.sector = Planets.erekir.getStartSector();
        callback.get(first);
        state.rules.sector = origin;
        net.setClientConnected();
        try {
            callback.get(first);
            check(!accelerator.canLaunch(), "client can launch");
        } finally {
            net.reset();
        }
        dialog.hide();
        callback.get(first);
        check(accelerator.items.total() == cargo && accelerator.power.graph.getBatteryStored() == battery
            && !accelerator.launching, "rejected launch spent cargo or power");
        check(dialog.mode == PlanetDialog.Mode.look && dialog.state.planet == origin.planet, "cancel leaked preview");
        check(Core.settings.getString("lastplanet").equals(origin.planet.name), "cancel changed last planet");
        System.out.println("[PASS] Native launch button, landing restrictions, client, stale origin and cancellation");
    }

    private void confirm() throws Exception {
        float battery = accelerator.power.graph.getBatteryStored();
        ScreenUtils.saveScreenshot(dir.child("launch.png"));
        launchButton().fireClick();
        check(accelerator.launching && accelerator.items.total() == 0, "launch did not consume inventory");
        check(Math.abs(battery - accelerator.power.graph.getBatteryStored() - block.powerBufferRequirement) < 1f,
            "launch did not charge the native power requirement once");
        System.out.println("[PASS] Multi-target selection, zoom input and native accelerator payment");
    }

    private void checkArrival() {
        check(state.rules.planet == chorda && state.getSector() == first, "wrong campaign after launch");
        check(Team.sharded.core() != null && Team.sharded.core().block == block.launchBlock, "wrong landing core");
        var items = Team.sharded.core().items;
        check(items.get(Items.silicon) == 137 && items.get(Items.thorium) == 29,
            "landing lost or duplicated accelerator freight: " + items);
        check(first.preset.unlocked() && state.rules.attackMode && state.rules.winWave == 0
            && Team.crux.cores().size == 15, "island attack");
        check(content.block("detuned-string-current-generator").unlockedNowHost() &&
            !content.block("detuned-string-current-generator").isBanned(), "landing generator");
    }

    private static void press(String name) {
        var el = Core.scene.find(name);
        check(el instanceof Button && el.visible, "button missing: " + name);
        var pt = el.localToStageCoordinates(new Vec2(el.getWidth() / 2f, el.getHeight() / 2f));
        var hit = Core.scene.hit(pt.x, pt.y, true);
        check(hit != null && hit.isDescendantOf(el), name + " obscured at " + pt + " by " + hit);
        ((Button)el).fireClick();
    }

    private static void checkTargets() {
        for (int i = 1; i <= 15; i++) {
            Button row = (Button)Core.scene.find("moon-target-" + i);
            check(row != null, "missing target " + i);
            row.validate();
            for (var part : row.getChildren()) {
                check(part.x >= -1f && part.x + part.getWidth() <= row.getWidth() + 1f,
                    "clipped target " + i + " at " + part.x + " + " + part.getWidth() + " of " + row.getWidth());
            }
        }
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded || ++frame < 15) return;
            switch (step) {
                case 0 -> setupCampaign();
                case 1 -> {
                    launchButton();
                    if (Time.timeSinceMillis(opened) < 1300L) return;
                    ScreenUtils.saveScreenshot(dir.child("serpulo-chorda.png"));
                    dialog.viewPlanet(Planets.serpulo, false);
                }
                case 2 -> dialog.viewPlanet(chorda, false);
                case 3 -> rejectedLaunches();
                case 4 -> {
                    if (dialog.isShown()) return;
                    origin.planet.launchCandidates.addUnique(Planets.erekir);
                    first.preset.clearUnlock();
                    open();
                    dialog.viewPlanet(chorda, false);
                }
                case 5 -> {
                    launchButton();
                    dialog.zoom = 1.32f;
                }
                case 6 -> {
                    check(dialog.zoom == 1.32f, "transition overwrote player zoom");
                    if (Time.timeSinceMillis(opened) < 1300L) return;
                    confirm();
                }
                case 7 -> {
                    if (state.getSector() != first || first.save == null) return;
                    checkArrival();
                    first.save.save();
                    origin.save.load();
                    check(state.getSector() == origin && world.build(40, 40).items.total() == 0,
                        "return to source restored spent freight");
                    accelerator = (AcceleratorBuild)world.build(40, 40);
                    origin.planet.launchCandidates.remove(Planets.erekir);
                    for (var stack : block.launchBlock.requirements) accelerator.items.add(stack.item, stack.amount);
                    open();
                    check(dialog.state.planet == origin.planet && dialog.selected == null,
                        "occupied landing preselected on second launch");
                    dialog.viewPlanet(chorda, false);
                }
                case 8 -> {
                    check(dialog.selected == null && !(boolean)canSelect.invoke(dialog, first), "occupied #41 selectable");
                    dialog.selectSector(first);
                    dialog.listener.get(first);
                    check(!accelerator.launching && accelerator.items.total() > 0, "paid to enter existing base");
                    dialog.hide();
                }
                case 9 -> {
                    if (dialog.isShown()) return;
                    first.save.load();
                    checkArrival();
                    dialog.state.planet = origin.planet;
                    dialog.showPlanetLaunch(first, chorda.launchCandidates, s -> {
                        throw new AssertionError("empty destination list left a stale route");
                    });
                    Events.fire(Trigger.acceleratorUse);
                    dialog.listener.get(origin);
                    check(dialog.mode == PlanetDialog.Mode.look, "no-route dialog still active");
                    System.out.println("[PASS] Serpulo to Chorda, cargo preserved and both sector saves reloaded");
                    System.out.println("[PASS] Occupied target and empty outbound route");
                    dialog.hide();
                    ui.hudfrag.shown = true;
                    state.set(mindustry.core.GameState.State.playing);
                    Core.camera.position.set(Team.sharded.core());
                }
                case 10 -> {
                    if (frame < 45) return;
                    ScreenUtils.saveScreenshot(dir.child("island-hud.png"));
                    press("moon-targets");
                }
                case 11 -> {
                    if (frame < 30) return;
                    checkTargets();
                    ScreenUtils.saveScreenshot(dir.child("island-list.png"));
                    press("moon-target-1");
                }
                case 12 -> {
                    if (frame < 30) return;
                    check(Core.camera.position.within(363 * tilesize, 48 * tilesize, 4), "target location " + Core.camera.position);
                    ScreenUtils.saveScreenshot(dir.child("island-target.png"));
                    for (int i = 0; i < 8; i++) Team.crux.cores().first().kill();
                    check(content.unit("detuned-string-frontier").unlockedNowHost(), "missing carrier reward");
                    press("moon-targets");
                }
                case 13 -> {
                    if (frame < 30) return;
                    ScreenUtils.saveScreenshot(dir.child("island-progress.png"));
                    Core.scene.getDialog().hide();
                    while (Team.crux.cores().any()) Team.crux.cores().first().kill();
                }
                case 14 -> {
                    if (frame < 35) return;
                    check(first.isCaptured() && first.info.wasCaptured && !state.rules.waves && !state.gameOver,
                        "last core did not secure a playable sector");
                    check(content.sector("detuned-string-after-the-ebb").unlocked(), "next sector unavailable");
                    first.save.save();
                    first.save.load();
                    check(first.isCaptured() && !state.rules.attackMode && !state.rules.waves, "peace lost after reload");
                    System.out.println("[PASS] Broken Moon target controls, camera, carrier, capture and return");
                    // Simulate a pre-migration cleared sector with no carrier in its research.
                    content.unit("detuned-string-frontier").clearUnlock();
                    ui.hudfrag.shown = true;
                    state.set(mindustry.core.GameState.State.playing);
                    opened = Time.millis();
                }
                case 15 -> {
                    if (Time.timeSinceMillis(opened) < 4000L) return;
                    press("moon-targets");
                }
                case 16 -> {
                    if (frame < 30) return;
                    checkTargets();
                    ScrollPane list = (ScrollPane)Core.scene.find("moon-list");
                    list.setScrollPercentY(1f);
                    list.updateVisualScroll();
                }
                case 17 -> {
                    if (frame < 20) return;
                    ScreenUtils.saveScreenshot(dir.child("island-trial.png"));
                    var ship = content.unit("detuned-string-frontier");
                    int before = Groups.unit.count(u -> u.team == Team.crux && u.type == ship);
                    press("moon-trial");
                    check(first.isCaptured() && !state.rules.waves && ship.unlocked() && Core.scene.find("moon-trial") == null
                        && Groups.unit.count(u -> u.team == Team.crux && u.type == ship) == before,
                        "trial did not withdraw peacefully");
                    System.out.println("[PASS] Host sea trial button, immediate withdrawal and preserved peace");
                    Core.scene.getDialog().hide();
                    origin.save.load();
                    for (String name : new String[]{"emagnetic-concentrator", "combustion-boiler", "lead-wall"}) {
                        var reward = content.block("detuned-string-" + name);
                        check(reward.unlockedNowHost() && mindustry.world.Build.validPlace(reward, Team.sharded, 12, 12, 0),
                            "unusable Serpulo reward " + name);
                    }
                    System.out.println("[PASS] Captured blueprints can be placed back on Serpulo");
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
