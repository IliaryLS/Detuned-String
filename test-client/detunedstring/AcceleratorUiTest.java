package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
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
