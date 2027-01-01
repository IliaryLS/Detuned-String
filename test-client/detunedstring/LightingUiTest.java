package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.Pixmap;
import arc.graphics.Texture;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.ai.UnitStance;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.core.GameState.State;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;

import static mindustry.Vars.*;

/** Stock client and sprites, with either the client-only mod or both jars installed. */
public class LightingUiTest extends ClientLauncher {
    private static final String lighting = "detuned-string-lighting", iceKey = "detuned-string-ice-reflections";
    private static final int width = 1280, height = 800;
    private static Fi dir;
    private int frame;
    private byte[] on, off, sinking;
    private Unit ship, plane, overIce;
    private Unit probe;
    private byte[] baseline, black;
    private Color outline, matte;
    private TextureRegion originalMask, originalBody;
    private Texture marker;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = width;
        cfg.height = height;
        new SdlApplication(new LightingUiTest(), cfg);
    }

    private void check(boolean ok, String why) {
        if (!ok) throw new AssertionError("frame " + frame + " " + why);
    }

    private void installation() {
        boolean both = Boolean.getBoolean("lighting.both");
        var effects = mods.locateMod(lighting);
        check(effects != null && effects.meta.hidden && !effects.hasContentErrors(), "client-only mod");
        var full = mods.locateMod("detuned-string");
        check((full != null) == both, "wrong jars");
        check(!mods.getModStrings().contains(s -> s.startsWith(lighting + ":")), "required by multiplayer");
        content.each(c -> check(c.isVanilla() || c.minfo.mod == full, "unexpected mod content " + c));
        check((content.unit("detuned-string-skim") != null) == both, "full mod content");
        var categories = ui.settings.getCategories().select(c -> c.name.equals("光影"));
        check(categories.size == 1, "lighting categories: " + categories.size);
        var settings = categories.first().table.getSettings();
        check(settings.count(s -> iceKey.equals(s.name)) == 1 && Boolean.TRUE.equals(Core.settings.getDefault(iceKey)),
            "ice control and default");
    }

    private Block floor(int x, int y) {
        int shore = 47 + Math.round(Mathf.sin(x * 0.63f));
        if (y < shore) return y < shore - 2 ? Blocks.deepwater : Blocks.water;
        if (y > 57 + Math.round(1.5f * Mathf.sin(x * 0.48f))) return Blocks.snow;
        int edge = Math.round(1.4f * Mathf.sin(y * 0.55f));
        return x < 59 + edge ? Blocks.ice : x < 69 - edge ? Blocks.redIce : Blocks.iceSnow;
    }

    private Unit unit(UnitType type, float x, float y, float heading) {
        Unit u = type.spawn(Team.sharded, x * tilesize, y * tilesize);
        u.rotation = heading;
        if (u.isCommandable()) u.command().setStance(UnitStance.holdFire);
        return u;
    }

    private void inlet() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Ice shelf"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.unitCap = 100;
        world.loadGenerator(128, 104, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                var rock = y > 59 && Math.abs(x - 64) > 10 + (62 - y);
                tiles.set(x, y, new Tile(x, y, floor(x, y), Blocks.air, rock ? Blocks.snowWall : Blocks.air));
            }
            tiles.getn(19, 77).setBlock(Blocks.coreShard, Team.sharded);
            tiles.getn(54, 55).setBlock(Blocks.ripple, Team.sharded);
            tiles.getn(74, 56).setBlock(Blocks.cyclone, Team.sharded);
            for (int x : new int[]{50, 51, 52, 56, 57, 72, 76, 77, 78}) {
                tiles.getn(x, x < 60 ? 54 : 55).setBlock(Blocks.titaniumWall, Team.sharded);
            }
        });
        player.team(Team.sharded);
        logic.play();
        Time.setDeltaProvider(() -> 1f);
        Core.settings.put("detach-camera", true);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("screenshake", 0);
        Core.settings.put("fpscap", 0);
        Core.settings.put("animatedwater", true);
        Core.settings.put("detuned-string-reflections", true);
        Core.settings.put("detuned-string-side-shadows", true);
        Core.settings.put(iceKey, true);
        ui.hudfrag.shown = false;
        renderer.setScale(5f);
        renderer.camerascale = renderer.getScale();
        Events.run(EventType.Trigger.draw, this::drawMatte);
        overIce = unit(UnitTypes.zenith, 55, 51, 23);
        unit(UnitTypes.antumbra, 65, 54, 322);
        unit(UnitTypes.scepter, 73, 51, 224);
        unit(UnitTypes.horizon, 77, 50, 326);
        unit(UnitTypes.flare, 59, 60, 324);
        unit(UnitTypes.risso, 67, 44, 12);
    }

    private byte[] shot(String name) {
        ScreenUtils.saveScreenshot(dir.child(name + ".png"));
        return ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
    }

    private boolean changed(byte[] a, byte[] b, int i) {
        return a[i] != b[i] || a[i + 1] != b[i + 1] || a[i + 2] != b[i + 2];
    }

    private void icePixels() {
        var later = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        int ice = 0, red = 0, frosty = 0, outside = 0, moving = 0, fixed = 0;
        for (int i = 0; i < on.length; i += 4) {
            if (!changed(on, off, i)) continue;
            var p = Core.camera.unproject(i / 4 % width + 0.5f, i / 4 / width + 0.5f);
            var floor = world.tileWorld(p.x, p.y).floor();
            if (floor == Blocks.ice) ice++;
            else if (floor == Blocks.redIce) red++;
            else if (floor == Blocks.iceSnow) frosty++;
            else outside++;
            // Keep engine flames and animated sprites out of the static wall sample.
            if (p.x < 58 * tilesize && p.y > 53 * tilesize) {
                fixed++;
                if (changed(on, later, i)) moving++;
            }
        }
        System.out.printf("Ice pixels ice=%d red=%d iceSnow=%d outside=%d moving=%d/%d%n",
            ice, red, frosty, outside, moving, fixed);
        check(ice > 100 && red > 100 && frosty > 100 && outside == 0, "ice reflections or clipping");
        check(fixed > 30 && moving == 0, "waves on still ice");
    }

    // Place a matte between the stock diagonal shadow and our reflection.
    // This isolates the latter even when the original shadow region changes.
    private void drawMatte() {
        if (matte == null) return;
        float z = Draw.z();
        Draw.z(Math.min(Layer.darkness, probe.type.flyingLayer - 1f) + 0.005f);
        Draw.color(matte);
        Fill.rect(probe.x, probe.y - drop(), 20f, 20f);
        Draw.reset();
        Draw.z(z);
    }

    private float drop() {
        return 0.47f * probe.hitSize + 9f * probe.elevation;
    }

    private void probeBody(Unit u) {
        probe = u;
        outline = u.type.outlineColor;
        originalMask = u.type.shadowRegion;
        originalBody = u.type.region;
        // A green square would be unmistakable if the renderer sampled RGB.
        Pixmap pixels = new Pixmap(40, 40);
        pixels.fillRect(8, 8, 24, 24, Color.green.rgba());
        marker = new Texture(pixels);
        pixels.dispose();
        u.type.region = new TextureRegion(marker);
        matte = Color.black;
    }

    private void changeShadow() {
        baseline = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        probe.type.outlineColor = Color.magenta;
        probe.type.shadowRegion = Core.atlas.white();
    }

    private void whiteMatte() {
        black = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        matte = Color.white;
    }

    private void checkMirror(boolean ice) {
        byte[] white = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        probe.type.outlineColor = outline;
        probe.type.shadowRegion = originalMask;
        probe.type.region = originalBody;
        matte = null;
        marker.dispose();

        // Black gives a*C, white gives a*C + 255*(1-a). Recover C without
        // assuming a particular opacity, gloss gradient or filter strength.
        int count = 0, drift = 0, outside = 0;
        double dx = 0, dy = 0, opacity = 0, r = 0, g = 0, b = 0;
        for (int i = 0; i < black.length; i += 4) {
            var p = Core.camera.unproject(i / 4 % width + 0.5f, i / 4 / width + 0.5f);
            if (Math.abs(p.x - probe.x) > 6f || Math.abs(p.y - probe.y + drop()) > 5f) continue;
            if (changed(baseline, black, i)) drift++;
            int a = 255 - (white[i] & 255) + (black[i] & 255);
            if (a < 36 || (black[i] & 255) < 12) continue;
            var floor = world.tileWorld(p.x, p.y).floor();
            if (ice ? floor != Blocks.ice : !floor.isLiquid) outside++;
            opacity += a;
            r += black[i] & 255;
            g += black[i+1] & 255;
            b += black[i+2] & 255;
            dx += p.x - probe.x;
            dy += p.y - probe.y;
            count++;
        }
        r *= 255 / opacity;
        g *= 255 / opacity;
        b *= 255 / opacity;
        System.out.printf("Mirror ice=%s pixels=%d changed=%d outside=%d dx=%.2f dy=%.2f rgb=%.1f/%.1f/%.1f%n",
            ice, count, drift, outside, dx / count, dy / count, r, g, b);
        check(count > 400 && count < 1400 && outside == 0 && drift == 0, "body mask, outline or shadow dependence");
        check(Math.abs(dx / count) < 1.5 && Math.abs(dy / count + drop()) < 1.5, "vertical reflection offset");
        check(Math.abs(r - 152) < 5 && Math.abs(g - 154) < 5 && Math.abs(b - 164) < 5, "underside grey");
    }

    // A fixed, asymmetric test mask isolates the nose, including at diagonal
    // headings where flipping world Y sends it to the wrong side of the centre.
    private void markNose() {
        plane = unit(UnitTypes.zenith, 64, 23, 315);
        originalBody = plane.type.region;
        originalMask = plane.type.shadowRegion;
        plane.type.shadowRegion = Core.atlas.white();
        Pixmap pixels = new Pixmap(128, 128);
        pixels.fillRect(56, 16, 16, 16, Color.white.rgba());
        marker = new Texture(pixels);
        pixels.dispose();
        plane.type.region = new TextureRegion(marker);
    }

    private void checkNose() {
        byte[] pixels = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        float reach = 40f * plane.type.region.scl();
        plane.type.region = originalBody;
        plane.type.shadowRegion = originalMask;
        Core.settings.put("detuned-string-reflections", true);
        marker.dispose();
        double x = 0, y = 0;
        int n = 0;
        for (int i = 0; i < pixels.length; i += 4) {
            if (Math.abs((pixels[i] & 255) - (baseline[i] & 255)) < 8) continue;
            var p = Core.camera.unproject(i / 4 % width + 0.5f, i / 4 / width + 0.5f);
            if (!p.within(plane.x, plane.y, 40f)) continue;
            x += p.x - plane.x;
            y += p.y - plane.y;
            n++;
        }
        double dx = x / n, dy = y / n + 0.47f * plane.hitSize + 9f * plane.elevation;
        System.out.printf("Nose angle=%.1f dx=%.2f dy=%.2f pixels=%d%n", plane.rotation, dx, dy, n);
        check(n > 50 && Math.abs(dx - reach * Mathf.cosDeg(plane.rotation)) < 1.5 &&
            Math.abs(dy - reach * Mathf.sinDeg(plane.rotation)) < 1.5, "mirrored aircraft heading");
    }

    private void wreckPixels() {
        var calm = shot("sea-clear");
        int left = 0, right = 0;
        for (int i = 0; i < calm.length; i += 4) {
            if (!changed(calm, sinking, i)) continue;
            var p = Core.camera.unproject(i / 4 % width + 0.5f, i / 4 / width + 0.5f);
            if (p.within(57 * tilesize, 23 * tilesize, 12f)) left++;
            if (p.within(71 * tilesize, 23 * tilesize, 20f)) right++;
        }
        System.out.printf("Sinking pixels risso=%d zenith=%d%n", left, right);
        check(left > 100 && right > 100, "missing sinking hull");
    }

    // Reproduce the Acropolis / world-message diagonal in the shoreline report.
    // The octagonal large power node supplies a second, wider cut corner.
    private void shapeScene() {
        plane.remove();
        for (int x = 48; x <= 80; x++) for (int y = 13; y <= 33; y++) {
            world.tile(x, y).setFloor(Blocks.metalFloor3.asFloor());
        }
        renderer.maxZoom = renderer.maxZoomInGame = 10f;
        renderer.setScale(10f);
        renderer.camerascale = renderer.getScale();
        Core.settings.put("detuned-string-shadow-length", 100);
        Core.settings.put("detuned-string-solar-shadows", false);
    }

    // Sample just inside the far edge of a cast shadow. Offsets are measured
    // in original sprite pixels from the lower left of the projected icon.
    private float darkness(byte[] cast, Tile caster, float x, float y) {
        float reach = Math.min(200, 48 + caster.block().size * 32) / 125f;
        float half = caster.block().size * 0.5f;
        float wx = caster.drawx() + (x / 32f - half - reach * 12f / 13f) * tilesize;
        float wy = caster.drawy() + (y / 32f - half - reach) * tilesize;
        var p = Core.camera.project(wx, wy);
        int px = Math.round(p.x), py = Math.round(p.y);
        check(px >= 2 && px < width - 1 && py >= 2 && py < height - 1, "offscreen contour probe");
        int before = 0, after = 0;
        for (int j = py - 1; j <= py; j++) for (int i = px - 1; i <= px; i++) {
            for (int c = (j * width + i) * 4, n = c + 3; c < n; c++) {
                before += baseline[c] & 255;
                after += cast[c] & 255;
            }
        }
        return 1f - (float)after / before;
    }

    private void checkContours() {
        byte[] cast = shot("shadow-contours");
        Tile core = world.tile(67, 23), node = world.tile(60, 22);
        float gaps = 0f, teeth = 1f;
        for (int x : new int[]{59, 79, 113, 133}) gaps = Math.max(gaps, darkness(cast, core, x, 2.5f));
        for (int x : new int[]{37, 70, 96, 122, 155}) teeth = Math.min(teeth, darkness(cast, core, x, 2.5f));
        float bevel = Math.max(darkness(cast, node, 4, 4), darkness(cast, node, 60, 4));
        float middle = darkness(cast, node, 32, 4);
        System.out.printf("[CONTOURS] core gaps=%.3f teeth=%.3f node bevel=%.3f middle=%.3f%n",
            gaps, teeth, bevel, middle);
        check(gaps < 0.08f && teeth > 0.12f, "Acropolis shadow must keep four recessed slots");
        check(bevel < 0.08f && middle > 0.12f, "power node shadow must retain bevels");
    }

    @Override
    public void update() {
        try {
            super.update();
            if (!clientLoaded) return;
            frame++;
            if (frame >= 8 && frame < 22 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (frame >= 8) {
                Core.camera.position.set(64 * tilesize, (frame < 54 ? 52 : 23) * tilesize);
                if (!player.dead()) player.unit().set(150, 650);
            }
            switch (frame) {
                case 8 -> {
                    installation();
                    inlet();
                }
                case 37 -> state.set(State.paused);
                case 41 -> {
                    on = shot("ice-on");
                    Core.settings.put(iceKey, false);
                }
                case 44 -> {
                    off = shot("ice-off");
                    Core.settings.put(iceKey, true);
                    Time.setInternalTime(Time.getInternalTime() + 49);
                }
                case 48 -> {
                    icePixels();
                    // The tip of the reflection can reach the sea below the ice.
                    Core.settings.put("detuned-string-reflections", false);
                    probeBody(overIce);
                }
                case 49 -> changeShadow();
                case 50 -> whiteMatte();
                case 51 -> {
                    checkMirror(true);
                    Core.settings.put("detuned-string-reflections", true);
                    overIce.set(55 * tilesize, 49 * tilesize);
                }
                case 53 -> shot("ice-crossing");
                case 54 -> {
                    state.set(State.playing);
                    Core.settings.put("animatedwater", false);
                    ship = unit(UnitTypes.risso, 57, 23, 18);
                    plane = unit(UnitTypes.zenith, 71, 23, 205);
                }
                case 68 -> state.set(State.paused);
                case 69 -> probeBody(plane);
                case 70 -> changeShadow();
                case 71 -> whiteMatte();
                case 72 -> {
                    checkMirror(false);
                    state.set(State.playing);
                }
                case 75 -> {
                    shot("sea-before");
                    ship.kill();
                    plane.kill();
                }
                case 108 -> {
                    check(!ship.isAdded() && !plane.isAdded(), "units survived");
                    shot("sea-impact");
                }
                case 164 -> sinking = shot("sea-sink");
                case 370 -> {
                    wreckPixels();
                    markNose();
                }
                case 373 -> state.set(State.paused);
                case 375 -> {
                    baseline = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
                    Core.settings.put("detuned-string-reflections", false);
                }
                case 376 -> {
                    checkNose();
                    shapeScene();
                }
                case 380 -> {
                    baseline = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
                    world.tile(67, 23).setBlock(Blocks.coreAcropolis, Team.sharded);
                    world.tile(64, 20).setBlock(Blocks.worldMessage, Team.sharded);
                    world.tile(60, 22).setBlock(Blocks.powerNodeLarge, Team.sharded);
                    Core.settings.put("detuned-string-side-shadows", false);
                }
                case 384 -> {
                    shot("shadow-contours-stock");
                    Core.settings.put("detuned-string-side-shadows", true);
                }
                case 387 -> {
                    checkContours();
                    System.out.println("[PASS] Lighting, ice, vanilla wrecks and non-square building shadows");
                    System.exit(0);
                }
            }
            if (frame >= 75 && plane.isAdded()) plane.elevation = Math.min(plane.elevation, 0.035f);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
