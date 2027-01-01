package detunedstring;

import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Color;
import arc.math.geom.Geometry;
import arc.math.geom.Vec2;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.Label;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.content.Weathers;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.WeatherState;
import mindustry.logic.LAccess;
import mindustry.type.Liquid;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.heat.HeatBlock;
import mindustry.world.blocks.production.HeatCrafter.HeatCrafterBuild;
import mindustry.world.meta.Attribute;

import static mindustry.Vars.*;

/** Side-by-side exchanger cycle recorded from the actual desktop renderer. */
public class HeatUiTest extends ClientLauncher {
    private static final String prefix = "detuned-string-";
    private static Fi dir;
    private final Building[] heaters = new Building[4];
    private HeatCrafterBuild normal, infinite;
    private Liquid steam;
    private int frame, broken;
    private float leftHp, rightHp;
    private final Building[] consumers = new Building[3], sources = new Building[3];
    private final float[] rated = {44.8f, 4f, 20f}, cooled = new float[3];
    private record WeatherCase(String id, float heat) {}
    private static final WeatherCase[] weatherCases = {
        new WeatherCase("rain", -0.25f),
        new WeatherCase("snowing", -0.5f),
        new WeatherCase("sandstorm", 0.25f),
        new WeatherCase(prefix + "nuclear-winter", 0.5f)
    };
    private WeatherState storm;
    private float previousOpacity;
    private final float[] previousHp = new float[3];
    private static final int[] geothermalHeat = {5, 20, 30};

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 800;
        new SdlApplication(new HeatUiTest(), cfg);
    }

    private void check(boolean ok, String why) {
        if (!ok) throw new AssertionError("frame " + frame + " " + why);
    }

    private void start() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Heat exchange"));
        state.rules = new Rules();
        state.rules.canGameOver = state.rules.waves = state.rules.pvpAutoPause = false;
        steam = content.liquid(prefix + "steam-water");
        world.loadGenerator(64, 64, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                boolean pad = y >= 31 && y <= 34 && ((x >= 27 && x <= 30) || (x >= 33 && x <= 36));
                if (y >= 13 && y <= 16 && x >= 25 && x <= 38 && x % 5 < 4) pad = true;
                var floor = pad ? Blocks.darkPanel1 : Blocks.basalt;
                tiles.set(x, y, new Tile(x, y, floor, Blocks.air, Blocks.air));
            }
            tiles.getn(8, 8).setBlock(Blocks.coreShard, Team.sharded);
            for (int i = 0; i < 4; i++) {
                tiles.getn(i < 2 ? 27 : 36, 32 + i % 2).setBlock(
                    content.block(prefix + "infinite-heat-releaser"), Team.sharded, i < 2 ? 0 : 2);
            }
            tiles.getn(28, 32).setBlock(content.block(prefix + "heat-exchanger"), Team.sharded);
            tiles.getn(34, 32).setBlock(content.block(prefix + "infinite-heat-exchanger"), Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        normal = (HeatCrafterBuild)world.build(28, 32);
        infinite = (HeatCrafterBuild)world.build(34, 32);
        for (int i = 0; i < heaters.length; i++) heaters[i] = world.build(i < 2 ? 27 : 36, 32 + i % 2);
        setHeat(32f, 400f);
        Time.setDeltaProvider(() -> 1f);
        Core.settings.put("detach-camera", true);
        Core.settings.put("screenshake", 0);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("fpscap", 0);
        ui.hudfrag.shown = false;
        renderer.maxZoomInGame = 10f;
        renderer.setScale(9f);
        renderer.camerascale = 9f;
    }

    private void setHeat(float left, float right) {
        for (int i = 0; i < heaters.length; i++) {
            heaters[i].control(LAccess.config, (i < 2 ? left : right) / 2f, 0, 0, 0);
        }
    }

    // Model input and drain pipes without covering the heat strips on the buildings.
    private void circulate(HeatCrafterBuild exchanger) {
        if (exchanger.dead) return;
        exchanger.liquids.set(Liquids.water, exchanger.block.liquidCapacity * 0.85f);
        exchanger.liquids.set(steam, exchanger.block.liquidCapacity * 0.45f);
    }

    private void shot(String name) {
        ScreenUtils.saveScreenshot(dir.child(name + ".png"), (Core.graphics.getWidth() - 640) / 2,
            (Core.graphics.getHeight() - 288) / 2, 640, 288);
    }

    private void stats(String name, boolean expected, boolean exchanger) {
        ScrollPane pane = ui.content.cont.find(e -> e instanceof ScrollPane);
        check(pane != null, "missing database panel");
        Label threshold = pane.find(e -> e instanceof Label label && label.getText().toString().contains("熔毁热值"));
        if (threshold != null) {
            Vec2 pos = threshold.localToAscendantCoordinates(pane.getWidget(), new Vec2());
            pane.scrollTo(pos.x, pos.y, threshold.getWidth(), threshold.getHeight(), false, true);
            pane.updateVisualScroll();
        }
        if (name != null) {
            check((threshold != null) == expected, "incorrect meltdown threshold visibility for " + name);
            if (exchanger) check(pane.find(e -> e instanceof Label label && label.getText().toString().contains("最大效率")) == null,
                "unexpected maximum efficiency");
            ScreenUtils.saveScreenshot(dir.child(name + ".png"));
            ui.content.hide(null);
        }
    }

    private void setupConsumers() {
        String[] names = {"doralian-melter", "stirling-generator", "annealing"};
        for (int i = 0; i < names.length; i++) {
            int x = 26 + 5 * i;
            world.tile(x, 13).setBlock(content.block(prefix + "infinite-heat-releaser"), Team.sharded, 1);
            world.tile(x, 14).setBlock(content.block(prefix + names[i]), Team.sharded);
            sources[i] = world.build(x, 13);
            consumers[i] = world.build(x, 14);
        }
        driveConsumers(1f);
    }

    private void driveConsumers(float fraction) {
        for (int i = 0; i < sources.length; i++) {
            sources[i].control(LAccess.config, rated[i] * fraction, 0, 0, 0);
        }
    }

    private void groupShot(String name) {
        ScreenUtils.saveScreenshot(dir.child(name + ".png"), (Core.graphics.getWidth() - 768) / 2,
            (Core.graphics.getHeight() - 288) / 2, 768, 288);
    }

    private void consumerCycle(int t) {
        if (t == 0) setupConsumers();
        Core.camera.position.set(31.5f * tilesize, 14.5f * tilesize);
        for (Building source : sources) {
            source.liquids.set(steam, source.block.liquidCapacity);
            source.liquids.set(Liquids.water, 0f);
        }
        consumers[0].items.set(content.item(prefix + "doralia"), 3);
        consumers[0].items.set(content.item(prefix + "einsteinium"), 1);
        consumers[0].liquids.set(content.liquid(prefix + "liquid-doralian"), 5f);
        consumers[1].liquids.set(Liquids.cryofluid, consumers[1].block.liquidCapacity);
        if (Boolean.getBoolean("detuned.recordHeat") && t >= 30 && t < 510 && t % 3 == 0) {
            groupShot("heat-consumers-%03d".formatted((t - 30) / 3));
        }
        switch (t) {
            case 60 -> {
                for (Building b : consumers) check(!b.damaged(), "damaged at threshold " + b.block.name);
                groupShot("heat-consumers-rated");
                driveConsumers(1.01f);
            }
            case 120 -> {
                for (Building b : consumers) check(b.damaged(), "no damage at 101% " + b.block.name);
                groupShot("heat-consumers-onset");
                driveConsumers(5f);
            }
            case 420 -> {
                for (Building b : consumers) check(b.healthf() < 0.45f && b.healthf() > 0.35f,
                    "expected six tenths damage on " + b.block.name);
                groupShot("heat-consumers-overload");
                driveConsumers(1f);
            }
            case 435 -> {
                for (int i = 0; i < consumers.length; i++) cooled[i] = consumers[i].health;
            }
            case 505 -> {
                for (int i = 0; i < consumers.length; i++) {
                    Building b = consumers[i];
                    check(b.isValid() && cooled[i] == b.health, "still overheating " + b.block.name);
                }
                groupShot("heat-consumers-cooled");
                System.out.println("[PASS] Crafter, reactor and turret survive heating and stop taking damage at rated heat");
            }
        }
        if (t >= 510) {
            int page = (t - 510) / 24;
            if (page >= 6) {
                weatherCycle(t - 510 - 6 * 24);
                return;
            }
            Block block = switch (page) {
                case 3 -> Blocks.surgeCrucible;
                case 4 -> Blocks.heatRedirector;
                case 5 -> content.block(prefix + "phonon-transmitter");
                default -> consumers[page].block;
            };
            switch ((t - 510) % 24) {
                case 0 -> ui.content.show(block);
                case 12 -> stats(null, page < 4, false);
                case 20 -> stats("heat-" + block.name + "-stats", page < 4, false);
            }
        }
    }

    /** Check real weather aggregation before, during and after a storm with a nonzero map baseline. */
    private void weatherCycle(int t) {
        if (t == 0) {
            System.out.println("[PASS] Meltdown stat on mod and vanilla heat users, omitted on conduits");
            state.rules.attributes.set(Attribute.heat, 0.75f);
            driveConsumers(2f);
        }
        int index = t / 70;
        if (t > weatherCases.length * 70 + 10) {
            geothermalCycle(t - weatherCases.length * 70 - 11);
            return;
        }
        if (index == weatherCases.length) {
            if (t % 70 == 0) {
                state.rules.lighting = true;
                state.rules.ambientLight.set(0.08f, 0.12f, 0.23f, 0.87f);
            } else if (t % 70 == 10) {
                groupShot("heat-consumers-night");
                state.rules.attributes.set(Attribute.heat, 0f);
                state.rules.lighting = false;
                driveConsumers(1f);
            }
            return;
        }

        var scenario = weatherCases[index];
        for (int i = 0; i < consumers.length; i++) {
            var b = consumers[i];
            if (t >= 5) {
                float expected = b.maxHealth * 0.03f / 60f * (1f + scenario.heat * previousOpacity);
                check(Math.abs(previousHp[i] - b.health - expected) < 0.0001f,
                    scenario.id + " damage on " + b.block.name + " at opacity " + previousOpacity);
            }
            previousHp[i] = b.health;
        }
        switch (t % 70) {
            case 10 -> storm = content.weather(scenario.id).create(1f, 600f);
            case 25 -> {
                check(storm.opacity > 0f && storm.opacity < 1f, scenario.id + " missing fade-in");
                storm.opacity = 1f;
            }
            case 45 -> {
                groupShot("heat-consumers-" + (scenario.id.startsWith(prefix) ? "winter" : scenario.id));
                storm.life = 120f;
            }
            case 60 -> {
                check(storm.opacity < 0.5f, scenario.id + " missing fade-out");
                storm.remove();
                storm = null;
            }
            case 69 -> System.out.println("[PASS] Live " + scenario.id + " fade-in, " +
                (1f + scenario.heat) + "x meltdown, fade-out and clear sky on a warm map");
        }
        previousOpacity = storm == null ? 0f : storm.opacity;
    }

    private void checkSlotColor(Building source, float expectedHeat) {
        check(Math.abs(((HeatBlock)source).heat() - expectedHeat) < 0.001f, "unexpected slot heat at " + source.tile);
        var expected = Color.valueOf("4a4b53").lerp(Liquids.slag.color, expectedHeat / 30f);
        // Both slots must remain unobstructed, including directly in front of the outlet.
        float dx = Geometry.d4x(source.rotation) * tilesize * 5f / 16f;
        float dy = Geometry.d4y(source.rotation) * tilesize * 5f / 16f;
        checkPixel(Core.camera.project(source.x + dx, source.y + dy), expected, "front slot at " + expectedHeat);
        checkPixel(Core.camera.project(source.x - dx, source.y - dy), expected, "back slot at " + expectedHeat);
    }

    private void checkPixel(Vec2 p, Color expected, String label) {
        byte[] pixel = ScreenUtils.getFrameBufferPixels((int)p.x, (int)p.y, 1, 1, false);
        int r = pixel[0] & 255, g = pixel[1] & 255, b = pixel[2] & 255;
        check(Math.abs(r - expected.r * 255) <= 3 && Math.abs(g - expected.g * 255) <= 3 &&
            Math.abs(b - expected.b * 255) <= 3, label + " expected " + expected +
            " but got RGB " + r + "/" + g + "/" + b);
    }

    /** Three isolated groups, each with a collector and receivers on its east and north sides. */
    private void geothermalCycle(int t) {
        Core.camera.position.set(31.5f * tilesize, (t < 144 ? 49.5f : t < 172 ? 55.5f : 59.5f) * tilesize);
        Block collector = content.block(prefix + "thermal-steamgenerator");
        for (int i = 0; i < geothermalHeat.length; i++) {
            int x = 25 + i * 5;
            if (t == 0) {
                for (int j = 0; j < (i == 0 ? 1 : 4); j++) {
                    world.tile(x + j % 2, 48 + j / 2).setFloor((i == 2 ? Blocks.magmarock : Blocks.hotrock).asFloor());
                }
                world.tile(x, 48).setBlock(collector, Team.sharded, 0);
                world.tile(x + 2, 48).setBlock(normal.block, Team.sharded);
                world.tile(x, 50).setBlock(normal.block, Team.sharded);
            }
            var source = world.build(x, 48);
            var east = (HeatCrafterBuild)world.build(x + 2, 48);
            var north = (HeatCrafterBuild)world.build(x, 50);
            circulate(east);
            circulate(north);
            if (t == 60 || t == 120) {
                float expected = geothermalHeat[i];
                check(source instanceof HeatBlock heat && Math.abs(heat.heat() - expected) < 0.001f,
                    "incorrect geothermal output at " + x);
                checkSlotColor(source, expected);
                check((t == 60 ? east : north).heat == expected && (t == 60 ? north : east).heat == 0f,
                    "incorrect geothermal direction " + source.rotation + " at " + x);
            }
            if (t == 65) Call.rotateBlock(player, source, true);
        }
        switch (t) {
            case 60 -> groupShot("heat-geothermal");
            case 120 -> {
                groupShot("heat-geothermal-rotated");
                check(collector.size == 2 && collector.rotate && !collector.hasLiquids, "invalid geothermal block");
                ui.content.show(collector);
            }
            case 140 -> {
                check(ui.content.cont.find(e -> e instanceof Label label && label.getText().toString().contains("地热采集器"))
                    != null, "missing geothermal database name");
                stats("heat-geothermal-stats", false, false);
                System.out.println("[PASS] Geothermal collectors supply 5/20/30 heat and switch receivers on rotation");
            }
            case 144 -> {
                for (int i = 0; i < 5; i++) {
                    int x = 25 + 3 * i;
                    for (int j = 0; j < 4; j++) {
                        world.tile(x + j % 2, 55 + j / 2).setFloor(Blocks.magmarock.asFloor());
                    }
                    world.tile(x, 55).setBlock(collector, Team.sharded, i % 4);
                }
            }
            case 158 -> {
                var last = world.build(37, 55);
                check(last.warmup() == 1f, "collector failed to start");
                last.enabled = false;
            }
            case 170 -> {
                for (int i = 0; i < 5; i++) {
                    Building source = world.build(25 + 3 * i, 55);
                    check(source.rotation == i % 4 && source.warmup() == (i < 4 ? 1f : 0f),
                        "incorrect collector facing or outlet glow at " + i);
                    checkSlotColor(source, i < 4 ? 30f : 0f);
                }
                groupShot("heat-geothermal-outlets");
                System.out.println("[PASS] Four boiler outlet directions and disabled geothermal glow");
            }
            case 172 -> {
                int[] tiles = {1, 1, 2, 4, 4};
                for (int i = 0; i < tiles.length; i++) {
                    int x = 25 + 3 * i;
                    for (int j = 0; j < tiles[i]; j++) {
                        world.tile(x + j % 2, 59 + j / 2).setFloor((i == 4 ? Blocks.magmarock : Blocks.hotrock).asFloor());
                    }
                    world.tile(x, 59).setBlock(collector, Team.sharded, 0);
                }
                world.build(25, 59).enabled = false;
            }
            case 190 -> {
                int[] heat = {0, 5, 10, 20, 30};
                for (int i = 0; i < heat.length; i++) checkSlotColor(world.build(25 + 3 * i, 59), heat[i]);
                groupShot("heat-geothermal-slots");
                // Apply snow's heat without particles obscuring the sampled pixels.
                state.rules.attributes.set(Attribute.heat, Weathers.snow.attrs.get(Attribute.heat));
            }
            case 198 -> {
                checkSlotColor(world.build(28, 59), 0f);
                checkSlotColor(world.build(34, 59), 15f);
                state.rules.attributes.set(Attribute.heat, 0f);
                world.build(25, 59).enabled = true;
            }
            case 206 -> {
                checkSlotColor(world.build(25, 59), 5f);
                checkSlotColor(world.build(28, 59), 5f);
                checkSlotColor(world.build(34, 59), 20f);
                System.out.println("[PASS] Geothermal slot colors track heat, disable, snow cooling and recovery");
                System.exit(0);
            }
        }
    }

    @Override
    public void update() {
        try {
            super.update();
            if (!clientLoaded) return;
            frame++;
            if (frame == 8) start();
            if (frame < 8) return;
            if (frame < 22 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (!player.dead()) player.unit().set(64, 64);
            if (frame >= 560) {
                consumerCycle(frame - 560);
                return;
            }
            Core.camera.position.set(31.5f * tilesize, 32.5f * tilesize);
            for (Building heater : heaters) {
                heater.liquids.set(steam, heater.block.liquidCapacity);
                heater.liquids.set(Liquids.water, 0f);
            }
            circulate(normal);
            circulate(infinite);
            if (broken == 0 && normal.dead) {
                broken = frame;
                check(frame > 300, "unexpected early failure");
            }
            if (broken != 0 && frame == broken + 9) shot("heat-rupture");
            if (Boolean.getBoolean("detuned.recordHeat") && frame >= 30 && frame < 510 && frame % 3 == 0) {
                shot("heat-%03d".formatted((frame - 30) / 3));
            }
            switch (frame) {
                case 63 -> {
                    check(normal.heat == 32f && infinite.heat == 400f && !normal.damaged() && !infinite.damaged(),
                        "unsafe rated heat " + normal.heat + " / " + infinite.heat);
                    shot("heat-rated");
                }
                case 90 -> setHeat(96f, 800f);
                case 192 -> {
                    check(normal.damaged() && infinite.damaged() && normal.efficiency > 4f && infinite.efficiency > 40f,
                        "missing overload " + normal.efficiency + " / " + infinite.efficiency);
                    shot("heat-overload");
                }
                case 216 -> setHeat(0f, 0f);
                case 223 -> {
                    leftHp = normal.health;
                    rightHp = infinite.health;
                }
                case 282 -> {
                    check(normal.heat == 0f && infinite.heat == 0f && normal.health == leftHp && infinite.health == rightHp,
                        "residual heating or damage");
                    shot("heat-cooled");
                    System.out.println("[PASS] Both exchangers operate at rated heat, overdrive with damage, then cool safely");
                }
                case 300 -> {
                    // Shorten the demonstration without changing either heat or damage calculations.
                    normal.health = normal.maxHealth * 0.2f;
                    setHeat(160f, 400f);
                }
                case 375 -> shot("heat-critical");
                case 510 -> {
                    check(broken > 0 && !normal.isValid() && infinite.isValid() && infinite.health == rightHp,
                        "meltdown or adjacent safe operation");
                    shot("heat-after");
                    System.out.println("[PASS] Exchanger overheated to destruction while adjacent exchanger stayed safe");
                    ui.content.show(normal.block);
                }
                case 523, 547 -> stats(null, true, true);
                case 532 -> stats("heat-normal-stats", true, true);
                case 536 -> ui.content.show(infinite.block);
                case 556 -> stats("heat-infinite-stats", true, true);
            }
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
