package detunedstring;

import arc.Core;
import arc.input.KeyBind;
import arc.input.KeyCode;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.gl.FrameBuffer;
import arc.struct.StringMap;
import arc.util.Reflect;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.entities.units.AIController;
import mindustry.game.EventType.Trigger;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.Door.DoorBuild;
import mindustry.world.blocks.power.LightBlock.LightBuild;

import static mindustry.Vars.*;

/** Dynamic sight changes without tile edits, sampled in the native light buffer. */
public class LightCacheUiTest extends ClientLauncher {
    private static final int row = 96;
    private static final String rays = "detuned-string-light-rays";
    private int frame, phase, stable;
    private int cameraX = 128;
    private int initialFull, initialPartial, geometry;
    private Object masks;
    private float power = 1f, stock;
    private LightBuild lamp;
    private DoorBuild door;
    private Unit scout;
    private FrameBuffer buffer;

    public static void main(String[] args) {
        System.setProperty("mindustry.data.dir", new Fi(args[0]).child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 800;
        new SdlApplication(new LightCacheUiTest(), cfg);
    }

    private void check(boolean ok, String why) {
        if (!ok) throw new AssertionError("phase " + phase + ", frame " + frame + ": " + why);
    }

    private void setupMap() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Sight boundary"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.lighting = state.rules.fog = true;
        state.rules.staticFog = state.rules.unitLight = false;
        state.rules.ambientLight.set(.055f, .08f, .17f, .82f);
        state.rules.unitCap = 20;
        world.loadGenerator(256, 192, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                tiles.set(x, y, new Tile(x, y, Blocks.metalFloor, Blocks.air, Blocks.air));
            }
            tiles.getn(12, 16).setBlock(Blocks.coreShard, Team.sharded);
            tiles.getn(121, row).setBlock(Blocks.titaniumWall, Team.sharded);
            tiles.getn(124, row).setBlock(Blocks.illuminator, Team.sharded);
            tiles.getn(128, row).setBlock(Blocks.doorLarge, Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        lamp = (LightBuild)world.build(124, row);
        lamp.color = 0xff3311ff;
        door = (DoorBuild)world.build(128, row);
        scout = UnitTypes.flare.spawn(Team.sharded, 112 * tilesize, row * tilesize);
        scout.controller(new AIController() {
            @Override public void updateUnit() {}
        });
        buffer = Reflect.get(renderer.lights, "buffer");
        if (mods.locateMod("detuned-string") == null) {
            Object graphics = Reflect.get(mods.locateMod("detuned-string-lighting").main, "renderer");
            masks = Reflect.get(graphics, "rays");
        }
        Time.setDeltaProvider(() -> 1f);
        Core.settings.put("detach-camera", true);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("screenshake", 0);
        Core.settings.put("fpscap", 0);
        Core.settings.put("effects", false);
        Core.settings.put("drawlight", true);
        Core.settings.put("detuned-string-water-enabled", true);
        Core.settings.put("detuned-string-light-bounce", true);
        Core.settings.put(rays, false);
        renderer.setScale(4f);
        renderer.camerascale = renderer.getScale();
        ui.hudfrag.shown = false;
        Events.run(Trigger.preDraw, () -> {
            Core.camera.position.set(cameraX * tilesize, row * tilesize);
            if (!player.dead()) player.unit().set(12 * tilesize, 16 * tilesize);
            lamp.power.status = lamp.efficiency = power;
            lamp.smoothTime = 1f;
        });
    }

    // v160.8 draws dynamic sight at radius + 1. Keep the lamp and west wall
    // visible while the scout loses and regains the two eastern door cells.
    private void sight(boolean reveal) {
        int edge = reveal ? 134 : 126;
        scout.set((edge - (int)scout.type.fogRadius - 1) * tilesize, row * tilesize);
        scout.vel.setZero();
    }

    private float read(byte[] pixels, float tx, float ty, int component) {
        var p = Core.camera.project(tx * tilesize, ty * tilesize);
        int w = buffer.getWidth(), h = buffer.getHeight();
        int x = (int)(p.x * w / Core.graphics.getWidth()), y = (int)(p.y * h / Core.graphics.getHeight());
        check(x > 0 && x < w - 1 && y > 0 && y < h - 1, "probe out of frame");
        int sum = 0;
        for (int j = y - 1; j <= y + 1; j++) for (int i = x - 1; i <= x + 1; i++) {
            sum += pixels[(j * w + i) * 4 + component] & 255;
        }
        return sum / (9f * 255f);
    }

    private void sample() {
        check(renderer.lights.enabled() && !state.isPaused() && !buffer.isBound(), "missing live lighting");
        byte[] pixels;
        buffer.begin();
        try {
            pixels = ScreenUtils.getFrameBufferPixels(0, 0, buffer.getWidth(), buffer.getHeight(), false);
        } finally {
            buffer.end();
        }
        float west = read(pixels, 119, row, 3);
        float east = read(pixels, 131, row + .5f, 3);
        float direct = read(pixels, 125, row, 3);
        float red = read(pixels, 125, row, 0), blue = read(pixels, 125, row, 2);
        System.out.printf("[CACHE] phase=%d west=%.3f east=%.3f direct=%.3f red=%.3f blue=%.3f%n",
            phase, west, east, direct, red, blue);
        if (phase == 0) {
            check(west > .3f && east > .3f, "native lamp missing");
            stock = east;
            Core.settings.put(rays, true);
        } else if (phase == 13) {
            check(west > stock * .85f && east > stock * .85f, "hidden building still blocks point light");
        } else if (power == 0f) {
            check(direct < .02f && west < .02f && east < .02f && red + blue < .02f, "light after blackout");
        } else {
            check(direct > .35f && west < stock * .25f, "west wall or source changed");
            if (phase == 2 || phase == 4 || phase == 10) {
                check(east > stock * .85f, "stale shadow behind open or hidden door");
            } else {
                check(east < stock * .25f, "stale light behind visible closed door");
            }
            check(phase < 6 ? red > blue + .15f : blue > red + .15f, "stale lamp colour");
        }
        if (masks != null && phase != 0) {
            Object lamps = Reflect.get(masks, "lamps");
            int hits = Reflect.get(lamps, "hits");
            int full = Reflect.get(masks, "fullMaskUpdates"), partial = Reflect.get(masks, "partialMaskUpdates");
            if (power > 0 && phase != 13) check(hits > 0, "no cached light");
            else check(hits == 0, "unpowered or hidden lamp occupied a cache slot");
            if (phase == 11) geometry = Reflect.get(masks, "geometryRevision");
            if (phase == 12) check(geometry == Reflect.<Integer>get(masks, "geometryRevision"),
                "distant construction invalidated the local lights");
            if (phase == 1) {
                initialFull = full;
                initialPartial = partial;
            }
            if (phase == 3) {
                check(full == initialFull && partial >= initialPartial + 2, "sight changes rebuilt the whole mask");
                System.out.printf("[CACHE] full=%d partial=%d hits=%d%n", full, partial, hits);
            }
        }
        switch (phase++) {
            case 1 -> sight(false);
            case 2 -> sight(true);
            case 3 -> door.configured(null, true);
            case 4 -> door.configured(null, false);
            case 5 -> lamp.color = 0x1133ffff;
            case 6 -> power = 0f;
            case 7 -> power = 1f;
            case 8 -> cameraX = 116;
            case 9 -> world.tile(128, row).setAir();
            case 10 -> {
                cameraX = 128;
                world.tile(128, row).setBlock(Blocks.doorLarge, Team.sharded);
            }
            case 11 -> world.tile(245, 175).setBlock(Blocks.titaniumWall, Team.sharded);
            case 12 -> {
                buildingKey = KeyBind.all.find(k -> k.name.equals("detuned-string-building-lighting"));
                buildingKey.value = new KeyBind.Axis(KeyCode.f10);
                toggle = true;
            }
            case 13 -> toggle = true;
            case 14 -> {
                buildingKey.resetToDefault();
                System.out.println("[PASS] Building shortcut removes occlusion and restores the cached lamp");
                System.out.println("[PASS] Dynamic fog, persistent wall, door, colour, blackout, pan, rebuilding and distant edits");
                System.exit(0);
            }
        }
    }

    private KeyBind buildingKey;
    private boolean toggle;

    @Override public void update() {
        try {
            if (toggle) {
                Core.input.getKeyboard().keyDown(KeyCode.f10);
                toggle = false;
            } else if (buildingKey != null) {
                Core.input.getKeyboard().keyUp(KeyCode.f10);
            }
            super.update();
            if (!clientLoaded || ++frame < 8) return;
            if (frame < 22 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (frame == 8) setupMap();
            if (frame < 32) return;
            check(frame < 2400, "visibility update stalled");
            boolean seen = phase != 2;
            // FogControl publishes its visible tiles on a worker thread.
            if (!fogControl.isVisibleTile(player.team(), 124, row)
                || fogControl.isVisibleTile(player.team(), 128, row) != seen
                || fogControl.isVisibleTile(player.team(), 129, row + 1) != seen) {
                stable = 0;
                return;
            }
            if (++stable == 8) {
                stable = 0;
                sample();
            }
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
