package detunedstring;

import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.gl.FrameBuffer;
import arc.math.Mathf;
import arc.struct.Seq;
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
import mindustry.gen.Mechc;
import mindustry.gen.Unit;
import mindustry.type.UnitType;
import mindustry.world.Tile;

import static mindustry.Vars.*;

/** Native boost and landing, including the temporary light offset during UnitType.drawMech. */
public class LightBoostUiTest extends ClientLauncher {
    private static final String rays = "detuned-string-light-rays";
    private static final int wall = 64, row = 50, west = wall - 4;
    private static final float radius = 100f;
    private static final String[] poses = {"ground", "rising", "air", "falling", "landed"};
    private static Fi dir;
    private final byte[][] stock = new byte[poses.length][];
    private final float[] height = new float[poses.length], length = new float[poses.length];
    private int frame;
    private FrameBuffer buffer;
    private UnitType[] types;
    private UnitType type;
    private Unit unit;
    private float originalRadius;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 800;
        new SdlApplication(new LightBoostUiTest(), cfg);
    }

    private void check(boolean ok, String why) {
        if (!ok) throw new AssertionError("frame " + frame + " " + type + " " + why);
    }

    private void runway() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Boost and landing"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.lighting = state.rules.unitLight = true;
        state.rules.ambientLight.set(.055f, .08f, .17f, .80f);
        state.rules.unitCap = 20;
        world.loadGenerator(128, 104, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                tiles.set(x, y, new Tile(x, y, Blocks.metalFloor, Blocks.air, Blocks.air));
            }
            tiles.getn(19, 77).setBlock(Blocks.coreShard, Team.sharded);
            tiles.getn(wall, row).setBlock(Blocks.titaniumWall, Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        Time.setDeltaProvider(() -> 1f);
        Core.settings.put("detach-camera", true);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("screenshake", 0);
        Core.settings.put("fpscap", 0);
        Core.settings.put("effects", false);
        Core.settings.put("drawlight", true);
        Core.settings.put("detuned-string-water-enabled", true);
        Core.settings.put("detuned-string-light-bounce", false);
        Core.settings.put(rays, false);
        ui.hudfrag.shown = false;
        renderer.setScale(5f);
        renderer.camerascale = renderer.getScale();
        buffer = Reflect.get(renderer.lights, "buffer");
        types = new UnitType[]{UnitTypes.nova, UnitTypes.pulsar, UnitTypes.quasar, UnitTypes.vela, UnitTypes.corvus};
    }

    private void spawn(int index) {
        type = types[index];
        originalRadius = type.lightRadius;
        type.lightRadius = radius;
        state.set(State.playing);
        unit = type.spawn(Team.sharded, west * tilesize, row * tilesize);
        if (unit.isCommandable()) unit.command().setStance(UnitStance.holdFire);
        check(type.canBoost == (type != UnitTypes.corvus), "unexpected boost capability");
    }

    private void prepare() {
        state.set(State.paused);
        unit.set(west * tilesize, row * tilesize);
        unit.vel.setZero();
        unit.rotation = 0f;
        if (type.canBoost) {
            check(unit instanceof Mechc, "expected walking mech");
            Mechc mech = (Mechc)unit;
            mech.baseRotation(0f);
            mech.walkTime(.7f * type.mechStride);
            check(mech.walkExtend(true) > .6f && mech.walkExtend(false) > .1f, "no stride");
        }
        pose(0);
    }

    private void pose(int phase) {
        // A low flyer must clear the wall far enough to shorten its shadow
        // within the same six-tile probe used by LightHeightUiTest.
        float partial = type.lowAltitude ? .82f : .64f;
        float goal = switch (phase) {
            case 1, 3 -> partial;
            case 2 -> 1f;
            default -> 0f;
        };
        boolean up = phase == 1 || phase == 2;
        float delta = Time.delta;
        try {
            // Keep the scene paused. Advance only the stock elevation controller,
            // one whole game tick per call, without assigning unit.elevation.
            Time.delta = 1f;
            if (!type.canBoost) {
                for (int i = 0; i < 16; i++) unit.updateBoosting(up);
                check(unit.isGrounded(), "Corvus left the ground");
                return;
            }
            for (int i = 0; i < 120; i++) {
                if (up ? unit.elevation >= goal : unit.elevation <= goal) break;
                unit.updateBoosting(up);
            }
            check(up ? unit.elevation >= goal : unit.elevation <= goal, "boost controller stalled");
            if (phase == 1 || phase == 3) check(unit.elevation > 0f && unit.elevation < 1f, "not in transition");
        } finally {
            Time.delta = delta;
        }
    }

    private byte[] map() {
        check(state.isPaused() && renderer.lights.enabled() && !buffer.isBound(), "native lighting unavailable");
        buffer.begin();
        try {
            return ScreenUtils.getFrameBufferPixels(0, 0, buffer.getWidth(), buffer.getHeight(), false);
        } finally {
            buffer.end();
        }
    }

    // UnitType restores x/y after queuing its lamp. v160.8 keeps the used
    // CircleLight objects for reuse even after resetting the active count.
    private float offset() {
        Seq<?> circles = Reflect.get(renderer.lights, "circles");
        for (Object disc : circles) {
            float r = Reflect.get(disc, "radius");
            float x = Reflect.get(disc, "x"), y = Reflect.get(disc, "y");
            if (r == radius && unit.within(x, y, 3f)) return Mathf.dst(x, y, unit.x, unit.y);
        }
        throw new AssertionError("missing native light disc for " + type);
    }

    private float alpha(byte[] map, float x) {
        var p = Core.camera.project(x * tilesize, row * tilesize);
        int w = buffer.getWidth(), h = buffer.getHeight();
        int px = (int)(p.x * w / Core.graphics.getWidth()), py = Math.round(p.y * h / Core.graphics.getHeight());
        check(px >= 0 && px < w && py > 0 && py < h, "sample outside light buffer");
        int i = (py * w + px) * 4 + 3;
        return ((map[i] & 255) + (map[i - 4 * w] & 255)) / 510f;
    }

    private void measure(int phase) {
        check(Math.abs(unit.elevation - height[phase]) < .001f, "mismatched reference pose");
        float shift = offset();
        if (type.canBoost && phase != 2) check(shift > .01f, "native gait did not move the light");
        String name = type.name + "-" + poses[phase];
        ScreenUtils.saveScreenshot(dir.child("boost-" + name + ".png"));
        byte[] image = map();
        float reach = 0f, equivalent = 0f;
        for (int i = 0; i < 60; i++) {
            float x = wall + .5f + (i + .5f) * .1f;
            float reference = alpha(stock[phase], x);
            if (reference < .04f) break;
            float loss = Math.max(0f, 1f - alpha(image, x) / reference);
            equivalent += .1f * loss;
            if (loss >= .25f) reach = (i + 1) * .1f;
        }
        length[phase] = equivalent;
        System.out.printf("[BOOST] %s elevation=%.3f stride=%.3f offset=%.3f reach25=%.2f equivalent=%.3f%n",
            name, unit.elevation, unit instanceof Mechc m ? m.walkExtend(true) : 0f, shift, reach, equivalent);
        check(alpha(image, wall - 1.05f) > .18f, "lost light on source side");
    }

    private void verify() {
        check(length[0] > 1f && Math.abs(length[4] - length[0]) < .1f, "ground shadow not restored");
        for (int i = 1; i <= 3; i++) {
            if (!type.canBoost) {
                check(Math.abs(length[i] - length[0]) < .1f, "Corvus changed height");
            } else if (i != 2) {
                check(length[i] < length[0] - .05f && length[i] > length[2] + .05f,
                    "shadow did not follow " + poses[i] + " elevation");
            }
        }
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded || ++frame < 8) return;
            if (frame < 22 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (frame == 8) runway();
            Core.camera.position.set(wall * tilesize, row * tilesize);
            if (!player.dead()) player.unit().set(150, 650);
            if (frame < 24) return;

            // Replay the identical ascent and descent twice, so every shadow
            // is compared to its own unoccluded disc, including the gait offset.
            int index = (frame - 24) / 36, tick = (frame - 24) % 36;
            if (tick == 0) spawn(index);
            if (tick == 4) prepare();
            if (tick < 7 || (tick - 7) % 3 != 0) return;
            int sample = (tick - 7) / 3, phase = sample % poses.length;
            if (sample < poses.length) {
                stock[phase] = map();
                height[phase] = unit.elevation;
            } else {
                measure(phase);
            }
            if (phase + 1 < poses.length) {
                pose(phase + 1);
            } else if (sample < poses.length) {
                Core.settings.put(rays, true);
                pose(0);
            } else {
                verify();
                type.lightRadius = originalRadius;
                unit.remove();
                Core.settings.put(rays, false);
                if (index == types.length - 1) {
                    System.out.println("[PASS] Nova, Pulsar, Quasar and Vela boost shadows, grounded Corvus");
                    System.exit(0);
                }
            }
        } catch (Throwable t) {
            if (type != null) type.lightRadius = originalRadius;
            t.printStackTrace();
            System.exit(1);
        }
    }
}
