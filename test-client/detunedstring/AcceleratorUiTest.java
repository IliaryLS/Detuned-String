package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.math.geom.Vec2;
import arc.scene.event.Touchable;
import arc.scene.ui.Button;
import arc.scene.ui.Label;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Strings;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Planets;
import mindustry.game.EventType.Trigger;
import mindustry.game.Objectives;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.io.SaveIO;
import mindustry.type.Planet;
import mindustry.type.Sector;
import mindustry.ui.dialogs.PlanetDialog;
import mindustry.world.Tile;
import mindustry.world.blocks.campaign.Accelerator;
import mindustry.world.blocks.campaign.Accelerator.AcceleratorBuild;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Properties;

import static mindustry.Vars.*;

/** Exercise the actual v160.8 dialog, launch callback, core loadout and sector saves in an isolated profile. */
public class AcceleratorUiTest extends ClientLauncher {
    private static final String forecast = "detuned-string.achievement.forecast";
    private static final String yesterday = "detuned-string.achievement.yesterday";
    private static final String pending = "detuned-string.call.pending";
    private static Fi dir;
    private int frame, step;
    private long opened;
    private Planet chorda;
    private PlanetDialog dialog;
    private Sector origin, first;
    private Accelerator block;
    private AcceleratorBuild accelerator;
    private Method canSelect, campaignDay, localMinute;
    private int savedMinute;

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
        var sky = mods.locateMod("detuned-string").loader.loadClass("detunedstring.world.planet.TidalEphemeris");
        campaignDay = sky.getMethod("campaignDay");
        localMinute = sky.getMethod("localMinute", Sector.class);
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
        Core.settings.remove("detuned-string-chorda-epoch");
        Core.settings.remove("detuned-string-chorda-epoch-seconds");
        Core.settings.remove("detuned-string-astronomical-clock");
        Core.settings.remove("detuned-string.achievement.times");
        Core.settings.remove(forecast);
        Core.settings.remove(yesterday);
        Core.settings.remove(pending);
        first.preset.clearUnlock();
        for (var b : content.blocks()) if (b.name.startsWith("detuned-string-")) b.clearUnlock();
        content.unit("detuned-string-frontier").clearUnlock();
        for (String id : new String[]{"aleph", "bet", "gimel", "breeze"}) content.unit("detuned-string-" + id).clearUnlock();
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
        checkMobileResearch(false);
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

    private void checkMobileResearch(boolean captured) {
        for (var entry : new mindustry.ctype.UnlockableContent[]{
            content.unit("detuned-string-aleph"), content.unit("detuned-string-bet"), content.unit("detuned-string-gimel"),
            content.block("detuned-string-core-marine"), content.unit("detuned-string-breeze")}) {
            var gate = entry.techNode.objectives.find(o -> o instanceof Objectives.SectorComplete goal && goal.preset == first.preset);
            check(gate != null && gate.complete() == captured && !entry.unlockedHost(), "MCV research gate " + entry);
        }
    }

    private int minute(Sector sector) throws Exception {
        return (int)localMinute.invoke(null, sector);
    }

    private long day() throws Exception {
        return (long)campaignDay.invoke(null);
    }

    private Table clock() {
        Table clock = dialog.find("detuned-string-chorda-clock");
        check(clock != null && clock.parent == dialog, "clock missing after PlanetDialog rebuild");
        return clock;
    }

    private void checkClock(Sector sector) throws Exception {
        Table clock = clock();
        Label label = clock.find(e -> e instanceof Label);
        String text = Strings.stripColors(label.getText());
        int minute = minute(sector);
        String time = String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60);
        check(clock.visible && text.contains(Core.bundle.format("detuned-string.clock.day", day()))
            && text.contains(time) && text.contains(Strings.stripColors(sector.name())), "wrong planet clock: " + text);
        float top = dialog.getHeight() - clock.y - clock.getHeight();
        check(top >= 0 && top <= Scl.scl(60f)
            && Math.abs(clock.x + (clock.getWidth() - dialog.getWidth()) / 2f) <= 1f, "clock not top centre");
        if (dialog.mode == PlanetDialog.Mode.planetLaunch) {
            check(top >= label.getStyle().font.getLineHeight(), "clock overlaps launch prompt");
        }
        Vec2 center = clock.localToStageCoordinates(new Vec2(clock.getWidth() / 2f, clock.getHeight() / 2f));
        var hit = Core.scene.hit(center.x, center.y, true);
        check(clock.touchable == Touchable.enabled && hit != null && hit.isDescendantOf(clock),
            "clock face is not clickable at " + center + ", hit " + hit);
    }

    private void checkClockSelection() throws Exception {
        var selected = dialog.selected;
        var hovered = dialog.hovered;
        Table clock = clock();
        float w = dialog.getWidth(), h = dialog.getHeight();
        try {
            dialog.selected = dialog.hovered = null;
            clock.act(0f);
            checkClock(first);
            Button fleets = dialog.find("detuned-string-fleets");
            check(fleets != null, "missing fleet management on the campaign map");
            Vec2 fleetOrigin = fleets.localToStageCoordinates(new Vec2());
            Vec2 clockOrigin = clock.localToStageCoordinates(new Vec2());
            check(fleetOrigin.x + fleets.getWidth() <= clockOrigin.x || clockOrigin.x + clock.getWidth() <= fleetOrigin.x
                || fleetOrigin.y + fleets.getHeight() <= clockOrigin.y || clockOrigin.y + clock.getHeight() <= fleetOrigin.y,
                "clock overlaps fleet management");
            dialog.selected = chorda.sectors.get(15);
            clock.act(0f);
            checkClock(dialog.selected);
            dialog.hovered = chorda.sectors.get(2);
            clock.act(0f);
            checkClock(dialog.hovered);
            dialog.hovered = chorda.sectors.get(92);
            clock.act(0f);
            checkClock(first);
            dialog.setSize(Scl.scl(640f), Scl.scl(360f));
            clock.act(0f);
            TextButton difficulty = dialog.find(e -> e instanceof TextButton button
                && Core.bundle.get("campaign.difficulty").contentEquals(button.getText()));
            Table list = dialog.expandTable;
            float top = dialog.getHeight() - clock.y - clock.getHeight();
            boolean belowHeader = list.getChildren().size > 0 && list.getChildren().first() instanceof TextButton header
                && !header.isChecked() && top >= header.getHeight();
            check(Math.abs(clock.x + (clock.getWidth() - dialog.getWidth()) / 2f) <= 1f
                && clock.x >= difficulty.parent.getPrefWidth() && clock.y >= 0 && top <= Scl.scl(72f)
                && (!list.visible || belowHeader || clock.x + clock.getWidth() <= dialog.getWidth() - list.getPrefWidth()),
                "clock not clear of native panels at small width: " + clock.x + ", " + top
                    + " width=" + clock.getWidth() + " panels=" + difficulty.parent.getPrefWidth() + ", " + list.getPrefWidth());
        } finally {
            dialog.setSize(w, h);
            dialog.selected = selected;
            dialog.hovered = hovered;
            clock.act(0f);
        }
    }

    private void checkAchievements(int done) {
        boolean revealed = done >= 2;
        Label total = dialog.find("chorda-achievement-total");
        var row = dialog.find("chorda-achievement-forecast");
        String expected = Core.bundle.format("detuned-string.achievement.title", done, Math.max(1, done));
        check(total != null && expected.equals(Strings.stripColors(total.getText())), "expected " + expected);
        check(Core.settings.getBool(forecast) == revealed && (row != null && row.visible) == revealed,
            "wrong hidden achievement state at " + expected);
        check(Core.settings.getBool(yesterday) == (done == 3)
            && (dialog.find("chorda-achievement-yesterday") != null) == (done == 3), "yesterday row " + done);
        if (revealed) {
            for (String key : new String[]{forecast, forecast + ".info"}) {
                String text = Strings.stripColors(Core.bundle.get(key));
                check(dialog.find(e -> e instanceof Label label && e.isDescendantOf(row)
                    && text.equals(Strings.stripColors(label.getText()))) != null, "missing achievement text " + key);
            }
        }
    }

    private void simulateClockChange() throws Exception {
        var mod = mods.locateMod("detuned-string");
        for (String file : new String[]{"bundle.properties", "bundle_zh_CN.properties"}) {
            var bundle = new Properties();
            try (var reader = mod.root.child("bundles").child(file).reader("UTF-8")) {
                bundle.load(reader);
            }
            for (String key : new String[]{forecast, forecast + ".info", yesterday, yesterday + ".info",
                "detuned-string.call.message", "detuned-string.call.missed", "detuned-string.call.sent",
                "detuned-string.call.log"}) {
                check(!bundle.getProperty(key, "").isBlank(), "missing " + key + " in " + file);
            }
        }
        var achievements = mod.loader.loadClass("detunedstring.ui.ChordaAchievement");
        Method sample = achievements.getDeclaredMethod("sampleClock", long.class, long.class);
        sample.setAccessible(true);
        // Use the live detector's time base. Feed all synthetic samples before the next client frame.
        long wall = System.currentTimeMillis(), nanos = System.nanoTime();
        for (long ms : new long[]{0, 1000, 7_201_000, 7_202_000}) {
            sample.invoke(null, wall + ms, nanos + ms * 1_000_000L);
            check(!Core.settings.getBool(forecast), "ordinary elapsed time unlocked forecast at " + ms);
        }
        long elapsed = 7_203_000L;
        sample.invoke(null, wall + elapsed - 3_600_000L, nanos + elapsed * 1_000_000L);
        check(Core.settings.getBool(forecast), "one-hour rollback was not detected");
        check(!Core.settings.getBool(pending), "ordinary clock jump caused a call");
    }

    private void callFromYesterday() throws Exception {
        var achievements = mods.locateMod("detuned-string").loader.loadClass("detunedstring.ui.ChordaAchievement");
        Method sample = achievements.getDeclaredMethod("sampleClock", long.class, long.class);
        sample.setAccessible(true);
        long tower = java.time.Instant.parse("2026-01-01T22:04:00Z").toEpochMilli(), nanos = System.nanoTime();
        sample.invoke(null, tower - 1_000L, nanos);
        sample.invoke(null, tower, nanos + 1_000_000_000L);
        check(!Core.settings.getBool(pending), "ordinary passage through 22:04 triggered call");
        sample.invoke(null, tower + 86_400_000L, nanos + 2_000_000_000L);
        check(!Core.settings.getBool(pending), "wrong day triggered call");
        sample.invoke(null, tower + 59_999L, nanos + 3_000_000_000L);
        check(Core.settings.getBool(pending) != Core.settings.getBool(yesterday), "missing or repeated call");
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

    // SaveSlot.save also queues a minimap PNG from the live pixmap. Loading another
    // world in this same frame disposes it while the encoder is still reading.
    private void saveBeforeImmediateLoad(Sector sector) {
        SaveIO.save(sector.save.file);
        sector.save.meta = SaveIO.getMeta(sector.save.file);
    }

    private void checkQuota(int available, int owned) {
        Label line = dialog.sectorTop.find("detuned-string-marine-counts");
        String expected = Core.bundle.format("detuned-string.marine-counts", available, owned);
        check(line != null && expected.contentEquals(line.getText()),
            "marine quota expected " + expected + ", got " + (line == null ? "none" : line.getText()));
        check(line.getWidth() >= line.getPrefWidth() - 1f && dialog.sectorTop.getCells().peek().get() instanceof TextButton,
            "sector quota clipped or displaced the campaign action");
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
                    checkClock(first);
                    ScreenUtils.saveScreenshot(dir.child("serpulo-chorda.png"));
                    dialog.viewPlanet(Planets.serpulo, false);
                }
                case 2 -> {
                    check(!clock().visible, "Chorda clock appeared on Serpulo");
                    dialog.viewPlanet(chorda, false);
                }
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
                    int dawn = minute(first);
                    check(day() == 1 && dawn >= 359 && dawn <= 366, "initial landing not at dawn: " + dawn);
                    // Advance the isolated campaign clock, without waiting for a real day or reading the system clock.
                    universe.setSeconds(universe.seconds() + 1800f);
                    savedMinute = minute(first);
                    check(day() > 1 && savedMinute > dawn + 60, "campaign time did not advance");
                    check(!Core.settings.getBool(forecast), "campaign time jump unlocked forecast");
                    saveBeforeImmediateLoad(first);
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
                    check(day() > 1 && Math.abs(minute(first) - savedMinute) < 10, "reload reset local time to dawn");
                    System.out.println("[PASS] First landing at 06:00 and campaign time retained on return");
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
                    checkMobileResearch(false);
                    press("moon-targets");
                }
                case 13 -> {
                    if (frame < 30) return;
                    ScreenUtils.saveScreenshot(dir.child("island-progress.png"));
                    Core.scene.getDialog().hide();
                    while (Team.crux.cores().size > 1) Team.crux.cores().first().kill();
                    checkMobileResearch(false);
                    Team.crux.cores().first().kill();
                }
                case 14 -> {
                    if (frame < 35) return;
                    check(first.isCaptured() && first.info.wasCaptured && !state.rules.waves && !state.gameOver,
                        "last core did not secure a playable sector");
                    check(content.sector("detuned-string-after-the-ebb").unlocked(), "next sector unavailable");
                    checkMobileResearch(true);
                    saveBeforeImmediateLoad(first);
                    first.save.load();
                    checkMobileResearch(true);
                    System.out.println("[PASS] MCV research opens after capture, stays paid and survives reload");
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
                    Core.scene.getDialog().hide(null);
                    dialog.show();
                    opened = Time.millis();
                }
                case 18 -> {
                    if (frame < 40 || Time.timeSinceMillis(opened) < 3500L) return;
                    // The capture and unlock toasts queue up on a fresh profile. They still cover
                    // the clock for a second after hasToast() clears, while sliding off the map.
                    if (Time.timeSinceMillis(opened) < 30_000L && (ui.hudfrag.hasToast() ||
                        Core.scene.find(e -> e instanceof Label label &&
                            (Core.bundle.get("unlocked").contentEquals(label.getText()) ||
                             Core.bundle.get("detuned-string.moon.victory").contentEquals(label.getText()))) != null)) return;
                    check(dialog.mode == PlanetDialog.Mode.look && dialog.state.planet == chorda, "wrong campaign view");
                    checkClockSelection();
                    checkAchievements(0);
                    ScreenUtils.saveScreenshot(dir.child("campaign-clock.png"));
                    check(Core.scene.find("chorda-clock-options") == null, "unrequested clock options");
                    savedMinute = minute(first);
                    press("detuned-string-chorda-clock");
                }
                case 19 -> {
                    if (frame < 40) return;
                    check(Core.scene.getDialog().find("chorda-achievement-total") == null,
                        "achievements duplicated in clock options");
                    ScreenUtils.saveScreenshot(dir.child("clock-options.png"));
                    press("chorda-clock-astronomical");
                }
                case 20 -> {
                    if (frame < 40) return;
                    ScreenUtils.saveScreenshot(dir.child("clock-warning.png"));
                    press("chorda-clock-cancel");
                }
                case 21 -> {
                    if (frame < 40) return;
                    checkAchievements(0);
                    check(!Core.settings.getBool("detuned-string.achievement.times") && minute(first) == savedMinute,
                        "cancel changed the clock or awarded the achievement");
                    press("chorda-clock-astronomical");
                }
                case 22 -> {
                    if (frame < 40) return;
                    Vec2 oldPosition = new Vec2(chorda.position.x, chorda.position.z);
                    press("chorda-clock-apply");
                    check(oldPosition.dst(chorda.position.x, chorda.position.z) > 0.001f, "stale star system");
                    check(Core.settings.getBool("detuned-string.achievement.times") &&
                        Core.settings.getBool("detuned-string-astronomical-clock"), "missing clock achievement");
                }
                case 23 -> {
                    if (frame < 40) return;
                    checkAchievements(1);
                    ScreenUtils.saveScreenshot(dir.child("clock-achievement.png"));
                    press("detuned-string-chorda-clock");
                }
                case 24 -> {
                    if (frame < 40) return;
                    simulateClockChange();
                    Core.scene.getDialog().hide(null);
                    opened = Time.millis();
                }
                case 25 -> {
                    if (Time.timeSinceMillis(opened) < 4500L) return;
                    checkAchievements(2);
                    ScreenUtils.saveScreenshot(dir.child("clock-forecast.png"));
                    callFromYesterday();
                    opened = Time.millis();
                }
                case 26 -> {
                    if (Time.timeSinceMillis(opened) < 1550L) return;
                    checkAchievements(3);
                    Label line = dialog.find("chorda-call-message");
                    check(line != null && Core.bundle.get("detuned-string.call.message").contentEquals(line.getText())
                        && Core.atlas.has("detuned-string-Yumu-confused"), "missing call message or portrait");
                    ScreenUtils.saveScreenshot(dir.child("yesterday.png"));
                }
                case 27 -> {
                    if (Time.timeSinceMillis(opened) < 7000L || dialog.find("chorda-call") != null && frame < 900) return;
                    check(dialog.find("chorda-call") == null, "call failed to fade");
                    callFromYesterday();
                    press("chorda-call-log");
                }
                case 28 -> {
                    if (frame < 40) return;
                    var list = Core.scene.getDialog();
                    check("chorda-call-history".equals(list.name)
                        && list.find(el -> el instanceof Label l && "202601012204".contentEquals(l.getText())) != null
                        && list.find("chorda-call-sent") == null && list.find("chorda-call-message") == null,
                        "log should only show the numeric entry");
                    ScreenUtils.saveScreenshot(dir.child("yesterday-log.png"));
                    press("chorda-replay-yesterday");
                    opened = Time.millis();
                }
                case 29 -> {
                    if (Time.timeSinceMillis(opened) < 3000L) return;
                    check(dialog.find("chorda-call") != null && !Core.settings.getBool(pending), "manual replay missing");
                    Label sent = dialog.find("chorda-call-sent");
                    check(sent != null && sent.getText().toString().contains("2026-01-02 22:04 UTC"), "wrong missed call date");
                    ScreenUtils.saveScreenshot(dir.child("yesterday-replay.png"));
                    System.out.println("[PASS] Yesterday call, numeric record, manual replay and tomorrow's UTC timestamp");
                    checkAchievements(3);
                    check(Core.settings.getBool("detuned-string-astronomical-clock"), "replay changed the clock");
                    press("detuned-string-chorda-clock");
                }
                case 30 -> {
                    if (frame < 40) return;
                    press("chorda-clock-campaign");
                }
                case 31 -> {
                    if (frame < 40) return;
                    checkAchievements(3);
                    press("chorda-clock-apply");
                    check(Core.settings.getBool("detuned-string.achievement.times") && minute(first) == savedMinute,
                        "clock switch lost progress");
                    System.out.println("[PASS] Clock modes, warning, reloading the sky and achievement");
                    opened = Time.millis();
                }
                case 32 -> {
                    if (Time.timeSinceMillis(opened) < 1200L) return;
                    check(Core.scene.getDialog() == dialog, "switch did not return to the planet map");
                    checkAchievements(3);
                    check(!Core.settings.getBool(pending), "duplicate call");
                    System.out.println("[PASS] Hidden forecast achievement, live planet list and retained progress");
                    content.block("detuned-string-core-marine").quietUnlock();
                    dialog.selectSector(first);
                }
                case 33 -> {
                    checkQuota(1, 0);
                    content.unit("detuned-string-breeze").spawn(Team.sharded, 505 * tilesize, 78 * tilesize);
                }
                case 34 -> {
                    if (dialog.find("chorda-call") != null && frame < 900) return;
                    checkQuota(0, 1);
                    ScreenUtils.saveScreenshot(dir.child("marine-quota.png"));
                    saveBeforeImmediateLoad(first);
                    dialog.hide(null);
                    origin.save.load();
                    for (String name : new String[]{"emagnetic-concentrator", "combustion-boiler", "lead-wall"}) {
                        var reward = content.block("detuned-string-" + name);
                        check(reward.unlockedNowHost() && mindustry.world.Build.validPlace(reward, Team.sharded, 12, 12, 0),
                            "unusable Serpulo reward " + name);
                    }
                    System.out.println("[PASS] Captured blueprints can be placed back on Serpulo");
                    dialog.show();
                    dialog.viewPlanet(chorda, false);
                    dialog.selectSector(first);
                }
                case 35 -> {
                    checkQuota(0, 1);
                    dialog.viewPlanet(origin.planet, false);
                    dialog.selectSector(origin);
                }
                case 36 -> {
                    checkQuota(1, 0);
                    System.out.println("[PASS] Live and saved sector quotas, Breeze and switching planets");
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
