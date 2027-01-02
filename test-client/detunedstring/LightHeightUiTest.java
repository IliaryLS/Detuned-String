package detunedstring;

import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.gl.FrameBuffer;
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
import mindustry.graphics.Layer;
import mindustry.world.Tile;
import mindustry.world.blocks.power.LightBlock;
import mindustry.world.blocks.power.LightBlock.LightBuild;

import static mindustry.Vars.*;

/** Keep the same native light disc while varying only its layer, elevation and position. */
public class LightHeightUiTest extends ClientLauncher {
    private static final String rays = "detuned-string-light-rays";
    private static final int wall = 64, row = 50, west = wall - 4, east = wall + 4;
    private static final float radius = 100f;
    private static Fi dir;
    private int frame;
    private FrameBuffer buffer;
    private Unit plane;
    private float originalRadius, originalLayer;
    private boolean originalLow, originalWobble;
    private byte[] stock, uncached;
    private float lamp, ground, rising, low, high, other;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 800;
        new SdlApplication(new LightHeightUiTest(), cfg);
    }

    private void check(boolean ok, String why) {
        if (!ok) throw new AssertionError("frame " + frame + " " + why);
    }

    private void runway() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Overflight"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.lighting = true;
        state.rules.unitLight = true;
        state.rules.ambientLight.set(.055f, .08f, .17f, .80f);
        state.rules.unitCap = 20;
        world.loadGenerator(128, 104, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                tiles.set(x, y, new Tile(x, y, Blocks.metalFloor, Blocks.air, Blocks.air));
            }
            tiles.getn(19, 77).setBlock(Blocks.coreShard, Team.sharded);
            tiles.getn(wall, row).setBlock(Blocks.titaniumWall, Team.sharded);
            tiles.getn(west, row).setBlock(Blocks.illuminator, Team.sharded);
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
    }

    private void light() {
        var source = (LightBuild)world.build(west, row);
        var block = (LightBlock)source.block;
        source.color = UnitTypes.zenith.lightColor.rgba();
        source.smoothTime = radius / block.lightRadius;
        source.efficiency = source.power.status = UnitTypes.zenith.lightOpacity / block.brightness;
    }

    private void replaceLamp() {
        world.tile(west, row).setAir();
        var type = UnitTypes.zenith;
        originalLayer = type.flyingLayer;
        originalLow = type.lowAltitude;
        originalRadius = type.lightRadius;
        originalWobble = type.wobble;
        type.lightRadius = radius;
        type.wobble = false;
        plane = type.spawn(Team.sharded, west * tilesize, row * tilesize);
        if (plane.isCommandable()) plane.command().setStance(UnitStance.holdFire);
        state.set(State.playing);
    }

    private void restore() {
        if (plane == null) return;
        plane.type.flyingLayer = originalLayer;
        plane.type.lowAltitude = originalLow;
        plane.type.lightRadius = originalRadius;
        plane.type.wobble = originalWobble;
    }

    private void pose(boolean lower, float elevation) {
        // UnitType.init resolves the flag to a layer just once, at load time.
        plane.type.lowAltitude = lower;
        plane.type.flyingLayer = lower ? Layer.flyingUnitLow : Layer.flyingUnit;
        plane.elevation = elevation;
        plane.rotation = 0f;
        plane.vel.setZero();
        plane.set(west * tilesize, row * tilesize);
    }

    private byte[] shot(String name) {
        check(state.isPaused() && renderer.lights.enabled() && !buffer.isBound(), "native lighting unavailable");
        ScreenUtils.saveScreenshot(dir.child("height-" + name + ".png"));
        buffer.begin();
        try {
            return ScreenUtils.getFrameBufferPixels(0, 0, buffer.getWidth(), buffer.getHeight(), false);
        } finally {
            buffer.end();
        }
    }

    // Average the two rows straddling the wall's centreline on the 1/4-size light map.
    private float alpha(byte[] map, float x) {
        var p = Core.camera.project(x * tilesize, row * tilesize);
        int w = buffer.getWidth(), h = buffer.getHeight();
        int px = (int)(p.x * w / Core.graphics.getWidth()), py = Math.round(p.y * h / Core.graphics.getHeight());
        check(px >= 0 && px < w && py > 0 && py < h, "sample outside light buffer");
        int i = (py * w + px) * 4 + 3;
        return ((map[i] & 255) + (map[i - 4 * w] & 255)) / 510f;
    }

    private float length(String name, int side) {
        var image = shot(name);
        float reach = 0f, equivalent = 0f;
        // A clear radial gradient would look like a shadow in absolute alpha.
        // Normalise each point by the same emitter with ray tracing off.
        // On the return leg the source is mirrored about the wall.
        for (int i = 0; i < 60; i++) {
            float d = .5f + (i + .5f) * .1f;
            float ref = alpha(stock, wall + d);
            if (ref < .04f) break;
            float loss = Math.max(0f, 1f - alpha(image, wall + side * d) / ref);
            equivalent += .1f * loss;
            if (loss >= .25f) reach = (i + 1) * .1f;
        }
        float near = alpha(image, wall - side * 1.05f), far = alpha(image, wall + side * 1.05f);
        float layer = plane == null ? Layer.block : plane.elevation > .5f ? plane.type.flyingLayer : plane.type.groundLayer;
        System.out.printf("[HEIGHT] %s layer=%.0f elevation=%.2f reach25=%.2f equivalent=%.3f near=%.3f far=%.3f%n",
            name, layer, plane == null ? 0f : plane.elevation, reach, equivalent, near, far);
        check(near > .18f, "lost light on source side " + name);
        return equivalent;
    }

    // Compare the first (live) frame with an atlas hit in the same paused pose.
    private void compare(String label) {
        byte[] cached = shot("cached-" + label);
        int error = 0, outside = 0;
        for (int i = 3; i < cached.length; i += 4) {
            int difference = Math.abs((cached[i] & 255) - (uncached[i] & 255));
            error += difference;
            if (difference > 4) outside++;
        }
        float mean = error * 4f / cached.length;
        System.out.printf("[CACHE] %s mean-alpha-error=%.5f over-four=%d%n", label, mean, outside);
        check(mean < .15f && outside < cached.length / 2000, "lamp occlusion drift at " + label);
    }

    private void crossing() {
        var map = shot("cross");
        float left = alpha(map, wall - 1.05f), right = alpha(map, wall + 1.05f);
        System.out.printf("[HEIGHT] crossing x=%.2f west=%.3f east=%.3f%n", plane.x / tilesize, left, right);
        check(left > .16f && right > .16f, "aircraft blocked its own light over the wall");
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded || ++frame < 8) return;
            if (frame < 22 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (frame == 8) runway();
            Core.camera.position.set(wall * tilesize, row * tilesize);
            if (!player.dead()) player.unit().set(150, 650);
            switch (frame) {
                case 36 -> {
                    state.set(State.paused);
                    light();
                }
                case 40 -> {
                    stock = shot("lamp-stock");
                    Core.settings.put(rays, true);
                }
                case 41 -> uncached = shot("live-ground");
                case 44 -> {
                    compare("ground");
                    lamp = length("lamp", 1);
                    Core.settings.put(rays, false);
                    replaceLamp();
                }
                case 48 -> {
                    state.set(State.paused);
                    pose(true, 0f);
                }
                case 52 -> {
                    var unit = shot("stock");
                    check(Math.abs(alpha(unit, wall + 1.05f) - alpha(stock, wall + 1.05f)) < .025f, "unmatched stock lamps");
                    stock = unit;
                    Core.settings.put(rays, true);
                }
                case 56 -> {
                    ground = length("ground", 1);
                    pose(true, .60f);
                }
                case 60 -> {
                    rising = length("rising", 1);
                    pose(true, 1f);
                }
                case 64 -> {
                    low = length("low", 1);
                    pose(false, 1f);
                }
                case 68 -> {
                    high = length("high", 1);
                    pose(true, 1f);
                }
                case 84 -> crossing();
                case 104 -> {
                    other = length("east", -1);
                    Core.settings.put(rays, false);
                }
                case 108 -> {
                    var clear = shot("east-stock");
                    check(Math.abs(alpha(clear, wall - 1.05f) - alpha(stock, wall + 1.05f)) < .025f, "stock light not restored");
                    check(lamp > 1f && Math.abs(lamp - ground) < .25f, "ground source mismatch");
                    check(ground > low && rising > low + .05f, "no shortening with elevation");
                    check(low > high + .05f, "no shortening with higher flight layer");
                    check(Math.abs(other - low) < .25f && other > .05f, "shadow did not swap sides");
                    Core.settings.put(rays, true);
                    pose(false, 1f);
                    world.tile(wall, row).setBlock(Blocks.daciteWall);
                }
                case 112 -> {
                    float rock = length("rock", 1);
                    check(rock > high + .2f, "a taller cliff must block more of the same light");
                    world.tile(wall, row).setBlock(Blocks.titaniumWall, Team.sharded);
                    world.tile(west, row).setBlock(Blocks.illuminator, Team.sharded);
                    light();
                }
                case 116 -> {
                    float together = length("overlap", 1);
                    check(Math.abs(high - together) < .25f, "ground lamp swallowed a co-located aircraft light");
                    state.rules.unitLight = false;
                }
                case 120 -> {
                    check(Math.abs(length("lamp-only", 1) - lamp) < .25f, "ground lamp inherited aircraft height");
                    plane.set((wall + 2.5f) * tilesize, row * tilesize);
                }
                case 124 -> {
                    byte[] airborne = shot("lit-above-wall");
                    float wing = alpha(airborne, wall + 2.5f), floor = alpha(airborne, wall + 5f);
                    System.out.printf("[HEIGHT] unlit aircraft above wall=%.3f shaded floor=%.3f%n", wing, floor);
                    check(wing > .15f && floor < .05f, "ground lamp must reach the aircraft but not the floor behind it");
                    plane.elevation = 0f;
                }
                case 128 -> {
                    check(alpha(shot("landed-behind-wall"), wall + 2.5f) < .05f, "stale airframe mask");
                    Core.settings.put(rays, false);
                    pose(true, 1f);
                    plane.set((wall + 2.5f) * tilesize, row * tilesize);
                }
                case 132, 140 -> Core.settings.put(rays, true);
                case 133, 141 -> uncached = shot("live-air-" + frame);
                case 136 -> {
                    compare("low");
                    Core.settings.put(rays, false);
                    pose(false, 1f);
                    plane.set((wall + 2.5f) * tilesize, row * tilesize);
                }
                case 144 -> {
                    compare("high");
                    // Verify natural-terrain R2 SDF smoothness when hovering right next to a StaticWall edge
                    // (zero concentric dark-arc gaps) and that building edits do not rebuild the terrain SDF.
                    world.tile(wall, row).setBlock(Blocks.daciteWall);
                    state.rules.unitLight = true;
                    pose(false, 1f);
                    plane.set((wall - 0.1f) * tilesize, row * tilesize);
                }
                case 148 -> {
                    byte[] cliff = shot("cliff-edge");
                    // Sample radially east of the cliff edge: shadows must vary smoothly without bright gaps between dark rings.
                    float prev = alpha(cliff, wall + 0.6f);
                    int dips = 0;
                    for (int k = 1; k <= 24; k++) {
                        float cur = alpha(cliff, wall + 0.6f + k * 0.12f);
                        if (k > 2 && cur < prev - 0.08f) dips++;
                        prev = cur;
                    }
                    System.out.printf("[TERRAIN-SDF] cliff-edge dips=%d%n", dips);
                    check(dips == 0, "concentric ray-marching ring dip near natural terrain wall: " + dips);
                    if (mods.locateMod("detuned-string") == null) {
                        Object graphics = Reflect.get(mods.locateMod("detuned-string-lighting").main, "renderer");
                        Object rayObj = Reflect.get(graphics, "rays");
                        Object sdf = Reflect.get(rayObj, "terrain");
                        int before = Reflect.get(sdf, "rebuilds");
                        world.tile(wall + 8, row + 8).setBlock(Blocks.titaniumWall, Team.sharded);
                        world.tile(wall + 8, row + 8).setAir();
                        int after = Reflect.get(sdf, "rebuilds");
                        System.out.printf("[TERRAIN-SDF] rebuilds before=%d after=%d%n", before, after);
                        check(before == after, "building edit triggered natural terrain SDF rebuild");
                    }
                    restore();
                    System.out.println("[PASS] Ground light, takeoff, flight layers, wall crossing, roof height, overlapping lamps, airborne receivers and natural-terrain SDF");
                    System.exit(0);
                }
            }
            // Advance exactly one quarter tile per draw. Read the completed frame
            // over the centre of the wall before placing the plane for the next.
            if (frame >= 68 && frame < 100) plane.set((west + .25f * (frame - 67)) * tilesize, row * tilesize);
        } catch (Throwable t) {
            restore();
            t.printStackTrace();
            System.exit(1);
        }
    }
}
