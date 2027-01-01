package detunedstring;

import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.gl.FrameBuffer;
import arc.math.Mathf;
import arc.struct.StringMap;
import arc.util.Reflect;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.core.GameState.State;
import mindustry.game.Team;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.BaseTurret.BaseTurretBuild;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.power.LightBlock.LightBuild;

import java.util.Arrays;

import static mindustry.Vars.*;

/** Compare the final RGB image. The stock light map contains direct light only. */
public class LightBounceUiTest extends ClientLauncher {
    private static final String bounce = "detuned-string-light-bounce";
    private static final int width = 1280, height = 800;
    private static Fi dir;
    private int frame;
    private LightBuild amber, blue;
    private byte[] direct, lit, later, nativeLights;
    private int dark, front;
    private final boolean record = Boolean.getBoolean("detuned.recordWater");

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = width;
        cfg.height = height;
        new SdlApplication(new LightBounceUiTest(), cfg);
    }

    private void check(boolean ok, String why) {
        if (!ok) throw new AssertionError("frame " + frame + " " + why);
    }

    private Block floor(int x, int y) {
        int headland = Math.max(0, Math.abs(2 * x - 129) / 2 - 10);
        int shore = 51 - Math.min(4, headland / 2);
        int shallows = 2 + Math.round(Mathf.sin(.67f * x) + .5f * Mathf.sin(.31f * x));
        if (y < shore) return y < shore - shallows ? Blocks.deepwater : Blocks.water;
        if (x >= 54 && x <= 75 && y <= 57) {
            if (y == 51 || x == 54 || x == 75) return Blocks.metalFloor2;
            if (y == 54 || x == 57 || x == 72) return Blocks.metalFloor3;
            return Blocks.metalFloor;
        }
        return y == shore ? Blocks.darksand : y < 57 ? Blocks.basalt : Blocks.dacite;
    }

    private void harbour() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Breakwater"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.lighting = true;
        state.rules.unitLight = false;
        state.rules.ambientLight.set(.055f, .08f, .17f, .80f);
        world.loadGenerator(128, 104, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                boolean rock = x >= 47 && x <= 82 && (y > 59 + Math.round(1.5f * Mathf.sin(x * .58f))
                    || (x < 53 || x > 76) && y > 54 + Math.round(1.7f * Mathf.sin(x * .95f)));
                tiles.set(x, y, new Tile(x, y, floor(x, y), Blocks.air, rock ? Blocks.daciteWall : Blocks.air));
            }
            // Keep the core's own lamp out of the blackout control.
            tiles.getn(19, 77).setBlock(Blocks.coreShard, Team.sharded);
            tiles.getn(57, 51).setBlock(Blocks.illuminator, Team.sharded);
            tiles.getn(72, 51).setBlock(Blocks.illuminator, Team.sharded);
            for (int x : new int[]{59, 69}) {
                tiles.getn(x, 51).setBlock(Blocks.titaniumWallLarge, Team.sharded);
                tiles.getn(x, 53).setBlock(Blocks.titaniumWallLarge, Team.sharded);
            }
            for (int x : new int[]{56, 72}) tiles.getn(x, 56).setBlock(Blocks.titaniumWallLarge, Team.sharded);
            for (int x : new int[]{54, 74}) {
                tiles.getn(x, 54).setBlock(Blocks.titaniumWallLarge, Team.sharded);
                tiles.getn(x, 51).setBlock(Blocks.powerNodeLarge, Team.sharded);
            }
            tiles.getn(62, 51).setBlock(Blocks.titaniumWall, Team.sharded);
            tiles.getn(66, 51).setBlock(Blocks.titaniumWall, Team.sharded);
            tiles.getn(64, 52).setBlock(Blocks.ripple, Team.sharded);
            tiles.getn(64, 56).setBlock(Blocks.vault, Team.sharded);
            tiles.getn(67, 55).setBlock(Blocks.container, Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        amber = (LightBuild)world.build(57, 51);
        blue = (LightBuild)world.build(72, 51);
        amber.color = 0xffac59ff;
        blue.color = 0x60cdffff;
        Time.setDeltaProvider(() -> 1f);
        Core.settings.put("detach-camera", true);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("screenshake", 0);
        Core.settings.put("fpscap", 0);
        Core.settings.put("effects", true);
        Core.settings.put("animatedwater", true);
        Core.settings.put("drawlight", true);
        Core.settings.put("detuned-string-water-enabled", true);
        Core.settings.put("detuned-string-reflections", true);
        Core.settings.put("detuned-string-reflection-light", true);
        Core.settings.put("detuned-string-light-rays", true);
        var lighting = ui.settings.getCategories().select(c -> c.name.equals("光影"));
        check(lighting.size == 1 && lighting.first().table.getSettings().count(s -> bounce.equals(s.name)) == 1,
            "single indirect lighting toggle");
        check(Boolean.FALSE.equals(Core.settings.getDefault(bounce)), "indirect lighting must be opt-in");
        Core.settings.put(bounce, false);
        ui.hudfrag.shown = false;
        renderer.setScale(5f);
        renderer.camerascale = renderer.getScale();
    }

    private byte[] lights() {
        FrameBuffer buffer = Reflect.get(renderer.lights, "buffer");
        buffer.begin();
        try {
            return ScreenUtils.getFrameBufferPixels(0, 0, buffer.getWidth(), buffer.getHeight(), false);
        } finally {
            buffer.end();
        }
    }

    private byte[] shot(String name) {
        check(state.isPaused() && (!state.rules.lighting || renderer.lights.enabled()), "expected paused scene");
        ScreenUtils.saveScreenshot(dir.child("bounce-" + name + ".png"));
        System.out.printf("[BOUNCE] %s t=%.1f enabled=%s%n", name, Time.time, Core.settings.getBool(bounce));
        return ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
    }

    // Inclusive tile bounds. Sample both full wall faces, including their edges.
    private record Area(String name, int left, int bottom, int right, int top) {}
    private static final Area[] areas = {
        new Area("amber", 59, 51, 60, 52), new Area("blue", 69, 51, 70, 52),
        new Area("rear", 59, 53, 60, 54), new Area("inland", 56, 55, 57, 55),
        new Area("turret", 63, 51, 65, 53), new Area("shore", 54, 49, 75, 50),
        new Area("sea", 55, 42, 74, 44)
    };

    private int compare(String scene, byte[] before, byte[] after, boolean temporal) {
        int front = 0;
        for (var area : areas) {
            var p = Core.camera.project((area.left - .5f) * tilesize, (area.bottom - .5f) * tilesize);
            int x0 = Math.round(p.x), y0 = Math.round(p.y);
            p = Core.camera.project((area.right + .5f) * tilesize, (area.top + .5f) * tilesize);
            int x1 = Math.round(p.x), y1 = Math.round(p.y);
            check(x0 >= 0 && y0 >= 0 && x1 <= width && y1 <= height, "probe outside view " + area.name);
            int count = 0, peak = 0, size = (x1 - x0) * (y1 - y0);
            int[] rgb = new int[3];
            for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
                int max = 0;
                for (int c = 0; c < 3; c++) {
                    int i = 4 * (y * width + x) + c;
                    int delta = (after[i] & 255) - (before[i] & 255);
                    // Subtract both direct images so ordinary animated water
                    // cannot masquerade as a change in reflected light.
                    if (temporal) delta -= (lit[i] & 255) - (direct[i] & 255);
                    rgb[c] += Math.abs(delta);
                    max = Math.max(max, Math.abs(delta));
                }
                if (max >= 2) count++;
                peak = Math.max(peak, max);
            }
            if (area.bottom == 51) front += count;
            if (scene.equals("dark") || scene.equals("fog") || scene.equals("native")
                || area.name.equals("rear") || area.name.equals("sea") || area.name.equals("shore")) {
                check(count < 8, "unexpected bounce on " + scene + " " + area.name + " pixels=" + count);
            }
            if (area.name.equals("inland")) {
                if (scene.equals("lit")) check(count > 200, "missing wall-to-ground bounce");
                if (temporal) check(count < 8, "water motion on dry ground");
            }
            System.out.printf("[BOUNCE] %s %s pixels=%d/%d meanAbsRGB=%.3f/%.3f/%.3f peak=%d%n",
                scene, area.name, count, size, (float)rgb[0] / size, (float)rgb[1] / size, (float)rgb[2] / size, peak);
        }
        return front;
    }

    private void splash() {
        var gun = (ItemTurret)Blocks.ripple;
        var shell = gun.ammoTypes.get(Items.graphite).create(world.build(64, 52), Team.sharded,
            59.5f * tilesize, 47.5f * tilesize, 225f);
        // Use the stock shell's own expiry and water contact, with just its last tick left.
        shell.time = shell.lifetime - 1f;
    }

    // Advance exactly two ticks, pause, then wait for the previous-frame
    // lamp map sampled by water and mirrors to catch up with the held lights.
    private void film(int tick) {
        int pair = tick / 5;
        switch (tick % 5) {
            case 0 -> state.set(State.paused);
            case 2 -> {
                ScreenUtils.saveScreenshot(dir.child("base-%03d.png".formatted(pair)));
                direct = ScreenUtils.getFrameBufferPixels(0, 0, width, height / 2, false);
                Core.settings.put(bounce, true);
            }
            case 3 -> {
                byte[] water = ScreenUtils.getFrameBufferPixels(0, 0, width, height / 2, false);
                for (int y = 0; y < height / 2; y++) {
                    int start = (y * width + 220) * 4, end = (y * width + 1060) * 4;
                    check(Arrays.equals(direct, start, end, water, start, end), "water changed in pair " + pair);
                }
                ScreenUtils.saveScreenshot(dir.child("indirect-%03d.png".formatted(pair)));
                if (pair == 239) System.exit(0);
                Core.settings.put(bounce, false);
                if (pair == 119) state.rules.lighting = false;
                if (pair == 37 || pair == 153) splash();
                state.set(State.playing);
            }
        }
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded || ++frame < 8) return;
            if (frame < 22 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (frame == 8) harbour();
            Core.camera.position.set(64.5f * tilesize, 50.5f * tilesize);
            if (!player.dead()) player.unit().set(150, 650);
            ((BaseTurretBuild)world.build(64, 52)).rotation = 225f;
            // Let the client finish fading in before comparing dark frames.
            int tick = frame - 40;
            amber.power.status = amber.efficiency = amber.smoothTime = tick > 44 ? .62f : 0f;
            blue.power.status = blue.efficiency = blue.smoothTime = tick > 44 ? .66f : 0f;
            switch (tick) {
                case 36, 88, 126 -> state.set(State.paused);
                case 40 -> {
                    direct = shot("dark-direct");
                    Core.settings.put(bounce, true);
                }
                case 44 -> {
                    dark = compare("dark", direct, shot("dark"), false);
                    Core.settings.put(bounce, false);
                }
                case 48 -> {
                    direct = shot("direct");
                    nativeLights = lights();
                    Core.settings.put(bounce, true);
                }
                case 52 -> {
                    lit = shot("on");
                    check(Arrays.equals(nativeLights, lights()), "indirect light leaked into direct map");
                    front = compare("lit", direct, lit, false);
                    state.set(State.playing);
                    Core.settings.put(bounce, false);
                }
                case 92 -> {
                    later = shot("later-direct");
                    Core.settings.put(bounce, true);
                }
                case 96 -> {
                    var now = shot("later");
                    front = Math.max(front, compare("later", later, now, false));
                    check(compare("motion", later, now, true) > 150, "water caustics not moving");
                    state.set(State.playing);
                    splash();
                }
                case 130 -> {
                    later = shot("splash");
                    Core.settings.put(bounce, false);
                }
                case 134 -> {
                    compare("splash", shot("splash-direct"), later, false);
                    state.rules.lighting = false;
                }
                case 138 -> {
                    direct = shot("day-direct");
                    Core.settings.put(bounce, true);
                }
                case 142 -> {
                    lit = shot("day");
                    int day = compare("day", direct, lit, false);
                    check(day > 16, "missing daytime caustics");
                    check(front > dark + 16, "no visible bounce on the lit waterfront");
                    state.rules.fog = true;
                }
                case 146 -> {
                    direct = shot("fog-on");
                    Core.settings.put(bounce, false);
                }
                case 150 -> {
                    compare("fog", direct, shot("fog-off"), false);
                    state.rules.fog = false;
                    Core.settings.put("detuned-string-water-enabled", false);
                }
                case 154 -> {
                    direct = shot("native-off");
                    Core.settings.put(bounce, true);
                }
                case 158 -> {
                    compare("native", direct, shot("native-on"), false);
                    Core.settings.put("detuned-string-water-enabled", true);
                    Core.settings.put("animatedwater", false);
                    state.rules.lighting = true;
                    Core.settings.put("detuned-string-reflection-light", false);
                    Core.settings.put("detuned-string-reflections", false);
                }
                case 164 -> {
                    direct = shot("still-on");
                    state.set(State.playing);
                }
                case 196 -> state.set(State.paused);
                case 200 -> {
                    check(compare("still", direct, shot("still-later"), false) < 8, "animated water disabled");
                    Core.settings.put(bounce, false);
                }
                case 204 -> {
                    check(compare("independent", direct, shot("still-off"), false) > 150, "requires mirror toggle");
                    System.out.println("[PASS] One bounce, moving caustics, occlusion, blackout, fog and native preset");
                    if (!record) System.exit(0);
                    Core.settings.put("animatedwater", true);
                    Core.settings.put("detuned-string-reflection-light", true);
                    Core.settings.put("detuned-string-reflections", true);
                    state.set(State.playing);
                }
            }
            if (record && tick >= 208) film(tick - 208);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
