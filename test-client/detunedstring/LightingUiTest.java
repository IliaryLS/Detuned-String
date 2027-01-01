package detunedstring;

import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.Pixmap;
import arc.graphics.Texture;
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
import mindustry.game.Team;
import mindustry.gen.Unit;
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
    private byte[] baseline;
    private Color outline;
    private TextureRegion originalMask;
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

    // On a paused frame, changing just the outline isolates the reflection from
    // the oblique stock shadow. A shadow-based offset would move it 12 units left.
    private void tint() {
        baseline = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        outline = UnitTypes.zenith.outlineColor;
        UnitTypes.zenith.outlineColor = Color.magenta;
    }

    private void checkMirror(Unit u, boolean ice) {
        UnitTypes.zenith.outlineColor = outline;
        byte[] pixels = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        int count = 0, outside = 0;
        double dx = 0, dy = 0;
        for (int i = 0; i < pixels.length; i += 4) {
            if ((pixels[i] & 255) - (baseline[i] & 255) < 8 ||
                (pixels[i+2] & 255) - (baseline[i+2] & 255) < 8) continue;
            var p = Core.camera.unproject(i / 4 % width + 0.5f, i / 4 / width + 0.5f);
            var tile = world.tileWorld(p.x, p.y);
            var floor = tile.floor();
            if (ice ? floor != Blocks.ice && floor != Blocks.redIce && floor != Blocks.iceSnow :
                !floor.isLiquid) outside++;
            dx += p.x - u.x;
            dy += p.y - u.y;
            count++;
        }
        System.out.printf("Mirror ice=%s pixels=%d outside=%d dx=%.2f dy=%.2f%n",
            ice, count, outside, dx / count, dy / count);
        check(count > 500 && outside == 0 && Math.abs(dx / count) < u.hitSize * 0.25 &&
            dy / count < -u.hitSize * 0.4, "outline colour or mirror direction");
    }

    // A fixed, asymmetric test mask isolates the nose, including at diagonal
    // headings where flipping world Y sends it to the wrong side of the centre.
    private void markNose() {
        plane = unit(UnitTypes.zenith, 64, 23, 315);
        originalMask = plane.type.shadowRegion;
        Pixmap pixels = new Pixmap(128, 128);
        pixels.fillRect(56, 16, 16, 16, Color.white.rgba());
        marker = new Texture(pixels);
        pixels.dispose();
        plane.type.shadowRegion = new TextureRegion(marker);
    }

    private void checkNose() {
        byte[] pixels = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        plane.type.outlineColor = outline;
        float reach = 40f * plane.type.shadowRegion.scl();
        plane.type.shadowRegion = originalMask;
        marker.dispose();
        double x = 0, y = 0;
        int n = 0;
        for (int i = 0; i < pixels.length; i += 4) {
            if ((pixels[i] & 255) - (baseline[i] & 255) < 8) continue;
            var p = Core.camera.unproject(i / 4 % width + 0.5f, i / 4 / width + 0.5f);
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

    @Override
    public void update() {
        try {
            super.update();
            if (!clientLoaded) return;
            frame++;
            if (frame >= 8 && frame < 22 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (frame >= 8) {
                Core.camera.position.set(64 * tilesize, (frame < 51 ? 52 : 23) * tilesize);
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
                }
                case 49 -> tint();
                case 50 -> {
                    checkMirror(overIce, true);
                    Core.settings.put("detuned-string-reflections", true);
                }
                case 51 -> {
                    state.set(State.playing);
                    Core.settings.put("animatedwater", false);
                    ship = unit(UnitTypes.risso, 57, 23, 18);
                    plane = unit(UnitTypes.zenith, 71, 23, 205);
                }
                case 68 -> state.set(State.paused);
                case 70 -> tint();
                case 71 -> {
                    checkMirror(plane, false);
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
                case 375 -> tint();
                case 376 -> {
                    checkNose();
                    System.out.println("[PASS] Lighting, ice and vanilla wrecks");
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
