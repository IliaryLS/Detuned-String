package detunedstring;

import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.scene.ui.layout.Table;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.type.Liquid;
import mindustry.ui.Styles;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.OreBlock;
import mindustry.world.blocks.power.ConsumeGenerator;
import mindustry.world.draw.DrawMulti;
import mindustry.world.draw.DrawRegion;

import static mindustry.Vars.*;

/** A small coastal test map, drawn by the normal desktop world renderer and content database. */
public class MarineContentUiTest extends ClientLauncher {
    private static final String prefix = "detuned-string-";
    private static Fi dir;
    private int frame;
    private Building running, stopped;
    private Liquid steam;
    private Unit gold, red;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1120;
        cfg.height = 720;
        new SdlApplication(new MarineContentUiTest(), cfg);
    }

    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    private void start() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Coast"));
        state.rules = new Rules();
        state.rules.canGameOver = state.rules.waves = state.rules.pvpAutoPause = false;
        steam = content.liquid(prefix + "steam-water");
        String base = prefix + "turbofan-generator";
        var turbine = (ConsumeGenerator)content.block(base);
        check(turbine.localizedName.equals(Core.bundle.get("block." + base + ".name"))
            && Blocks.steamGenerator.localizedName.equals(Core.bundle.get("block.steam-generator.name"))
            && Blocks.steamGenerator.fullIcon != turbine.fullIcon, "distinct turbine and turbofan names and icons");
        check(turbine.fullIcon.found() && turbine.uiIcon == Core.atlas.find(base + "-full")
            && turbine.getGeneratedIcons()[0] == turbine.uiIcon, "turbine UI and plan icons");
        var layers = ((DrawMulti)turbine.drawer).drawers;
        String[] suffix = {"-bottom", "-rotation", "", "-top"};
        check(layers.length == suffix.length, "old turbine layers");
        for (int i = 0; i < layers.length; i++) {
            var layer = (DrawRegion)layers[i];
            check(layer.region.found() && layer.region == Core.atlas.find(base + suffix[i])
                && (layer.rotateSpeed != 0) == (i == 1), "turbine layer " + i);
        }
        world.loadGenerator(64, 64, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                var floor = y < 30 ? Blocks.deepwater : y < 32 ? Blocks.water : Blocks.basalt;
                if (y >= 32 && y <= 35 && x >= 26 && x <= 36) floor = Blocks.darkPanel1;
                tiles.set(x, y, new Tile(x, y, floor, Blocks.air, Blocks.air));
            }
            tiles.getn(8, 40).setBlock(Blocks.coreShard, Team.sharded);
            for (int i = 0; i < 2; i++) {
                var ore = (OreBlock)content.block(prefix + (i == 0 ? "ore-chromium" : "ore-yttrium"));
                check(ore.variantRegions.length == 3 && ore.fullIcon.found(), "ore icon " + ore.name);
                for (int n = 0; n < 3; n++) {
                    check(ore.variantRegions[n].found() && ore.variantRegions[n] == Core.atlas.find(ore.name + (n + 1)),
                        "missing ore variant " + ore.name + (n + 1));
                    for (int y = 33; y <= 35; y++) tiles.getn((i == 0 ? 22 : 38) + n, y).setOverlay(ore);
                }
            }
            tiles.getn(27, 33).setBlock(turbine, Team.sharded);
            tiles.getn(30, 33).setBlock(Blocks.steamGenerator, Team.sharded);
            tiles.getn(34, 33).setBlock(turbine, Team.sharded);
            tiles.getn(30, 29).setBlock(content.block(prefix + "core-marine"), Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        stopped = world.build(27, 33);
        running = world.build(34, 33);
        var vessel = content.unit(prefix + "marine-mcv");
        check(vessel.naval && vessel.region.found() && vessel.cellRegion.found() && vessel.fullIcon.found()
            && Core.atlas.has(vessel.name + "-team"), "missing naval MCV art");
        gold = vessel.spawn(Team.sharded, 25 * tilesize, 29 * tilesize);
        red = vessel.spawn(Team.crux, 36 * tilesize, 29 * tilesize);
        Time.setDeltaProvider(() -> 1f);
        Core.settings.put("detach-camera", true);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("fpscap", 0);
        ui.hudfrag.shown = false;
        renderer.maxZoomInGame = 10f;
        renderer.setScale(7f);
        renderer.camerascale = 7f;
        var bar = new Table();
        bar.setFillParent(true);
        bar.top().marginTop(12f);
        bar.table(Styles.black6, items -> {
            for (var id : new String[]{"chromium", "yttrium", "uranium", "iodine", "yttria-ceramic", "tiwu-alloy"}) {
                var item = content.item(prefix + id);
                check(item.fullIcon.found() && item.uiIcon.found() && !item.localizedName.contains(prefix), "material " + id);
                items.table(entry -> {
                    entry.image(item.uiIcon).size(48f).row();
                    entry.add(item.localizedName).padTop(4f);
                }).width(150f).pad(8f);
            }
        });
        Core.scene.add(bar);
    }

    @Override
    public void update() {
        try {
            super.update();
            if (!clientLoaded || ++frame < 8) return;
            if (frame == 8) start();
            if (frame < 24 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (!player.dead()) player.unit().set(frame >= 101 && frame < 113 ? 21f * tilesize : 64f,
                frame >= 101 && frame < 113 ? 34f * tilesize : 320f);
            Core.camera.position.set(31f * tilesize, 32f * tilesize);
            running.liquids.set(steam, running.block.liquidCapacity);
            gold.rotation = 38f;
            red.rotation = 142f;
            if (frame == 100) {
                check(gold.isValid() && red.isValid() && running.getPowerProduction() > 5f
                    && running.totalProgress() > 0f && stopped.totalProgress() == 0f, "ship or generator simulation");
                var unknown = content.block(prefix + "unsurveyed-ore");
                check(world.tile(22, 34).overlay() == unknown && world.tile(38, 34).overlay() == unknown
                    && unknown.fullIcon.found() && unknown.variantRegions[2].found()
                    && unknown.variantRegions[0].texture == Core.atlas.find("grass1").texture, "unknown deposit sprites");
                ScreenUtils.saveScreenshot(dir.child("coast.png"));
                System.out.println("[PASS] Native material icons, unknown deposits, turbofan rotors and two MCV teams");
                if (player.dead()) player.unit(mindustry.content.UnitTypes.alpha.spawn(Team.sharded, 64f, 320f));
            } else if (frame == 112) {
                ScreenUtils.saveScreenshot(dir.child("rotor.png"));
            } else if (frame == 125) {
                check(world.tile(24, 35).drop() == content.item(prefix + "chromium")
                    && world.tile(38, 34).overlay() == content.block(prefix + "unsurveyed-ore"), "player deposit reveal");
                ScreenUtils.saveScreenshot(dir.child("survey.png"));
                System.out.println("[PASS] Nearby vein visible after flying away, distant deposit still anonymous");
                ui.content.show(running.block);
            } else if (frame == 160) {
                ScreenUtils.saveScreenshot(dir.child("turbofan.png"));
                ui.content.hide(null);
                ui.content.show(gold.type);
            } else if (frame == 210) {
                ScreenUtils.saveScreenshot(dir.child("marine-mcv.png"));
                System.out.println("[PASS] Turbofan and marine MCV database entries");
                System.exit(0);
            }
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
