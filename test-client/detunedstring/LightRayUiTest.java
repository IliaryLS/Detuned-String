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
import mindustry.ai.UnitStance;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.core.GameState.State;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.graphics.Shaders;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.Door.DoorBuild;
import mindustry.world.blocks.defense.MendProjector.MendBuild;
import mindustry.world.blocks.power.LightBlock.LightBuild;

import static mindustry.Vars.*;

/** Sample v160.8's finished light map, independently of the floor, shadows and night overlay. */
public class LightRayUiTest extends ClientLauncher {
    private static final String rays = "detuned-string-light-rays";
    private static Fi dir;
    private int frame;
    private LightBuild amber, blue;
    private DoorBuild gate;
    private Unit plane;
    private Shaders.LightShader shader;
    private FrameBuffer buffer;
    private Sample stock, closed, pair, unit;
    private float lamp, distant;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 800;
        new SdlApplication(new LightRayUiTest(), cfg);
    }

    private void check(boolean ok, String why) {
        if (!ok) throw new AssertionError("frame " + frame + " " + why);
    }

    private Block floor(int x, int y) {
        int shore = 46 + Math.round(1.3f * Mathf.sin(x * .43f) + .7f * Mathf.sin(x * .97f));
        if (y < shore) return y < shore - 2 ? Blocks.deepwater : Blocks.water;
        if (y == shore) return Blocks.darksand;
        if (x >= 59 && x <= 70 && y >= 48 && y <= 57) {
            if (x == 59 || x == 70 || y == 48 || y == 57) return Blocks.metalFloor2;
            return y == 52 || y == 53 ? Blocks.metalFloor3 : Blocks.metalFloor;
        }
        return y < shore + 3 ? Blocks.basalt : Blocks.dacite;
    }

    private void harbour() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Harbour lights"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.lighting = true;
        state.rules.unitLight = false;
        state.rules.ambientLight.set(.055f, .08f, .17f, .82f);
        state.rules.unitCap = 20;
        world.loadGenerator(128, 104, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                boolean rock = (x == 58 && y >= 50 && y <= 54) || (x == 57 && y >= 53 && y <= 55)
                    || (x >= 48 && x <= 81 && y > 60 + Math.round(2.5f * Mathf.sin(x * .41f)))
                    || (x >= 73 && x <= 76 && y >= 50 && y < 55 - Math.abs(74 - x));
                tiles.set(x, y, new Tile(x, y, floor(x, y), Blocks.air, rock ? Blocks.daciteWall : Blocks.air));
            }
            tiles.getn(19, 77).setBlock(Blocks.coreShard, Team.sharded);
            tiles.getn(61, 52).setBlock(Blocks.illuminator, Team.sharded);
            tiles.getn(68, 52).setBlock(Blocks.illuminator, Team.sharded);
            tiles.getn(64, 50).setBlock(Blocks.titaniumWallLarge, Team.sharded);
            tiles.getn(64, 52).setBlock(Blocks.doorLarge, Team.sharded);
            tiles.getn(64, 54).setBlock(Blocks.titaniumWallLarge, Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        amber = (LightBuild)world.build(61, 52);
        blue = (LightBuild)world.build(68, 52);
        gate = (DoorBuild)world.build(64, 52);
        amber.color = 0xffad62ff;
        blue.color = 0x57d7ffff;
        plane = UnitTypes.zenith.spawn(Team.sharded, 72 * tilesize, 44 * tilesize);
        if (plane.isCommandable()) plane.command().setStance(UnitStance.holdFire);
        var ship = UnitTypes.minke.spawn(Team.sharded, 55 * tilesize, 42 * tilesize);
        if (ship.isCommandable()) ship.command().setStance(UnitStance.holdFire);
        ship.rotation = 16f;
        shader = Shaders.light;
        buffer = Reflect.get(renderer.lights, "buffer");
        Time.setDeltaProvider(() -> 1f);
        Core.settings.put("detach-camera", true);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("screenshake", 0);
        Core.settings.put("fpscap", 0);
        Core.settings.put("effects", false);
        Core.settings.put("drawlight", true);
        Core.settings.put("detuned-string-water-enabled", true);
        var lighting = ui.settings.getCategories().select(c -> c.name.equals("光影"));
        check(lighting.size == 1 && lighting.first().table.getSettings().count(s -> rays.equals(s.name)) == 1,
            "single ray toggle");
        check(Boolean.FALSE.equals(Core.settings.getDefault(rays)), "ray tracing must be opt-in");
        Core.settings.put(rays, false);
        Core.settings.put("detuned-string-reflection-light", true);
        ui.hudfrag.shown = false;
        renderer.setScale(4f);
        renderer.camerascale = renderer.getScale();
    }

    // Hold the native lights at steady power while paused. LightBuild.drawLight
    // uses smoothTime for the radius and efficiency for the opacity.
    private void power(boolean west, boolean east) {
        amber.power.status = amber.efficiency = amber.smoothTime = west ? 1f : 0f;
        blue.power.status = blue.efficiency = blue.smoothTime = east ? 1f : 0f;
    }

    private record Sample(float west, float east, float door, float cliff) {}

    private float alpha(byte[] map, float x, float y) {
        var p = Core.camera.project(x * tilesize, y * tilesize);
        int w = buffer.getWidth(), h = buffer.getHeight();
        int cx = (int)(p.x * w / Core.graphics.getWidth()), cy = (int)(p.y * h / Core.graphics.getHeight());
        check(cx > 0 && cy > 0 && cx < w - 1 && cy < h - 1, "light probe out of view");
        int sum = 0;
        for (int j = cy - 1; j <= cy + 1; j++) for (int i = cx - 1; i <= cx + 1; i++) {
            sum += map[(j * w + i) * 4 + 3] & 255;
        }
        return sum / (9f * 255f);
    }

    private Sample sample(String name) {
        check(renderer.lights.enabled() && state.isPaused(), "native night lighting");
        check(Shaders.light == shader && Math.abs(state.rules.ambientLight.a - .82f) < .001f, "leaked light shader or ambient");
        check(Reflect.get(renderer.lights, "buffer") == buffer && !buffer.isBound(), "replaced or bound light buffer");
        check(Reflect.<Integer>get(renderer.lights, "circleIndex") == 0, "unconsumed stock lights");
        ScreenUtils.saveScreenshot(dir.child("rays-" + name + ".png"));
        byte[] pixels = lightMap();
        // The two lower probes straddle the same wall. The upper east probe sees
        // the amber lamp through the door. The far west probe is behind rock.
        var s = new Sample(alpha(pixels, 62.5f, 50f), alpha(pixels, 66.5f, 50f),
            alpha(pixels, 66.5f, 52.5f), alpha(pixels, 56.5f, 52f));
        System.out.printf("[RAYS] %s west=%.3f east=%.3f door=%.3f cliff=%.3f%n", name, s.west, s.east, s.door, s.cliff);
        return s;
    }

    private byte[] lightMap() {
        buffer.begin();
        try {
            return ScreenUtils.getFrameBufferPixels(0, 0, buffer.getWidth(), buffer.getHeight(), false);
        } finally {
            buffer.end();
        }
    }

    private void restored(Sample a, Sample b) {
        check(Math.abs(a.west - b.west) < .025f && Math.abs(a.east - b.east) < .025f
            && Math.abs(a.door - b.door) < .025f && Math.abs(a.cliff - b.cliff) < .025f, "light map not restored");
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded || ++frame < 8) return;
            if (frame < 22 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (frame == 8) harbour();
            Core.camera.position.set((frame >= 124 ? 80f : 64.5f) * tilesize, 50 * tilesize);
            if (!player.dead()) player.unit().set(150, 650);
            switch (frame) {
                case 36 -> {
                    state.set(State.paused);
                    power(true, false);
                }
                case 40 -> {
                    stock = sample("off");
                    check(stock.east > .12f && stock.door > .12f && stock.cliff > .12f, "missing stock illuminator");
                    Core.settings.put(rays, true);
                }
                case 44 -> {
                    closed = sample("on");
                    check(closed.west > stock.west * .75f && closed.east < stock.east * .75f, "wall occlusion");
                    check(closed.cliff < stock.cliff * .75f, "natural wall occlusion");
                    check(!gate.open && closed.door < stock.door * .75f, "closed gate");
                    gate.configured(null, true);
                }
                case 48 -> {
                    var open = sample("open");
                    check(gate.open && open.door > closed.door + .08f && open.door > stock.door * .65f, "door did not transmit");
                    check(open.east < stock.east * .75f, "opening door exposed neighbouring wall");
                    gate.configured(null, false);
                }
                case 52 -> {
                    check(!gate.open, "gate did not close");
                    restored(closed, sample("closed"));
                    power(true, true);
                }
                case 56 -> {
                    pair = sample("pair");
                    check(pair.east > closed.east + .12f && pair.west > closed.west * .8f, "fill light erased by other shadow");
                    Core.settings.put(rays, false);
                }
                case 60 -> {
                    var nativePair = sample("pair-off");
                    check(pair.east > nativePair.east * .75f, "dimmed fill light");
                    Core.settings.put(rays, true);
                    power(false, true);
                }
                case 64 -> {
                    var east = sample("east");
                    check(east.west < stock.east * .75f && east.east > stock.west * .75f, "shadow did not change sides");
                    power(true, false);
                    Core.settings.put(rays, false);
                }
                case 68 -> {
                    restored(stock, sample("restored"));
                    power(false, false);
                    plane.set(62 * tilesize, 50 * tilesize);
                    plane.rotation = 0f;
                }
                case 72 -> {
                    var dark = sample("dark");
                    check(dark.east < .03f && dark.west < .03f, "light persisted after power loss");
                    state.rules.unitLight = true;
                }
                case 76 -> {
                    unit = sample("unit-off");
                    check(unit.west > .2f && unit.east > .04f, "stock Zenith light");
                    Core.settings.put(rays, true);
                }
                case 80 -> {
                    var west = sample("unit-west");
                    check(west.west > unit.west * .7f && west.east < unit.east * .8f, "unoccluded unit light");
                }
                case 104 -> {
                    var east = sample("unit-east");
                    check(east.east > unit.west * .7f && east.west < unit.east * .8f, "stale moving light");
                    state.rules.unitLight = false;
                }
                case 108 -> {
                    var dark = sample("unit-dark");
                    check(dark.east < .03f && dark.west < .03f, "ignored unitLight rule");
                    gate.configured(null, true);
                    world.tile(61, 52).setBlock(Blocks.mendProjector, Team.sharded);
                    ((MendBuild)world.build(61, 52)).smoothEfficiency = 1f;
                    Core.settings.put(rays, false);
                }
                case 112 -> {
                    lamp = alpha(lightMap(), 65, 52.5f);
                    check(lamp > .15f, "stock projector");
                    Core.settings.put(rays, true);
                }
                case 116 -> {
                    byte[] map = lightMap();
                    float clear = alpha(map, 65, 52.5f);
                    System.out.printf("[RAYS] projector native=%.3f traced=%.3f%n", lamp, clear);
                    check(Math.abs(clear - lamp) < .025f, "projector blocked its own light");
                    world.tile(63, 52).setBlock(Blocks.titaniumWall, Team.sharded);
                    world.tile(63, 53).setBlock(Blocks.titaniumWall, Team.sharded);
                }
                case 120 -> {
                    check(alpha(lightMap(), 65, 52.5f) < lamp * .2f, "wall touching projector");
                    ((MendBuild)world.build(61, 52)).smoothEfficiency = 0f;
                    world.tile(20, 42).setBlock(Blocks.illuminator, Team.sharded);
                    LightBuild far = (LightBuild)world.build(20, 42);
                    far.smoothTime = 2f;
                    far.power.status = far.efficiency = 1f;
                }
                case 128 -> {
                    distant = alpha(lightMap(), 63, 42);
                    check(distant > .08f, "stock light outside viewport");
                    world.tile(23, 42).setBlock(Blocks.titaniumWall, Team.sharded);
                }
                case 132 -> {
                    float masked = alpha(lightMap(), 63, 42);
                    System.out.printf("[RAYS] offscreen lamp clear=%.3f masked=%.3f%n", distant, masked);
                    check(masked < distant * .25f, "missed screen-exterior wall");
                    world.tile(23, 42).setAir();
                }
                case 136 -> {
                    check(Math.abs(alpha(lightMap(), 63, 42) - distant) < .02f, "wall removal");
                    world.tile(23, 42).setBlock(Blocks.titaniumWall, Team.sharded);
                    Core.settings.put("detuned-string-water-enabled", false);
                }
                case 140 -> {
                    check(Math.abs(alpha(lightMap(), 63, 42) - distant) < .02f, "native preset");
                    Core.settings.put("detuned-string-water-enabled", true);
                }
                case 144 -> {
                    check(alpha(lightMap(), 63, 42) < distant * .25f, "re-enable after native preset");
                    state.rules.fog = true;
                }
                case 148 -> {
                    check(!fogControl.isVisibleTile(player.team(), 23, 42), "fog setup");
                    check(Math.abs(alpha(lightMap(), 63, 42) - distant) < .02f, "invisible wall cast a shadow");
                    state.rules.fog = false;
                }
                case 152 -> {
                    check(alpha(lightMap(), 63, 42) < distant * .25f, "stale fog geometry");
                    System.out.println("[PASS] Point lights, walls, door, fill light, moving Zenith, projector, offscreen light, fog and native restoration");
                    System.exit(0);
                }
            }
            // Traverse the wall at two world units per frame without advancing
            // other units, the power graph or the water under the comparison.
            if (frame > 80 && frame <= 100) plane.set(62 * tilesize + (frame - 80) * 2f, 50 * tilesize);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
