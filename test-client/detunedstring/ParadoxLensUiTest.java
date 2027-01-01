package detunedstring;

import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.power.ImpactReactor;

import java.lang.reflect.Field;

import static mindustry.Vars.*;

/** Compares the same frozen world with and without the reactor's distortion pass. */
public class ParadoxLensUiTest extends ClientLauncher {
    private static final int center = 72;
    private static final float origin = center * tilesize;
    private static Fi dir;
    private int frame;
    private ImpactReactor reactor;
    private Field disabled;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1200;
        cfg.height = 800;
        new SdlApplication(new ParadoxLensUiTest(), cfg);
    }

    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    private void industrialPark(Tiles tiles) {
        for (int i = 0; i < tiles.width; i++) for (int j = 0; j < tiles.height; j++) {
            int x = Math.abs(i - center), y = Math.abs(j - center);
            var floor = x + y <= 6 ? Blocks.metalFloor3 : x % 8 == 0 || y % 8 == 0 ? Blocks.darkPanel3 :
                x % 8 == 1 || y % 8 == 1 ? Blocks.darkPanel2 : Blocks.darkPanel1;
            tiles.set(i, j, new Tile(i, j, floor, Blocks.air, Blocks.air));
        }
        tiles.getn(8, 8).setBlock(Blocks.coreShard, Team.sharded);
        // Long, straight, contrasting pipes and belts make an offset or flipped screen copy visible.
        for (int x = -40; x <= 64; x++) for (int y = -24; y <= 24; y++) {
            if (Math.abs(x) <= 1 && Math.abs(y) <= 1) continue;
            var tile = tiles.getn(center + x, center + y);
            if (x % 8 == 0) {
                tile.setBlock(y % 8 == 0 ? Blocks.liquidRouter : Blocks.pulseConduit, Team.sharded, y < 0 ? 1 : 3);
                tile.build.liquids.set(Liquids.cryofluid, tile.block().liquidCapacity);
            } else if (y % 8 == 0) {
                tile.setBlock(Blocks.titaniumConveyor, Team.sharded, x < 0 ? 0 : 2);
            }
        }
        for (int x = -36; x <= 60; x += 8) for (int y = -20; y <= 20; y += 8) {
            var tile = tiles.getn(center + x, center + y);
            if ((Math.abs(x) + Math.abs(y)) % 16 == 8) {
                tile.setBlock(Blocks.liquidTank, Team.sharded);
                tile.build.liquids.set(Liquids.cryofluid, tile.block().liquidCapacity);
            } else {
                tile.setBlock(Blocks.batteryLarge, Team.sharded);
                tile.build.power.status = 1f;
            }
            for (int i : new int[]{-2, 2}) for (int j : new int[]{-2, 2}) {
                tiles.getn(center + x + i, center + y + j).setBlock(Blocks.titaniumWall, Team.sharded);
            }
        }
        tiles.getn(center, center).setBlock(reactor, Team.sharded);
    }

    private void start() throws Exception {
        var lens = mods.locateMod("detuned-string").loader.loadClass("detunedstring.graphics.ParadoxLens");
        disabled = lens.getDeclaredField("disabled");
        disabled.setAccessible(true);
        check(!disabled.getBoolean(null), "lens disabled at startup");
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Paradox"));
        state.rules = new Rules();
        state.rules.canGameOver = state.rules.waves = state.rules.pvpAutoPause = false;
        reactor = (ImpactReactor)content.block("detuned-string-paradox-reactor");
        world.loadGenerator(center * 2, center * 2, this::industrialPark);
        player.team(Team.sharded);
        logic.play();
        Time.setDeltaProvider(() -> 1f);
        Core.settings.put("detach-camera", true);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("fpscap", 0);
        ui.hudfrag.shown = false;
        renderer.maxZoomInGame = 20f;
        renderer.setScale(2.25f);
        renderer.camerascale = 2.25f;
    }

    private void drawWorld() {
        if (renderer.pixelate) renderer.pixelator.drawPixelate();
        else renderer.draw();
    }

    /** Return the number of RGB changes in a world-space annulus, excluding the luminous center. */
    private int compare(String name, float scale, float shift, float inner, float outer) throws Exception {
        int w = Core.graphics.getWidth(), h = Core.graphics.getHeight();
        renderer.setScale(scale);
        renderer.camerascale = scale;
        Core.camera.width = w / scale;
        Core.camera.height = h / scale;
        Core.camera.position.set(origin + shift, origin);
        // Render both samples before the next simulation tick, with the same native DrawParts and Time.time.
        disabled.setBoolean(null, true);
        drawWorld(); // refresh the visible tile list and render targets after changing zoom
        drawWorld();
        var before = ScreenUtils.getFrameBufferPixels(0, 0, w, h, false);
        ScreenUtils.saveScreenshot(dir.child(name + "-before.png"));
        disabled.setBoolean(null, false);
        drawWorld();
        check(!disabled.getBoolean(null), name + " shader failed");
        var after = ScreenUtils.getFrameBufferPixels(0, 0, w, h, false);
        ScreenUtils.saveScreenshot(dir.child(name + ".png"));
        if (name.equals("active") || name.equals("edge-bloom")) {
            // Above the central band of the disk, the event horizon must hide the floor even with bloom.
            int x = Math.round(w * .5f - shift * scale), y = Math.round(h * .5f + (name.equals("active") ? 1f : 18f) * scale);
            int p = (y * w + x) * 4;
            for (int c = 0; c < 3; c++) check((after[p + c] & 255) < 48, name + " exposed the centre under the black hole");
        }
        int changed = 0, outside = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int p = (y * w + x) * 4, delta = 0;
            for (int i = p; i < p + 3; i++) delta += Math.abs((before[i] & 255) - (after[i] & 255));
            if (delta < 32) continue;
            float dx = (x + 0.5f - w * 0.5f) / scale + shift, dy = (y + 0.5f - h * 0.5f) / scale;
            float r2 = dx * dx + dy * dy;
            if (r2 > outer * outer) outside++;
            else if (r2 >= inner * inner) changed++;
        }
        System.out.println(name + ": changed=" + changed + " outside=" + outside);
        check(outside < 20, name + " changed distant pixels");
        return changed;
    }

    private void exercise() throws Exception {
        renderer.pixelate = false;
        renderer.toggleBloom(false);
        var build = (ImpactReactor.ImpactReactorBuild)world.build(center, center);
        build.warmup = 0f;
        check(compare("cold", 15f, 0f, 0f, 14f) < 20, "cold reactor distorted the scene");
        build.warmup = build.productionEfficiency = 1f;
        build.totalProgress = 70f;
        check(compare("active", 15f, 0f, 2f, 14f) > 200, "operating reactor has no local lens");

        // Isolate the real destruction bullet without triggering collateral explosions in the test pattern.
        world.tile(center, center).setAir();
        var hole = reactor.destroyBullet.create(null, Team.derelict, origin, origin, 0f);
        check(hole.lifetime == 300f && hole.type.splashDamageRadius == 152f, "native collapse parameters");
        hole.time = hole.lifetime * 0.52f;
        int peak = compare("collapse", 2.25f, 0f, 75f, 175f);
        check(peak > 1500, "collapse did not distort the surrounding structures");
        renderer.enableEffects = false;
        check(compare("effects-off", 2.25f, 0f, 0f, 175f) == 0, "lens ignored the effects setting");
        renderer.enableEffects = true;
        renderer.pixelate = true;
        check(compare("pixelated", 2f, 0f, 75f, 175f) > 1500, "lens missing from the pixelation buffer");
        renderer.pixelate = false;
        hole.time = hole.lifetime * 0.99f;
        check(compare("contract", 2.25f, 0f, 75f, 175f) < peak / 10, "lens failed to contract");
        renderer.toggleBloom(true);
        check(renderer.bloom != null, "bloom unavailable");
        hole.time = hole.lifetime * 0.52f;
        float shift = Core.graphics.getWidth() / 4.5f - 20f;
        check(compare("edge-bloom", 2.25f, shift, 75f, 175f) > 500, "lens clipped at the viewport edge");
        System.out.println("[PASS] Reactor warmup, collapse, effects toggle, pixelation, contraction, viewport clipping and bloom");
    }

    @Override
    public void update() {
        try {
            super.update();
            if (!clientLoaded || ++frame < 8) return;
            if (frame == 8) start();
            if (frame < 24 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (!player.dead()) player.unit().set(64f, 64f);
            Core.camera.position.set(origin, origin);
            if (frame == 60) {
                exercise();
                System.exit(0);
            }
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
