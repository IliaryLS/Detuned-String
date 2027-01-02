package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Color;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.scene.Element;
import arc.scene.ui.Button;
import arc.scene.ui.Image;
import arc.scene.ui.ImageButton;
import arc.scene.ui.Label;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.Slider;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Table;
import arc.struct.ObjectSet;
import arc.struct.StringMap;
import arc.util.Reflect;
import arc.util.ScreenUtils;
import arc.util.Strings;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.ai.UnitStance;
import mindustry.content.Blocks;
import mindustry.content.Planets;
import mindustry.content.UnitTypes;
import mindustry.core.GameState.State;
import mindustry.ctype.UnlockableContent;
import mindustry.game.EventType;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.type.Sector;
import mindustry.ui.Styles;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.Radar.RadarBuild;
import mindustry.world.blocks.power.SolarGenerator.SolarGeneratorBuild;
import mindustry.world.meta.Attribute;

import java.util.Arrays;

import static mindustry.Vars.*;

/** Isolated, real desktop client. No user settings, saves, network or mods are read. */
public class WaterUiTest extends ClientLauncher {
    private static final String key = "detuned-string-reflections";
    private static final boolean diveOnly = "1".equals(System.getenv("DETUNED_DIVE_ONLY"));
    private static Fi dir;
    private static final Team own = Team.sharded, enemy = Team.crux;
    private static final int cx = 512, cy = 416;
    private int frame;
    private long lastFrame;
    private Unit sub, ship, skim, plane, scout, enemySub, escort;
    private UnitStance dive;
    private Button toggle, solarToggle;
    private Table options;
    private static final String water = "detuned-string-water-";
    private Slider shadowLength;
    private final double[] off = new double[120], on = new double[120];
    private byte[] withReflections;
    private int fired, hit, contact, surfaced;
    private RadarBuild radar;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 800;
        new SdlApplication(new WaterUiTest(), cfg);
    }

    private void check(boolean ok, String why) {
        if (!ok) throw new AssertionError("frame " + frame + " " + why);
    }

    private static int shore(int x) {
        if (x >= 57 && x <= 68) return 58;
        return 58 + Math.round(2f * Mathf.sin(x * 0.42f)) - Math.max(0, Math.abs(x - 64) - 12);
    }

    private void map() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Tidal inlet"));
        state.rules = new Rules();
        state.rules.unitCap = 300;
        state.rules.canGameOver = false;
        state.rules.pvpAutoPause = false;
        state.rules.waves = false;
        world.loadGenerator(128, 104, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                int bank = y - shore(x);
                var floor = bank <= -4 ? Blocks.deepwater : bank <= -2 ? Blocks.water : bank == -1 ? Blocks.sandWater :
                    bank < 2 ? Blocks.sand : bank < 4 ? Blocks.dacite : Blocks.grass;
                tiles.set(x, y, new Tile(x, y, floor, Blocks.air, Blocks.air));
            }
            tiles.getn(19, 77).setBlock(Blocks.coreShard, own);
            tiles.getn(108, 77).setBlock(Blocks.coreShard, enemy);
            tiles.getn(61, 59).setBlock(Blocks.ripple, own);
            tiles.getn(66, 59).setBlock(Blocks.spectre, own);
            for (int x = 55; x < 75; x++) {
                if (x < 60 || x == 63 || x == 64 || x > 68) tiles.getn(x, shore(x)).setBlock(Blocks.titaniumWall, own);
            }
        });
        player.team(own);
        logic.play();
        Time.setDeltaProvider(() -> 1f);
        Core.settings.put("detach-camera", true);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("commandmodehold", false);
        Core.settings.put("screenshake", 0);
        Core.settings.put("fpscap", 0);
        Core.settings.put(sideKey, true);
        Core.settings.put(key, true);
        Core.camera.position.set(cx, cy);
        renderer.setScale(5f);
        dive = content.unitStances().find(s -> s.name.equals("detuned-string-dive"));
        check(dive != null && dive.getIcon() == Icon.down && dive.localized().contains("潜航"), "dive UI");
    }

    private Unit spawn(String name, Team team, float x, float y, float heading) {
        Unit u = content.unit("detuned-string-" + name).spawn(team, x, y);
        u.rotation = heading;
        if (u.isCommandable()) u.command().setStance(UnitStance.holdFire);
        return u;
    }

    private void click(Element element) {
        check(element != null, "control missing");
        Vec2 p = element.localToStageCoordinates(new Vec2(element.getWidth() / 2f, element.getHeight() / 2f));
        Element hit = Core.scene.hit(p.x, p.y, true);
        check(hit != null && hit.isDescendantOf(element), "control obscured");
        Core.scene.getViewport().project(p);
        Core.scene.touchDown(Math.round(p.x), Math.round(p.y), 0, KeyCode.mouseLeft);
        Core.scene.touchUp(Math.round(p.x), Math.round(p.y), 0, KeyCode.mouseLeft);
    }

    private Button option(String key) {
        String text = Core.bundle.get("setting." + key + ".name");
        return options.find(e -> e instanceof Button button &&
            button.find(child -> child instanceof Label l && l.getText().toString().equals(text)) != null);
    }

    private ImageButton diveButton() {
        Table panel = Reflect.get(ui.hudfrag.blockfrag, "commandTable");
        return panel.find(e -> e instanceof ImageButton b && b.getImage().getDrawable() == dive.getIcon());
    }

    private void shot(String name) {
        ScreenUtils.saveScreenshot(dir.child(name + ".png"));
    }

    private void comparison() {
        byte[] pixels = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
        int water = 0, land = 0, open = 0;
        for (int i = 0; i < pixels.length; i += 4) {
            if (pixels[i] == withReflections[i] && pixels[i + 1] == withReflections[i + 1]
                && pixels[i + 2] == withReflections[i + 2]) continue;
            Vec2 p = Core.camera.unproject(i / 4 % 1280 + 0.5f, i / 4 / 1280 + 0.5f);
            Tile t = world.tileWorld(p.x, p.y);
            if (p.y < cy - 68f) open++;
            if (t != null && t.floor().isLiquid) water++;
            else land++;
        }
        System.out.println("Reflection pixel delta water=" + water + " land=" + land + " open=" + open);
        check(water > 750 && land == 0 && open == 0, "coast clipping or tinted open water");
    }

    private void fleet() {
        map();
        ui.hudfrag.shown = false;
        renderer.setScale(3f);
        for (int x = 0; x < 12; x++) for (int y = 0; y < 8; y++) {
            spawn((x + y) % 3 == 0 ? "flux" : "wake", own, 308 + x * 27, 200 + y * 24, 0);
        }
    }

    private void report(String label, double[] samples) {
        double fps = samples.length * 1000d / Arrays.stream(samples).sum();
        Arrays.sort(samples);
        System.out.printf("[FLEET] reflections=%s count=96 median=%.2fms mean=%.1f fps p95=%.2fms%n",
            label, samples[60], fps, samples[113]);
    }

    private void sortie(int tick) {
        if (tick == 0) {
            map();
            ui.hudfrag.shown = false;
            for (int x = 49; x <= 54; x++) for (int y = 42; y <= 51; y++) {
                world.tile(x, y).setFloor(Blocks.water.asFloor());
            }
            sub = spawn("cyanonorm", own, cx - 98, cy - 20, 0);
            ship = spawn("wake", enemy, cx + 69, cy - 20, 180);
            sub.command().commandPosition(new Vec2(cx + 4, cy - 20));
            Events.on(EventType.UnitDamageEvent.class, e -> {
                if (e.unit == ship && e.bullet.type.underwater && hit == 0) hit = frame - 865;
            });
        }
        if (tick == 44) {
            check(sub.x > cx - 77 && sub.floorOn().isDeep(), "depart pier " + sub.x);
            Call.setUnitStance(player, new int[]{sub.id}, dive, true);
        }
        if (tick == 93) {
            check(!sub.targetable(enemy), "dive underway");
            sub.command().disableStance(UnitStance.holdFire);
            sub.command().commandTarget(ship);
        }
        if (fired == 0 && Groups.bullet.contains(b -> b.owner == sub && b.type.underwater)) {
            fired = tick;
            check(!sub.targetable(enemy), "torpedo broke cover");
        }
        if (fired > 0 && tick == fired + 16) {
            shot("torpedo");
            sub.command().setStance(UnitStance.holdFire);
        }
        if (hit > 0 && tick == hit + 3) {
            check(fired > 0 && ship.damaged() && !sub.targetable(enemy), "torpedo impact");
            ship.command().disableStance(UnitStance.holdFire);
        }
        if (hit > 0 && contact == 0 && sub.targetable(enemy)) {
            check(sub.command().hasStance(dive) && sub.getDuration(content.statusEffect("detuned-string-echoing")) > 0,
                "emerged without sonar");
            contact = tick;
            ship.command().setStance(UnitStance.holdFire);
            sub.command().commandPosition(new Vec2(cx - 100, cy - 42));
        }
        if (contact > 0 && tick == contact + 21) shot("sonar");
        if (contact > 0 && surfaced == 0 && !sub.command().hasStance(dive)) {
            check(!sub.floorOn().isDeep() && sub.targetable(enemy), "return from patrol");
            surfaced = tick;
        }
        if (tick % 90 == 0) System.out.printf("[SORTIE] tick=%d x=%.1f fired=%d hit=%d sonar=%d surface=%d%n",
            tick, sub.x, fired, hit, contact, surfaced);
        if (tick >= 540 || (surfaced > 0 && tick >= surfaced + 42)) {
            check(sub.isValid() && surfaced > contact && contact > hit && hit > fired && fired > 0, "incomplete sortie");
            shot("return");
            System.out.println("[PASS] Complete sortie via commands, torpedo collision, automatic sonar and return");
            ui.content.show(sub.type);
            stats = frame;
        }
    }

    private int stats;

    private Table radarList(boolean incoming) {
        Table list = ui.content.cont.find(incoming ? "detuned-string-observers" : "detuned-string-targets");
        check(list != null, "missing radar list " + incoming);
        return list;
    }

    private Label radarHeader() {
        Label title = ui.content.cont.find(e -> e instanceof Label l && "雷达".contentEquals(l.getText()));
        check(title != null, "missing radar category");
        return title;
    }

    private void scrollRadar() {
        ScrollPane pane = ui.content.cont.find(e -> e instanceof ScrollPane);
        float top = pane.localToStageCoordinates(new Vec2(0, pane.getHeight())).y;
        Label heading = radarHeader();
        float y = heading.localToStageCoordinates(new Vec2(0, heading.getHeight())).y;
        pane.setScrollY(Mathf.clamp(pane.getScrollY() + top - y, 0f, pane.getMaxY()));
        pane.updateVisualScroll();
    }

    private Table radarRow(boolean incoming, UnlockableContent other, String power, String range) {
        Table row = radarList(incoming).find(other.name);
        check(row != null && row.getBackground() == Styles.grayPanel, "missing radar panel " + other.name);
        String subtitle = (incoming ? "雷达强度 " : "隐形强度 ") + power;
        Label value = row.find(e -> e instanceof Label l && (range + " 格").equals(Strings.stripColors(l.getText())));
        Label strength = row.find(e -> e instanceof Label l && subtitle.contentEquals(l.getText()));
        check(value != null && strength != null && row.find(e -> e instanceof Image i && i.getRegion() == other.uiIcon) != null
            && row.find(e -> e instanceof Label l && other.localizedName.contentEquals(l.getText())) != null,
            "wrong radar values or icon " + other.name);
        check(value.localToStageCoordinates(new Vec2()).x > strength.localToStageCoordinates(new Vec2(strength.getWidth(), 0)).x,
            "misplaced radar range " + other.name);
        return row;
    }

    private void radarStrength(String power) {
        Label label = ui.content.cont.find(e -> e instanceof Label l && Strings.stripColors(l.getText()).startsWith("雷达强度:"));
        check(label != null && ((Table)label.parent).find(e -> e instanceof Label l && power.equals(Strings.stripColors(l.getText()).trim())) != null,
            "wrong radar strength " + power);
    }

    /** Every listed observer must give the same answer when its own entry is opened. */
    private void reciprocalRanges(UnlockableContent target) {
        var observers = radarList(true).getChildren();
        var seen = new ObjectSet<String>();
        for (var entry : observers) {
            Table row = (Table)entry;
            check(seen.add(row.name), "duplicate entry " + row.name);
            UnlockableContent source = content.unit(row.name);
            if (source == null) source = content.block(row.name);
            check(source != null && !source.isHidden() && !source.hideDatabase, "hidden observer " + row.name);
            Label subtitle = row.find(e -> e instanceof Label l && l.getText().toString().startsWith("雷达强度 "));
            Label range = row.find(e -> e instanceof Label l && Strings.stripColors(l.getText()).endsWith(" 格"));
            check(subtitle != null && range != null, "incomplete observer row " + row.name);
            ui.content.show(source);
            radarStrength(subtitle.getText().toString().substring("雷达强度 ".length()));
            radarRow(false, target, "1", Strings.stripColors(range.getText()).replace(" 格", ""));
        }
        System.out.println("[PASS] Reciprocal radar distances for " + seen.size + " observers in mixed tech");
    }

    private void radarShot(String name, Table last) {
        Label header = radarHeader();
        Vec2 start = header.localToStageCoordinates(new Vec2(0, header.getHeight()));
        Vec2 end = last.localToStageCoordinates(new Vec2(last.getWidth(), 0));
        check(start.y < 765 && end.y > 80, "clipped radar section " + start + " " + end);
        ScreenUtils.saveScreenshot(dir.child(name + ".png"), Math.round(start.x) - 6, Math.round(end.y) - 6,
            Math.round(end.x - start.x) + 12, Math.round(start.y - end.y) + 6);
    }

    private void radarPages(int tick) {
        var target = content.unit("detuned-string-skim");
        var station = content.block("detuned-string-station-radar");
        var glint = content.unit("detuned-string-glint");
        switch (tick) {
            case 32 -> {
                shot("sub-stats");
                ui.content.hide(null);
                ui.content.show(target);
            }
            case 56 -> {
                shot("air-overview");
                scrollRadar();
            }
            case 64 -> {
                shot("air-stats");
                radarStrength("0.5");
                radarRow(false, target, "1", "9.19");
                Table flare = radarRow(true, UnitTypes.flare, "2", "18.38");
                radarRow(true, glint, "1.5", "15.92");
                radarRow(true, content.unit("detuned-string-equinox"), "1.5", "15.92");
                radarRow(true, UnitTypes.zenith, "1", "13");
                radarRow(true, UnitTypes.horizon, "0.5", "9.19");
                radarRow(true, station, "1", "120");
                Table list = radarList(true);
                for (String id : new String[]{"radar", "avert", "detuned-string-su-47", "detuned-string-frontier-equinox",
                    "detuned-string-skim-echo", "detuned-string-frontier-saiun"}) {
                    check(list.find(id) == null, "unavailable entry " + id);
                }
                radarShot("radar-entry", (Table)list.getChildren().get(4));
                click(flare.find(e -> e instanceof Image));
            }
            case 74, 94, 114 -> scrollRadar();
            case 80 -> {
                shot("scout-stats");
                radarStrength("2");
                Table skimRow = radarRow(false, target, "1", "18.38");
                radarShot("scout-entry", skimRow);
                click(skimRow.find(e -> e instanceof Image));
            }
            case 87 -> {
                check(radarList(true).find("flare") != null, "radar icon navigation");
                ui.content.show(station);
            }
            case 100 -> {
                shot("station-stats");
                radarStrength("1");
                radarShot("station-entry", radarRow(false, target, "1", "120"));
                state.rules.planet = Planets.sun;
                state.rules.fog = true;
                ui.content.show(target);
                radarRow(true, Blocks.radar, "1", "34");
                radarRow(true, UnitTypes.avert, "2", "18.38");
                reciprocalRanges(target);
                ui.content.show(Blocks.radar);
                state.rules.fog = false;
            }
            case 120 -> {
                shot("ground-stats");
                radarStrength("1");
                radarShot("ground-entry", radarRow(false, target, "1", "34"));
                ui.content.show(glint);
                radarStrength("1.5");
                radarRow(false, target, "1", "15.92");
                ui.content.show(UnitTypes.zenith);
                radarStrength("1");
                radarRow(false, target, "1", "13");
                state.rules.bannedUnits.add(glint);
                ui.content.show(UnitTypes.flare);
                check(radarList(false).find(target.name) == null, "missing prerequisite still yields Skim");
                check(radarList(false).find(e -> e instanceof Label l && Core.bundle.get("none.inmap").contentEquals(l.getText())) != null,
                    "missing empty state");
                state.rules.bannedUnits.clear();
                state.rules.bannedBlocks.add(Blocks.airFactory);
                ui.content.show(target);
                check(radarList(true).find("flare") == null && radarList(true).find(glint.name) == null,
                    "banned factory still supplies aircraft");
                state.rules.bannedBlocks.clear();
                state.rules.unitWhitelist = true;
                state.rules.bannedUnits.add(UnitTypes.flare);
                ui.content.show(target);
                check(radarList(true).find("flare") != null && radarList(true).find(glint.name) == null,
                    "unit whitelist ignored");
                state.rules.unitWhitelist = false;
                state.rules.bannedUnits.clear();
                ui.content.show(UnitTypes.dagger);
                check(ui.content.cont.find("detuned-string-targets") == null, "radar leaked to ground unit");
                ui.content.hide(null);
                System.out.println("[PASS] Per-aircraft radar rows, both ground radars, two-way navigation and production filters");
            }
        }
    }

    private void radarPass(int tick) {
        if (tick == 0) {
            map();
            ui.hudfrag.shown = false;
            world.tile(55, 58).setBlock(Blocks.radar, own);
            world.tile(54, 58).setBlock(Blocks.powerSource, own);
            radar = (RadarBuild)world.build(55, 58);
            radar.progress = 0.26f;
            skim = spawn("skim", enemy, cx + 108, cy - 18, 180);
        }
        if (tick < 97) skim.vel.set(-2.08f, 0);
        if (tick == 34) {
            check(!skim.targetable(own) && skim.vel.len() > 1.65f, "visible before ground contact");
            shot("cruise");
        }
        if (tick == 87) {
            check(radar.efficiency > 0 && skim.targetable(own) && !skim.targetable(Team.green),
                "ground radar team lock " + radar.efficiency + " " + radar.fogRadius() + " " + skim.x);
            shot("radar");
            world.tile(54, 58).setAir();
        }
        if (tick == 146) {
            check(radar.efficiency == 0f && !skim.targetable(own), "radar contact after power loss");
            shot("recloaked");
            System.out.println("[PASS] Powered radar, moving Skim, observer-only reveal and power loss");
            logic.reset();
            ui.content.show(content.unit("detuned-string-skim"));
            radarStrength("0.5");
            for (boolean incoming : new boolean[]{false, true}) {
                Table list = radarList(incoming);
                check(list.getChildren().size == 1 && list.getChildren().first() instanceof Label message
                    && Core.bundle.get("stat.showinmap").contentEquals(message.getText()), "menu leaked radar contacts");
            }
            ui.content.hide(null);
            System.out.println("[PASS] Water UI, stance clicks, coastal clipping, reveal, zoom, pause and map change");
            return;
        }
        if (Boolean.getBoolean("detuned.recordWater") && tick >= 4 && tick % 2 == 0) {
            shot("radar-%03d".formatted((tick - 4) / 2));
        }
    }

    private static final String sideKey = "detuned-string-side-shadows";
    private static final String lengthKey = "detuned-string-shadow-length", solarKey = "detuned-string-solar-shadows";
    private int shortShadow, normalShadow, longShadow;
    private byte[] bare, cast;
    private Color planeOutline;
    private boolean chorda;
    private mindustry.graphics.Shaders.DarknessShader stock;

    private mindustry.world.Block coast(String name, mindustry.world.Block original) {
        return chorda ? content.block("detuned-string-" + name) : original;
    }

    private void coast() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Breakwater"));
        state.rules = new Rules();
        state.rules.canGameOver = state.rules.waves = false;
        chorda = content.block("detuned-string-deep-seawater") != null;
        var deep = coast("deep-seawater", Blocks.deepwater);
        var sea = coast("seawater", Blocks.water);
        var sand = coast("sand-seawater", Blocks.sandWater);
        var dark = coast("darksand-seawater", Blocks.darksandWater);
        world.loadGenerator(128, 104, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                int shore = x < 56 ? 54 - Math.min(4, 56 - x) : x < 61 ? 52 :
                    x < 68 ? 54 : 53 - Math.min(4, (x - 68) / 2);
                int d = y - shore;
                var floor = d < -3 ? deep : d < -1 ? sea : d < 0 ? (x < 56 || x >= 70 ? dark : sand)
                    : x < 56 || x >= 73 ? Blocks.darksand : d < 4 ? Blocks.sand : d < 6 ? Blocks.dacite : Blocks.grass;
                if (y >= 64 && y < 87) {
                    floor = x < 56 ? Blocks.grass : x < 64 ? Blocks.sand : x < 72 ? Blocks.stone : Blocks.metalFloor;
                }
                tiles.set(x, y, new Tile(x, y, floor, Blocks.air, Blocks.air));
            }
            tiles.getn(19, 77).setBlock(Blocks.coreShard, own);
        });
        player.team(own);
        logic.play();
        renderer.setScale(5f);
        Core.settings.put(key, false);
        Core.settings.put(sideKey, true);
        ui.hudfrag.shown = false;
        stock = mindustry.graphics.Shaders.darkness;
    }

    private void breakwater() {
        for (int x = 61; x <= 63; x++) world.tile(x, 54).setBlock(Blocks.titaniumWall, own);
        world.tile(65, 55).setBlock(Blocks.ripple, own);
        for (int x = 59; x <= 60; x++) world.tile(x, 52).setBlock(Blocks.titaniumWall, own);
        for (int x = 51; x <= 54; x++) {
            for (int y = 55; y <= 57 + x % 2; y++) world.tile(x, y).setBlock(Blocks.stoneWall);
        }
        for (int x = 70; x <= 75; x++) world.tile(x, 57).setBlock(Blocks.titaniumWall, own);
        for (int y = 54; y < 57; y++) world.tile(75, y).setBlock(Blocks.titaniumWall, own);
        // The top wall has dry sand on the left and another wall below. Its west face
        // should still reflect in the one tile of water diagonally to its southwest.
        world.tile(69, 53).setBlock(Blocks.titaniumWall, own);
        world.tile(69, 52).setBlock(Blocks.thoriumWall, own);
        for (int x = 69; x <= 73; x++) world.tile(x, 51).setBlock(Blocks.thoriumWall, own);
    }

    // Read the exact same paused frame with and without the casters. Check each pixel of
    // both seams, including the SW corner over dry land beside the first flooded tile.
    private int darker(byte[] frame, float x0, float y0, float x1, float y1, boolean all) {
        Vec2 lo = Core.camera.project(x0 * 8f, y0 * 8f).cpy();
        Vec2 hi = Core.camera.project(x1 * 8f, y1 * 8f);
        int changed = 0, count = 0;
        for (int y = Mathf.ceil(lo.y); y < (int)hi.y; y++) for (int x = Mathf.ceil(lo.x); x < (int)hi.x; x++) {
            int i = (y * 1280 + x) * 4;
            int delta = 0;
            for (int c = 0; c < 3; c++) delta += (bare[i + c] & 255) - (frame[i + c] & 255);
            if (delta > 6) changed++;
            count++;
        }
        check(count > 0 && (!all || changed == count), "shadow gap at " + x0 + "," + y0 + " pixels " + changed + "/" + count);
        return changed;
    }

    private int transition(byte[] after, int tileX) {
        // Measure the 4% to 26% dimming band against the exact same piece of floor.
        Vec2 start = Core.camera.project(tileX * 8f, 75.52f * 8f).cpy();
        int width = 0;
        for (int px = 0; px < 16; px++) {
            int x = (int)start.x + px;
            for (int y = (int)start.y; y < (int)start.y + 32; y++) {
                int i = (y * 1280 + x) * 4;
                int a = 0, b = 0;
                for (int c = 0; c < 3; c++) {
                    a += bare[i + c] & 255;
                    b += after[i + c] & 255;
                }
                if (b < a * 0.96f && b > a * 0.74f) width++;
            }
        }
        return Math.round(width / 16f);
    }

    // Count shaded pixels directly below one tile of the titanium wall on metal.
    private int shadowPixels() {
        check(state.isPaused(), "shadow probe requires a frozen frame");
        return darker(ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false), 75f, 75.25f, 76f, 76.5f, false);
    }

    // Run the actual campaign light update without changing the test map or any saves.
    private void sectorLight(boolean day) {
        universe.updateGlobal();
        var sectors = Planets.serpulo.sectors;
        var sector = sectors.find(s -> s.preset == null && (day ? s.getLight() > 0.85f : s.getLight() < 0.08f));
        check(sector != null, "no campaign test sector");
        state.rules.sector = sector;
        try {
            universe.update();
            var panel = (SolarGeneratorBuild)world.tile(71, 69).build;
            panel.updateTile();
            System.out.printf("[SOLAR] sector=%d multiplier=%.2f efficiency=%.3f%n",
                sector.id, state.rules.solarMultiplier, panel.productionEfficiency);
            check(day ? panel.productionEfficiency == 1f : panel.productionEfficiency < 0.30f, "sector sunlight");
        } finally {
            state.rules.sector = null;
        }
    }

    private void materials(int tick) {
        if (tick >= 30) {
            diveSequence(tick - 30);
            return;
        }
        Core.camera.position.set(cx, 74 * 8);
        switch (tick) {
            case 5 -> {
                bare = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                for (int x = 50; x < 79; x++) world.tile(x, 77).setBlock(Blocks.titaniumWall, own);
                for (int x = 52; x <= 76; x += 8) {
                    world.tile(x, 79).setBlock(Blocks.titaniumWallLarge, own);
                    var mech = UnitTypes.fortress.spawn(own, x * 8f, 72 * 8f);
                    mech.rotation = 210f;
                }
                state.set(State.playing);
            }
            case 17 -> state.set(State.paused);
            case 20 -> {
                shot("materials");
                var after = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                int grass = transition(after, 52), sand = transition(after, 60);
                int rock = transition(after, 68), metal = transition(after, 76);
                System.out.printf("[MATERIAL] grass=%d sand=%d stone=%d metal=%d%n", grass, sand, rock, metal);
                check(grass > sand && sand > rock && rock > metal && metal <= 2, "shadow softness order");
                System.out.println("[PASS] One wall across grass, sand, stone and metal");
                shot("shadow-normal");
                normalShadow = shadowPixels();
                shadowLength.setValue(50);
            }
            case 21 -> {
                shot("shadow-short");
                shortShadow = shadowPixels();
                shadowLength.setValue(150);
            }
            case 22 -> {
                shot("shadow-long");
                longShadow = shadowPixels();
                System.out.printf("[SHADOW] short=%d normal=%d long=%d%n", shortShadow, normalShadow, longShadow);
                check(shortShadow > 0 && shortShadow < 0.65f * normalShadow && longShadow > 1.35f * normalShadow,
                    "manual shadow length");
                shadowLength.setValue(100);
                Core.settings.put(solarKey, true);
                state.rules.solarMultiplier = 0f;
            }
            case 23 -> {
                check(shadowPixels() == normalShadow, "zero solar output changed shadow length");
                state.rules.solarMultiplier = 1f;
            }
            case 24 -> {
                check(shadowPixels() == normalShadow, "standard solar output");
                state.rules.solarMultiplier = 3f;
            }
            case 25 -> {
                check(shadowPixels() == normalShadow, "solar multiplier changed shadow length");
                // Isolate the wall from the night overlay while keeping the solar rules active.
                Core.settings.put("drawlight", false);
                state.rules.lighting = true;
                state.rules.ambientLight.a = 0.75f;
                state.envAttrs.set(Attribute.light, 0.25f);
                state.rules.solarMultiplier = 2f;
            }
            case 26 -> {
                check(shadowPixels() == normalShadow, "ambient and environmental light");
                state.rules.solarMultiplier = 1f;
                state.envAttrs.set(Attribute.light, 0f);
                world.tile(71, 69).setBlock(Blocks.solarPanel, own);
                world.tile(67, 69).setBlock(Blocks.multiplicativeReconstructor, own);
                sectorLight(true);
            }
            case 27 -> {
                check(shadowPixels() == normalShadow, "daylight shadow");
                sectorLight(false);
            }
            case 28 -> {
                check(shadowPixels() == normalShadow, "ambient darkness changed shadow length without a sector");
                Core.settings.put("drawlight", true);
                Core.settings.put(solarKey, false);
                state.rules.lighting = false;
                shadowLength.setValue(150);
            }
            case 29 -> {
                // The central ray reaches 1.992 tiles across stone at maximum scale.
                shot("shadow-building-long");
                var pixels = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                check(darker(pixels, 64.8f, 64.56f, 66f, 64.70f, true) > 0, "building shadow");
                check(darker(pixels, 62.86f, 64.56f, 62.98f, 64.70f, true) > 0, "diagonal shadow");
                check(darker(pixels, 64.8f, 64.04f, 66f, 64.14f, false) == 0, "beyond the penumbra");
                shadowLength.setValue(100);
                System.out.println("[PASS] Manual length, campaign sunlight and soft building shadows");
            }
        }
    }

    private float previousDepth;

    private arc.struct.FloatSeq waterContacts;

    // The mod lives in the client's classloader. Observe its public frame
    // callback after unit contacts have been submitted, before the GPU pass.
    private void observeWater() {
        try {
            Class<?> api = sub.getClass().getClassLoader().loadClass("detunedstring.graphics.WaterInteraction");
            Events.on(api, water -> waterContacts = Reflect.get(water, "sources"));
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    private void checkContact(float depth, int sign) {
        check(waterContacts != null && waterContacts.size == (sign == 0 ? 0 : 4), "water contact count");
        if (sign == 0) return;
        float along = (waterContacts.get(0) - sub.x) * Mathf.cosDeg(sub.rotation)
            + (waterContacts.get(1) - sub.y) * Mathf.sinDeg(sub.rotation);
        var hull = sub.type.fullIcon;
        float cut = (0.5f - depth) * (hull.height * hull.scl() + 4f);
        float pressure = waterContacts.get(3);
        check(Math.abs(along - (Reflect.<Boolean>invoke(sub, "bowDown") ? cut : -cut)) < 0.1f,
            "pressure detached from submarine waterline");
        check(pressure * sign > 0f, "pressure direction at depth " + depth);
    }

    private void diveShot(String name) {
        ScreenUtils.saveScreenshot(dir.child(name + ".png"), (Core.graphics.getWidth() - 960) / 2,
            (Core.graphics.getHeight() - 540) / 2, 960, 540);
    }

    // The dry orange stripe is visible only on the exposed end at half depth.
    // Sample clear of the waterline, the stance marker and the reflected hull.
    private void checkWaterline(boolean bowExposed) {
        int cx = Core.graphics.getWidth() / 2, cy = Core.graphics.getHeight() / 2;
        for (int side : new int[]{-1, 1}) {
            byte[] pixels = ScreenUtils.getFrameBufferPixels(cx + (side > 0 ? 30 : -83), cy - 69, 53, 138, false);
            int orange = 0;
            for (int i = 0; i < pixels.length; i += 4) {
                int red = pixels[i] & 255;
                if (red > 170 && (pixels[i+1] & 255) < red * 0.76f && (pixels[i+2] & 255) < 100) orange++;
            }
            check((side > 0) == bowExposed ? orange > 100 : orange < 20,
                "waterline at " + (side > 0 ? "bow" : "stern") + " (orange pixels=" + orange + ")");
        }
    }

    // Keep the camera fixed for an uninterrupted five-second dive and ascent.
    // Reversal, pause and weapon warmup probes run after the recording.
    private void diveSequence(int tick) {
        if (tick >= 410) {
            underwater(tick - 410);
            return;
        }
        if (tick == 0) {
            map();
            ui.hudfrag.shown = false;
            Core.settings.put("animatedwater", true);
            renderer.maxZoom = renderer.maxZoomInGame = 20f;
            renderer.setScale(20f);
            renderer.camerascale = renderer.getScale();
            sub = spawn("cyanonorm", own, cx, 38 * 8, 32);
            observeWater();
            previousDepth = 0f;
        }
        Core.camera.position.set(cx, 38 * 8);
        float depth = Reflect.invoke(sub, "diveDepth");
        check(depth >= 0f && depth <= 1f && Math.abs(depth - previousDepth) <= 0.026f,
            "dive depth jumped from " + previousDepth + " to " + depth);
        if (state.isPaused()) check(depth == previousDepth, "dive advanced while paused");
        if (tick >= 76 && tick < 400) {
            if (depth == 1f || depth == 0f) checkContact(depth, 0);
            else if (depth > 0.02f && depth < 0.98f) {
                checkContact(depth, tick < 210 || tick >= 328 && tick <= 358 ? 1 : -1);
            }
        }
        if (Boolean.getBoolean("detuned.recordWater") && tick >= 20 && tick < 320 && tick % 2 == 0) {
            diveShot("dive-animation-%03d".formatted((tick - 20) / 2));
        }
        switch (tick) {
            case 74 -> {
                check(depth == 0f && sub.targetable(enemy), "initial surface");
                diveShot("dive-surface");
                Call.setUnitStance(player, new int[]{sub.id}, dive, true);
            }
            case 101 -> {
                check(Math.abs(depth - 0.5f) < 0.06f && !sub.targetable(enemy), "dive midpoint " + depth);
                diveShot("dive-enter");
                checkWaterline(false);
            }
            case 154 -> {
                check(depth == 1f && !sub.targetable(enemy), "full dive");
                diveShot("dive-deep");
            }
            case 210 -> Call.setUnitStance(player, new int[]{sub.id}, dive, false);
            case 231 -> {
                check(Math.abs(depth - 0.5f) < 0.06f && sub.targetable(enemy), "ascent midpoint " + depth);
                diveShot("dive-rise");
                checkWaterline(true);
            }
            case 291 -> {
                check(depth == 0f && sub.targetable(enemy), "full ascent");
                diveShot("dive-return");
            }
            case 328 -> Call.setUnitStance(player, new int[]{sub.id}, dive, true);
            case 350 -> {
                check(depth > 0.3f && depth < 0.5f, "interrupted dive " + depth);
                state.set(State.paused);
            }
            case 358 -> {
                state.set(State.playing);
                Call.setUnitStance(player, new int[]{sub.id}, dive, false);
            }
            case 364 -> {
                check(depth > 0f && depth < previousDepth && sub.targetable(enemy), "ascent did not reverse the dive");
                diveShot("dive-reverse");
            }
            case 390 -> {
                check(depth == 0f, "interrupted ascent failed to finish");
                Core.settings.put("animatedwater", false);
                state.set(State.paused);
            }
            case 396 -> {
                bare = ScreenUtils.getFrameBufferPixels(560, 320, 160, 160, false);
                for (var mount : sub.mounts) mount.warmup = 1f;
            }
            case 398 -> {
                check(Arrays.equals(bare, ScreenUtils.getFrameBufferPixels(560, 320, 160, 160, false)),
                    "weapon warmup changed the surfaced hull");
                Core.settings.put("animatedwater", true);
                state.set(State.playing);
                System.out.println("[PASS] Dive, ascent, pause, mid-dive reversal and stable surfaced weapon colour");
            }
        }
        previousDepth = depth;
    }

    private boolean sonarRed(byte[] image, int i) {
        return (image[i] & 255) > 180 && (image[i+1] & 255) < 115 && (image[i+2] & 255) < 130;
    }

    // One friendly boat, an unobserved hostile, and a sonar contact. Record
    // two water phases with the boats frozen, then repeat with no liquid pass.
    private void underwater(int tick) {
        Core.camera.position.set(cx, 38 * 8);
        switch (tick) {
            case 0 -> {
                map();
                ui.hudfrag.shown = false;
                Core.settings.put("animatedwater", true);
                renderer.maxZoom = 14f;
                renderer.maxZoomInGame = 14f;
                renderer.setScale(14f);
                renderer.camerascale = renderer.getScale();
                sub = spawn("cyanonorm", own, cx - 28, 38 * 8, 32);
                enemySub = spawn("cyanonorm", enemy, cx, 38 * 8, 32);
                escort = spawn("cyanonorm", enemy, cx + 28, 38 * 8, 32);
                var other = Player.create();
                other.team(enemy);
                Call.setUnitStance(player, new int[]{sub.id}, dive, true);
                Call.setUnitStance(other, new int[]{enemySub.id, escort.id}, dive, true);
            }
            case 8 -> escort.apply(content.statusEffect("detuned-string-echoing"), 150f);
            case 72 -> {
                check(!sub.targetable(enemy) && !enemySub.targetable(own) && escort.targetable(own), "sonar states");
                check(Reflect.<Float>invoke(sub, "diveDepth") == 1f, "sonar capture before full dive");
                state.set(State.paused);
            }
            case 75 -> {
                shot("underwater");
                bare = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                Time.setInternalTime(Time.getInternalTime() + 42);
            }
            case 78 -> {
                shot("underwater-wave");
                cast = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                Core.settings.put("animatedwater", false);
            }
            case 81 -> {
                shot("underwater-still");
                var still = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                int outline = 0, outside = 0, moved = 0, fixed = 0;
                for (int i = 0; i < bare.length; i += 4) {
                    boolean red = sonarRed(bare, i);
                    if (red) {
                        Vec2 p = Core.camera.unproject(i / 4 % 1280 + 0.5f, i / 4 / 1280 + 0.5f);
                        // The full sprite extends past the collision radius and the
                        // native water shader can shift its nose by another unit.
                        if (p.within(escort.x, escort.y, escort.type.fullIcon.height * escort.type.fullIcon.scl() * 0.65f + 1f)) outline++;
                        else outside++;
                    }
                    if (red != sonarRed(cast, i)) moved++;
                    if (sonarRed(still, i)) fixed++;
                }
                System.out.printf("[SONAR] outline=%d outside=%d moved=%d still=%d%n", outline, outside, moved, fixed);
                check(outline > 100 && outside == 0 && moved > 50 && fixed > 100, "submerged sonar contour and refraction");
                Core.settings.put("animatedwater", true);
                System.out.println("[PASS] Submerged hull, red sonar edge and native surface refraction");
                System.exit(0);
            }
        }
    }

    private void checkOutlineReflection() {
        byte[] pixels = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
        check(Arrays.equals(cast, pixels), "outline colour leaked into the underside");
        System.out.println("[PASS] Aircraft underside is independent of outline colour");
    }

    // Compare the same paused frame to the unmodified land shadow. The first
    // wet pixel should still match it, then pick up colour over several pixels.
    private void checkGradient(byte[] dry, String name, float left, float right, float coast) {
        int x0 = Math.round(Core.camera.project(left * 8f, coast * 8f).x);
        int x1 = Math.round(Core.camera.project(right * 8f, coast * 8f).x);
        int y = Math.round(Core.camera.project(left * 8f, coast * 8f).y) - 1;
        int[] change = new int[3];
        for (int row = 0; row < change.length; row++) {
            for (int x = x0; x < x1; x++) {
                int i = ((y - row * 4) * 1280 + x) * 4;
                for (int c = i; c < i + 3; c++) change[row] += Math.abs((dry[c] & 255) - (cast[c] & 255));
            }
            change[row] /= x1 - x0;
        }
        System.out.println("[GRADIENT] " + name + " " + Arrays.toString(change));
        if (name.equals("titanium wall")) {
            // At 5x zoom a 5/32-tile contact reaches six screen pixels.
            check(change[1] > 0 && change[2] == 0, "bank reflection exceeds its contact edge");
        } else {
            check(change[0] <= 3 && change[1] > change[0] + 1 && change[2] > change[1] + 2, "sharp coast on " + name);
        }
    }

    private UiEphemeris sky;
    private Sector ringSector;
    private float oldSolar;
    private final Color oldAmbient = new Color();
    private boolean oldLighting;
    private mindustry.graphics.Shaders.LightShader lightShader;

    // These Eclipse Shoal transits are also projected onto the actual globe by SkyRingUiTest.
    private void transit(boolean primary) {
        try {
            var loader = state.rules.planet.getClass().getClassLoader();
            if (primary) {
                // The scene is paused throughout the paired transit and ambient-light frames.
                sky = new UiEphemeris();
                oldSolar = state.rules.solarMultiplier;
                oldAmbient.set(state.rules.ambientLight);
                oldLighting = state.rules.lighting;
                lightShader = mindustry.graphics.Shaders.light;
                ringSector = state.rules.planet.sectors.get(2);
            }
            double day = (primary ? 91 : 734) / 144d;
            Vec2 pair = new Vec2();
            loader.loadClass("detunedstring.world.planet.SkyRingLayout")
                .getMethod("transmissionAt", Sector.class, double.class, Vec2.class)
                .invoke(null, ringSector, day, pair);
            check(pair.epsilonEquals(primary ? .08f : 1f, primary ? 1f : .08f, .01f), "wrong transit");
            sky.setDay(day);
            System.out.printf("[RING] sector=%d day=%.5f transmission=%s%n", ringSector.id, day, pair);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private void skyFrame(String name, float low, float high, boolean warm) {
        check(mindustry.graphics.Shaders.light == lightShader, "light shader leaked after " + name);
        shot("chorda-" + name);
        byte[] px = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
        float r = channelRatio(px, 64, 60, 0);
        float g = channelRatio(px, 64, 60, 1);
        float b = channelRatio(px, 64, 60, 2);
        System.out.printf("[AMBIENT] %s RGB relative to baseline %.3f %.3f %.3f%n", name, r, g, b);
        check(g >= low && g <= high, "ambient brightness " + name);
        check(warm ? r > b + .03f : b > r + .03f, "ambient temperature " + name);
        check(state.rules.solarMultiplier == oldSolar, "changed solar multiplier");
    }

    private float channelRatio(byte[] pixels, float x, float y, int channel) {
        Vec2 p = Core.camera.project(x * tilesize, y * tilesize);
        int before = 0, after = 0;
        for (int j = -2; j <= 2; j++) for (int i = -5; i <= 5; i++) {
            int n = ((Math.round(p.y) + j) * 1280 + Math.round(p.x) + i) * 4 + channel;
            before += bare[n] & 255;
            after += pixels[n] & 255;
        }
        return (float)after / before;
    }

    private void checkTransit(boolean primary) {
        shot(primary ? "chorda-ring-yaoyang" : "chorda-ring-chaoyang");
        var pixels = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
        float ground = channelRatio(pixels, 64, 60, 1);
        float water = channelRatio(pixels, 59, 45, 1);
        float shade = channelRatio(pixels, 71, 56.25f, 1);
        float warmth = channelRatio(pixels, 64, 60, 0) - channelRatio(pixels, 64, 60, 2);
        System.out.printf("[RING] ground=%.3f water=%.3f shaded=%.3f warmth=%.3f%n", ground, water, shade, warmth);
        check(ground < 0.98f && water < 0.98f, "no eclipse over grass or water");
        check(primary ? warmth < -0.03f : warmth > 0.02f, "wrong star temperature");
        check(shade > ground + 0.015f, "ring darkened the map without reducing the wall's shadow");
        check(state.rules.solarMultiplier == oldSolar && state.rules.ambientLight.equals(oldAmbient),
            "ring mutated gameplay lighting");
        state.rules.sector = null;
    }

    private void lighting(int tick) {
        if (tick > 119) {
            materials(tick - 120);
            return;
        }
        if (tick > 0) check(stock == mindustry.graphics.Shaders.darkness, "stock darkness shader not restored");
        switch (tick) {
            case 0 -> coast();
            case 26 -> state.set(State.paused);
            case 30 -> {
                bare = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                breakwater();
            }
            case 36 -> {
                shot("shadows-only");
                cast = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                int north = darker(cast, 60.65f, 54.55f, 62.28f, 54.94f, false);
                north += darker(cast, 69.6f, 57.55f, 75.4f, 57.94f, false);
                north += darker(cast, 63.6f, 56.55f, 66.4f, 56.94f, false);
                // The neighbouring three-tile turret shades the right end of the row.
                darker(cast, 62.82f, 54.55f, 63.4f, 54.94f, true);
                int east = darker(cast, 69.55f, 52.65f, 69.94f, 53.3f, false);
                east += darker(cast, 66.55f, 53.6f, 66.94f, 56.4f, false);
                int rock = darker(cast, 54.55f, 55.1f, 54.94f, 56.9f, false);
                darker(cast, 50f, 55.1f, 50.4f, 56.9f, true);
                int west = darker(cast, 60.04f, 53.65f, 60.44f, 53.91f, true);
                int south = darker(cast, 60.6f, 53.04f, 62.96f, 53.4f, true);
                int land = darker(cast, 69.55f, 56.07f, 74.45f, 56.44f, true);
                int corner = darker(cast, 74.05f, 54, 74.4f, 56.45f, true);
                System.out.printf("[SUN] chorda=%s north=%d east=%d rock=%d west=%d south=%d land=%d corner=%d%n",
                    chorda, north, east, rock, west, south, land, corner);
                check(north + east + rock == 0, "sunlit edge darkened");
                Core.settings.put(sideKey, false);
            }
            case 39 -> {
                shot("shadows-stock");
                var pixels = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                check(darker(pixels, 60.65f, 54.55f, 62.28f, 54.94f, false) > 40, "native fringe not restored");
                Core.settings.put(sideKey, true);
            }
            case 42 -> {
                check(Arrays.equals(cast, ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false)), "unstable shadow toggle");
                Core.settings.put(key, true);
                var tank = UnitTypes.fortress.spawn(own, 59 * 8, 57 * 8);
                tank.rotation = 200f;
                var guard = UnitTypes.dagger.spawn(own, 56 * 8, 55 * 8);
                guard.rotation = 310f;
                ship = spawn("momentum", own, 65 * 8, 46 * 8, 16);
                escort = UnitTypes.risso.spawn(own, 55 * 8, 47 * 8);
                escort.rotation = 335f;
                Unit border = UnitTypes.dagger.spawn(own, 57 * 8, 51.65f * 8);
                border.rotation = 245f;
                var crossing = UnitTypes.zenith.spawn(own, 53 * 8, 51.25f * 8);
                crossing.rotation = 205f;
                crossing.command().setStance(UnitStance.holdFire);
                plane = UnitTypes.zenith.spawn(own, 74 * 8, 46 * 8);
                plane.rotation = 150f;
                plane.command().setStance(UnitStance.holdFire);
                state.set(State.playing);
            }
            case 65 -> state.set(State.paused);
            case 69 -> {
                shot(chorda ? "chorda-light" : "shore-light");
                cast = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                // Change only the shared Zenith outline for one unrecorded, paused frame.
                planeOutline = plane.type.outlineColor;
                plane.type.outlineColor = Color.magenta;
            }
            case 70 -> {
                plane.type.outlineColor = planeOutline;
                checkOutlineReflection();
                Core.settings.put(sideKey, false);
            }
            case 72 -> {
                shot(chorda ? "chorda-stock" : "shore-stock");
                bare = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                int ground = darker(cast, 57, 55, 60, 58.9f, false);
                int hull = darker(cast, 61, 43, 68, 48.5f, false);
                int air = darker(cast, 70, 43, 76.5f, 48.5f, false);
                // Low-altitude Zenith shifts from vanilla's 1.0x offset to its Layer.flyingUnitLow altitude:
                // verify the old far-SW stock shadow was cleanly erased without adding a stacked contact shadow.
                Vec2 alo = Core.camera.project(70f * 8f, 43f * 8f).cpy();
                Vec2 ahi = Core.camera.project(76.5f * 8f, 48.5f * 8f);
                int airErased = 0, airStacked = 0;
                for (int y = Mathf.ceil(alo.y); y < (int)ahi.y; y++) for (int x = Mathf.ceil(alo.x); x < (int)ahi.x; x++) {
                    int idx = (y * 1280 + x) * 4;
                    int delta = 0;
                    for (int c = 0; c < 3; c++) delta += (bare[idx + c] & 255) - (cast[idx + c] & 255);
                    if (delta < -6) airErased++;
                    if (delta > 20) airStacked++;
                }
                System.out.printf("[SUN] ground=%d ship=%d aircraft=%d erased=%d stacked=%d%n",
                    ground, hull, air, airErased, airStacked);
                check(ground > 100 && hull > 100 && air > 100 && airErased > 100 && airStacked == 0,
                    "wrong unit shadow coverage");
                System.out.println("[PASS] Directional shadows, native fringe removal, shoreline, inner corners and toggle recovery");
                // At 5x zoom the default 65% reach (0.1625 tiles) leaves a sub-pixel window past sand's
                // 0.125-tile edge stencil on calm water; verify the diagonal ray geometry at 100% reach.
                Core.settings.put("detuned-string-building-reflection-length", 100);
            }
            case 73 -> {
                bare = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                world.tile(69, 53).setBlock(Blocks.thoriumWall, own);
            }
            case 74 -> {
                var changed = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                int diagonal = 0;
                for (int i = 0; i < changed.length; i += 4) {
                    if (bare[i] == changed[i] && bare[i+1] == changed[i+1] && bare[i+2] == changed[i+2]) continue;
                    Vec2 p = Core.camera.unproject(i / 4 % 1280 + 0.5f, i / 4 / 1280 + 0.5f);
                    if (p.x >= 68 * 8 && p.x < 68.5f * 8 && p.y >= 52 * 8 && p.y < 52.5f * 8) diagonal++;
                }
                System.out.printf("[DIAGONAL] upper wall=%d%n", diagonal);
                check(!world.tile(68, 53).floor().isLiquid && world.tile(68, 52).floor().isLiquid && diagonal > 0 && diagonal <= 25,
                    "missing or extended diagonal contact reflection");
                Core.settings.put("detuned-string-building-reflection-length", 65);
                world.tile(69, 53).setBlock(Blocks.titaniumWall, own);
                Core.settings.put(sideKey, true);
                Core.settings.put(key, false);
            }
            case 77 -> {
                shot(chorda ? "chorda-dry" : "shore-dry");
                int wall = 0, hull = 0, air = 0, land = 0;
                int crossing = 0, naval = 0, mech = 0;
                byte[] dry = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                checkGradient(dry, "Zenith", 50.5f, 51.875f, 49.5f);
                checkGradient(dry, "titanium wall", 60.95f, 62.375f, 53.5f);
                for (int i = 0; i < dry.length; i += 4) {
                    if (dry[i] == cast[i] && dry[i + 1] == cast[i + 1] && dry[i + 2] == cast[i + 2]) continue;
                    Vec2 p = Core.camera.unproject(i / 4 % 1280 + 0.5f, i / 4 / 1280 + 0.5f);
                    if (!world.tileWorld(p.x, p.y).floor().isLiquid) land++;
                    else if (p.x < 53 * 8 && p.y > 48 * 8) crossing++;
                    else if (p.x >= 53 * 8 && p.x < 56.5f * 8 && p.y < 48 * 8) naval++;
                    else if (p.x >= 56 * 8 && p.x < 58 * 8 && p.y > 50 * 8) mech++;
                    else if (p.y > 51 * 8 && p.x >= 58 * 8 && p.x < 64 * 8) wall++;
                    else if (p.y < 49 * 8 && p.x > 70 * 8) air++;
                    else if (p.y < 49 * 8 && p.x > 60 * 8 && p.x < 69 * 8) hull++;
                }
                System.out.printf("[EDGES] wall=%d ship=%d aircraft=%d land=%d%n", wall, hull, air, land);
                System.out.printf("[VANILLA] shore=%d risso=%d dagger=%d%n", crossing, naval, mech);
                check(crossing > 100 && naval > 50 && mech > 20, "missing vanilla silhouette");
                check(wall > 120 && hull > 120 && air > 60 && land == 0, "reflection coverage");
                System.out.println("[PASS] Shoreline edges and unit hulls clipped to water");
                // No lighting pack is installed. Default to the real binary
                // ephemeris on Chorda, including with reflections turned off.
                bare = dry;
                state.rules.planet = content.planet("detuned-string-chorda");
                check(state.rules.planet != null, "missing binary planet");
            }
            case 80 -> {
                shot("chorda-twin-dry");
                cast = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                check(!Arrays.equals(bare, cast), "Chorda did not enable binary lighting");
                Core.settings.put(key, true);
            }
            case 83 -> {
                shot("chorda-twin");
                var wet = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                int water = 0, land = 0;
                for (int i = 0; i < wet.length; i += 4) {
                    if (wet[i] == cast[i] && wet[i + 1] == cast[i + 1] && wet[i + 2] == cast[i + 2]) continue;
                    Vec2 p = Core.camera.unproject(i / 4 % 1280 + 0.5f, i / 4 / 1280 + 0.5f);
                    if (world.tileWorld(p.x, p.y).floor().isLiquid) water++;
                    else land++;
                }
                System.out.printf("[TWIN] reflected water=%d land=%d%n", water, land);
                check(water > 100 && land == 0, "Chorda shadow changed on land with reflections");
                Core.settings.put(sideKey, false);
            }
            case 85 -> {
                shot("chorda-twin-stock");
                Core.settings.put(sideKey, true);
                transit(true);
            }
            case 87, 91 -> {
                bare = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                state.rules.sector = ringSector;
            }
            case 89 -> {
                checkTransit(true);
                transit(false);
            }
            case 93 -> checkTransit(false);
            case 95 -> {
                var pixels = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                check(Math.abs(channelRatio(pixels, 64, 60, 1) - 1f) < 0.01f, "ring persisted without a sector");
                System.out.println("[PASS] Independent ring transits, surface tint, shadow contrast and sector exit");
                state.rules.sector = ringSector;
                sky.setDay(.74);
            }
            case 97 -> {
                shot("chorda-noon");
                bare = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                sky.setDay(.47);
            }
            case 99 -> {
                skyFrame("twilight", .68f, .99f, true);
                sky.setDay(0d);
            }
            case 101 -> {
                skyFrame("night", .45f, .74f, false);
                state.rules.lighting = true;
                state.rules.ambientLight.set(.01f, .01f, .04f, .65f);
                state.rules.sector = null;
            }
            case 103 -> {
                check(renderer.lights.enabled(), "native light pass unavailable");
                bare = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                state.rules.sector = ringSector;
            }
            case 105 -> {
                skyFrame("native-night", .95f, 1.30f, false);
                check(state.rules.ambientLight.a == .65f, "overwrote campaign ambient alpha");
                state.rules.ambientLight.set(.07f, .10f, .16f, .78f);
            }
            case 107 -> {
                bare = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                check(state.rules.ambientLight.a == .78f, "overwrote ruins lighting");
                state.rules.ambientLight.a = .11f;
            }
            case 109 -> {
                var pixels = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                check(channelRatio(pixels, 64, 60, 1) > 1.4f && state.rules.ambientLight.a == .11f,
                    "ignored scripted restoration");
                state.rules.ambientLight.set(oldAmbient);
                state.rules.lighting = oldLighting;
                state.rules.sector = null;
            }
            case 111 -> {
                check(mindustry.graphics.Shaders.light == lightShader, "leaked ambient shader");
                sky.setDay(91 / 144d);
                Core.settings.put("detuned-string-sky-light", false);
            }
            case 113 -> {
                bare = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                state.rules.sector = ringSector;
            }
            case 115 -> {
                byte[] px = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                check(Math.abs(channelRatio(px, 64, 60, 1) - 1f) < .01f, "environment toggle left a tint");
                check(channelRatio(px, 71, 56.25f, 1) > 1.04f, "environment toggle disabled eclipse shadows");
                Core.settings.put(sideKey, false);
                Core.settings.put("detuned-string-sky-light", true);
            }
            case 117 -> {
                skyFrame("ambient-only", .60f, .85f, false);
                Core.settings.put(sideKey, true);
                state.rules.sector = null;
            }
            case 119 -> {
                sky.restore();
                Core.settings.put(key, false);
                state.rules.planet = Planets.serpulo;
                System.out.println("[PASS] Binary noon, twilight, night, native light mask, scripted restoration and independent switches");
            }
        }
    }

    private void maneuver(int t) {
        if (t > 1060) {
            lighting(t - 1061);
            return;
        }
        if (t == 0) {
            map();
            Core.settings.put("animatedwater", true);
            ui.hudfrag.shown = false;
            ship = spawn("momentum", own, cx - 145, cy - 7, -17);
        }
        Core.camera.position.set(cx, cy);
        if (!player.dead()) player.unit().set(150, 650);
        if (t == 95) {
            plane = UnitTypes.zenith.spawn(own, cx - 174, cy + 23);
            plane.command().setStance(UnitStance.holdFire);
        }
        if (t >= 95 && t < 195) {
            plane.rotation = -6f;
            plane.vel.trns(-6, 1.02f);
        }
        if (t == 195) plane.kill();
        if (t >= 195 && plane.isAdded()) plane.elevation = Math.min(plane.elevation, 0.035f);
        if (t < 251) {
            float p = Mathf.clamp((t - 68f) / 129f);
            ship.rotation = -17f + 41f * p * p * (3f - 2f * p);
            ship.vel.trns(ship.rotation, 0.86f);
        }
        if (t == 251) ship.kill();
        switch (t) {
            case 184 -> shot("turn");
            case 232 -> shot("crash");
            case 302 -> shot("wave");
            case 428 -> shot("sinking");
            case 468 -> shot("ripple");
            case 484 -> shot("ring");
            case 584 -> shot("calm");
            case 600 -> {
                check(!ship.isAdded() && !plane.isAdded(), "still present");
                System.out.println("[PASS] Moving hull, aircraft impact and sinking");
                map();
                ui.hudfrag.shown = false;
                for (int x = 44; x <= 84; x++) for (int y = 38; y <= 56; y++) {
                    if (y < shore(x) - 3) world.tile(x, y).setFloor(Blocks.deepTaintedWater.asFloor());
                }
                ship = spawn("momentum", own, cx - 78, cy - 22, 0);
                escort = UnitTypes.risso.spawn(own, cx - 70, cy + 2);
                escort.command().setStance(UnitStance.holdFire);
            }
            case 728 -> {
                check(ship.floorOn() == Blocks.deepTaintedWater && escort.floorOn() == Blocks.deepTaintedWater
                    && !ship.tileOn().getFloorColor().equals(Blocks.deepwater.mapColor), "wrong local palette");
                shot("tainted");
            }
            case 740 -> ship.kill();
            case 960 -> shot("tainted-ripple");
            case 1060 -> {
                check(!ship.isAdded() && escort.isValid(), "tainted-water wreck");
                shot("tainted-calm");
                System.out.println("[PASS] Tainted water, curved wakes and wave cleanup");
            }
        }
        if (t >= 600 && t < 740) {
            ship.vel.trns(0, 0.86f);
            escort.vel.trns(0, 0.79f);
        }
        if (Boolean.getBoolean("detuned.recordWater") && t % 2 == 0 && t >= 60 && t < 600) {
            shot("turn-%03d".formatted((t - 60) / 2));
        }
    }

    @Override
    public void update() {
        try {
            long begin = System.nanoTime();
            double interval = (begin - lastFrame) / 1e6;
            lastFrame = begin;
            super.update();
            if (!clientLoaded) return;
            frame++;
            if (frame >= 8 && frame < 22 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (frame >= 9) Core.camera.position.set(cx, frame >= 520 && frame < 865 ? 284 : cy);
            if (frame >= 9 && !player.dead()) player.unit().set(150, 650);
            if (diveOnly) {
                if (frame >= 24) diveSequence(frame - 24);
                return;
            }
            switch (frame) {
                case 8 -> map();
                case 24 -> ui.settings.show();
                case 49 -> {
                    var cat = ui.settings.getCategories().find(c -> c.name.equals("光影"));
                    check(cat != null && cat.table.getSettings().contains(s -> s.name.equals(key))
                        && cat.table.getSettings().contains(s -> s.name.equals(sideKey))
                        && cat.table.getSettings().contains(s -> s.name.equals(lengthKey))
                        && cat.table.getSettings().contains(s -> s.name.equals(solarKey))
                        && !cat.table.getSettings().contains(s -> s.name.equals("detuned-string-binary-sun")), "settings category");
                    options = cat.table;
                    shadowLength = options.find(e -> e instanceof Slider slider && slider.getMinValue() == 50);
                    solarToggle = option(solarKey);
                    check(shadowLength != null && shadowLength.getMinValue() == 50 && shadowLength.getMaxValue() == 150
                        && shadowLength.getStepSize() == 5 && Integer.valueOf(100).equals(Core.settings.getDefault(lengthKey))
                        && Boolean.TRUE.equals(Core.settings.getDefault(solarKey)), "shadow controls and defaults");
                    shadowLength.setValue(100);
                    Core.settings.put(solarKey, false);
                    toggle = option(key);
                    Table menu = Reflect.get(ui.settings, "menu");
                    click(menu.find(e -> e instanceof TextButton b && b.getText().toString().equals("光影")));
                }
                case 52 -> {
                    shot("lighting");
                    click(options.find(water + "light"));
                }
                case 53 -> {
                    for (var name : new String[]{"spread", "dispersion", "turbulence"}) {
                        check(Core.settings.getInt(water + name) == 0, "light preset " + name);
                    }
                    click(options.find(water + "off"));
                }
                case 54 -> {
                    check(!Core.settings.getBool(water + "enabled") && Core.settings.getBool(key), "vanilla preset");
                    click(options.find(water + "balanced"));
                }
                case 56 -> {
                    check(Core.settings.getBool(water + "enabled") && Core.settings.getInt(water + "spread") == 100,
                        "balanced preset");
                    click(options.find(water + "reflections"));
                }
                case 58 -> {
                    shot("lighting-reflections");
                    click(toggle);
                }
                case 59 -> {
                    check(!Core.settings.getBool(key) && Core.settings.getBool("detuned-string-ice-reflections"),
                        "independent water and ice reflections");
                    Core.settings.manualSave();
                    Core.settings.load();
                    check(!Core.settings.getBool(key), "setting persistence");
                    click(toggle);
                }
                case 60 -> click(options.find(water + "reflections"));
                case 62 -> {
                    shadowLength.setValue(117);
                    click(solarToggle);
                    check(Core.settings.getInt(lengthKey) == 115 && Core.settings.getBool(solarKey), "shadow controls");
                }
                case 64 -> {
                    shadowLength.setValue(100);
                    click(solarToggle);
                    check(!Core.settings.getBool(solarKey), "solar toggle off");
                }
                case 67 -> {
                    check(Core.settings.getBool(key), "reflection toggle on");
                    ui.settings.hide(null);
                    state.set(State.playing);
                    sub = spawn("cyanonorm", own, cx - 40, cy - 12, 22);
                    control.input.commandMode = true;
                    control.input.selectedUnits.add(sub);
                    Events.fire(EventType.Trigger.unitCommandChange);
                }
                case 82 -> {
                    shot("sub-controls");
                    click(diveButton());
                }
                case 88 -> {
                    shot("dive");
                    check(diveButton().isChecked() && !sub.targetable(enemy), "RTS dive click "
                        + diveButton().isChecked() + "/" + sub.command().hasStance(dive) + "/"
                        + sub.abilities[0].data + " on " + sub.floorOn() + " " + state.getState()
                        + " " + player.team() + "/" + sub.team + " " + sub.type.allowStance(sub, dive));
                    click(diveButton());
                }
                case 94 -> {
                    check(!diveButton().isChecked() && sub.targetable(enemy), "RTS resurfacing");
                    control.input.selectedUnits.clear();
                    control.input.commandMode = false;
                    ui.hudfrag.shown = false;
                    ship = spawn("momentum", own, cx + 12f, cy - 27f, 24f);
                    ship.apply(mindustry.content.StatusEffects.disarmed, 180);
                    skim = spawn("skim", enemy, cx + 96, cy + 12, 153);
                    plane = UnitTypes.zenith.spawn(own, cx - 84f, cy + 2f);
                    plane.rotation = 20f;
                    plane.command().setStance(UnitStance.holdFire);
                    Unit guard = UnitTypes.dagger.spawn(own, 52 * 8, shore(52) * 8);
                    guard.command().setStance(UnitStance.holdFire);
                    guard.rotation = 225;
                    enemySub = spawn("cyanonorm", enemy, cx + 95, cy - 47, 147);
                    var other = Player.create();
                    other.team(enemy);
                    Call.setUnitStance(other, new int[]{enemySub.id}, dive, true);
                    Call.setUnitStance(player, new int[]{sub.id}, dive, true);
                }
                case 124 -> {
                    check(!skim.targetable(own) && !enemySub.targetable(own) && enemySub.inFogTo(own), "covert silhouettes");
                    state.set(State.paused);
                }
                case 129 -> {
                    shot("inlet-on");
                    withReflections = ScreenUtils.getFrameBufferPixels(0, 0, 1280, 800, false);
                    Core.settings.put(key, false);
                }
                case 132 -> {
                    shot("inlet-off");
                    comparison();
                    Core.settings.put(key, true);
                    state.set(State.playing);
                    scout = UnitTypes.flare.spawn(own, skim.x + 55, skim.y);
                    scout.command().setStance(UnitStance.holdFire);
                    enemySub.apply(content.statusEffect("detuned-string-echoing"), 45f);
                }
                case 149 -> {
                    check(skim.targetable(own) && !skim.targetable(Team.green) && enemySub.targetable(own), "patrol and sonar reveal");
                    shot("detected");
                    scout.remove();
                }
                case 164 -> {
                    ship.kill();
                    plane.kill();
                }
                case 181 -> shot("impact");
                case 340 -> shot("submerging");
                case 395 -> shot("sink");
                case 505 -> {
                    check(!Groups.unit.contains(u -> u.type.name.endsWith("-sinking") || u.type.name.endsWith("skim-echo")),
                        "visual proxies");
                    shot("after");
                }
                case 520 -> fleet();
                case 578 -> shot("fleet");
                case 865 -> {
                    report("off", off);
                    report("on", on);
                }
            }
            if (frame >= 865 && stats == 0) {
                sortie(frame - 865);
                if (Boolean.getBoolean("detuned.recordWater") && frame >= 869 && frame % 2 == 1) {
                    shot("sortie-%03d".formatted((frame - 869) / 2));
                }
            }
            if (stats > 0 && frame <= stats + 120) radarPages(frame - stats);
            if (stats > 0 && frame >= stats + 120 && frame <= stats + 266) radarPass(frame - stats - 120);
            if (stats > 0 && frame >= stats + 267) maneuver(frame - stats - 267);
            if (frame >= 95 && frame < 505 && !state.isPaused()) {
                if (frame < 195) sub.vel.trns(12f + 13f * Mathf.sin(frame * 0.05f), 0.34f);
                if (frame == 260) sub.command().commandPosition(new Vec2(cx - 70, cy - 44));
                if (frame < 164) {
                    ship.rotation = 16f + 0.4f * (frame - 100);
                    ship.vel.trns(ship.rotation, 0.66f);
                }
                if (frame >= 164 && plane.isAdded()) plane.elevation = Math.min(plane.elevation, 0.04f);
                if (frame < 174) enemySub.vel.trns(147f, 0.3f);
            }
            if (Boolean.getBoolean("detuned.recordWater") && frame >= 96 && frame <= 504 && frame % 2 == 0) {
                shot("water-%03d".formatted((frame - 96) / 2));
            }
            if (frame >= 520 && frame < 861) {
                Groups.unit.each(u -> {
                    if (u.type.naval) u.vel.set(0.34f, 0f);
                });
            }
            if (frame >= 581 && frame < 861) {
                int sample = frame - 581, pass = sample / 70, i = sample % 70;
                boolean enabled = pass == 1 || pass == 2;
                if (i == 0) Core.settings.put(key, enabled);
                if (i >= 10) (enabled ? on : off)[(pass == 2 || pass == 3 ? 60 : 0) + i - 10] = interval;
            }
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
