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
import mindustry.entities.abilities.Ability;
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
    private float stockTrail;
    private boolean hiddenTrail;
    private Unit probe;
    private byte[] baseline, black, deck;
    private boolean coverNose;
    private Color outline, matte;
    private TextureRegion originalMask, originalBody, originalCell;
    private boolean originalDrawCell;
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
        ship = unit(UnitTypes.risso, 67, 44, 12);
    }

    // UnitType draws abilities just before WaterMove reads the two ribbon widths.
    private void probeTrail() {
        stockTrail = ship.type.trailScl;
        float engine = UnitTypes.zenith.trailScl;
        var previous = ship.abilities;
        ship.abilities = java.util.Arrays.copyOf(previous, previous.length + 1);
        ship.abilities[previous.length] = new Ability() {
            @Override public void draw(Unit u) {
                hiddenTrail = u.type.trailScl == 0f && UnitTypes.zenith.trailScl == engine;
                u.abilities = previous;
            }
        };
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

    // The matte goes underneath the reflection. The opaque test deck goes
    // above it, at the same depth as the ship in the scene.
    private void drawMatte() {
        if (matte == null && !coverNose) return;
        float z = Draw.z();
        if (coverNose) {
            Draw.z(ship.type.groundLayer);
            Draw.color(Color.green);
            Fill.rect(plane.x, plane.y - 0.47f * plane.hitSize - 9f * plane.elevation, 28f, 28f);
        } else {
            Draw.z(Layer.debris - 0.71f);
            Draw.color(matte);
            Fill.rect(probe.x, probe.y - drop(), 20f, 20f);
        }
        Draw.reset();
        Draw.z(z);
    }

    private float drop() {
        return (probe.type.naval ? 0.32f : 0.47f) * probe.hitSize + 9f * probe.elevation;
    }

    private void probeBody(Unit u) {
        probe = u;
        outline = u.type.outlineColor;
        originalMask = u.type.shadowRegion;
        originalBody = u.type.region;
        originalCell = u.type.cellRegion;
        originalDrawCell = u.type.drawCell;
        // Two identical masks, in stock middle grey and orange paint. Keep
        // their colours under the transparent margin for filtered samples.
        Pixmap pixels = new Pixmap(148, 40);
        pixels.fillRect(0, 0, 40, 40, 0x989aa400);
        pixels.fillRect(8, 8, 24, 24, 0x989aa4ff);
        pixels.fillRect(40, 0, 40, 40, 0xffa66500);
        pixels.fillRect(48, 8, 24, 24, 0xffa665ff);
        // A centred cell and a wing light over a transparent part of the hull.
        pixels.fillRect(110, 14, 12, 12, Color.white.rgba());
        pixels.fillRect(129, 17, 6, 6, Color.white.rgba());
        marker = new Texture(pixels);
        pixels.dispose();
        u.type.region = new TextureRegion(marker, 0, 0, 40, 40);
        u.type.cellRegion = new TextureRegion(marker, 84, 10, 64, 20);
        // Keep the native diagonal shadow outside the colour sample. Its
        // residual shading is intentionally separate from the reflection.
        if (u.type.flying) u.type.shadowRegion = new TextureRegion(marker, 12, 12, 16, 16);
        u.type.drawCell = false;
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
        // Reflection strength scales coverage, not the underlying pigment.
        check(Math.abs(r - 152) < 5 && Math.abs(g - 154) < 5 && Math.abs(b - 164) < 5, "underside grey");
        paintBody();
    }

    private void paintBody() {
        matte = Color.black;
        probe.type.region = new TextureRegion(marker, 40, 0, 40, 40);
    }

    private void enableCell() {
        black = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        probe.type.drawCell = true;
    }

    private void checkPaint(boolean aircraft) {
        byte[] lit = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        float reach = 16f * probe.type.cellRegion.scl();
        float wingX = probe.x + reach * Mathf.cosDeg(probe.rotation - 90f);
        float wingY = probe.y - drop() + reach * Mathf.sinDeg(probe.rotation - 90f);
        restoreProbe();

        // Red/green distinguishes Sharded gold (1.21) from the paint (1.54)
        // without relying on the local brightness or the surface opacity.
        int visible = 0, orange = 0, gold = 0, wing = 0, spill = 0;
        for (int i = 0; i < lit.length; i += 4) {
            var p = Core.camera.unproject(i / 4 % width + 0.5f, i / 4 / width + 0.5f);
            float d = p.dst(probe.x, probe.y - drop());
            if (d > 5.5f) continue;
            if (d < 1.5f && (black[i] & 255) > 12 && (aircraft || changed(baseline, black, i))) {
                visible++;
                int g = black[i + 1] & 255;
                if ((black[i] & 255) > 1.38f * g && g > (black[i + 2] & 255) + 6) orange++;
            }
            if (!changed(black, lit, i)) continue;
            float side = p.dst(wingX, wingY);
            int r = lit[i] & 255, g = lit[i + 1] & 255, b = lit[i + 2] & 255;
            if (r > g + 3 && r < 1.35f * g && g > b + 4) {
                if (d < 1f) gold++;
                if (side < 0.65f && (black[i] & 255) < 12) wing++;
            }
            if (!aircraft || (d > 2.7f && side > 1.7f)) spill++;
        }
        System.out.printf("Paint %s visible=%d orange=%d gold=%d wing=%d spill=%d%n",
            probe.type.name, visible, orange, gold, wing, spill);
        check(visible > 40 && orange == (aircraft ? visible : 0), "aircraft paint");
        check(spill == 0 && (!aircraft || (gold > 40 && wing > 12)), "reflected cell colour, size or eligibility");
    }

    private void restoreProbe() {
        probe.type.outlineColor = outline;
        probe.type.shadowRegion = originalMask;
        probe.type.region = originalBody;
        probe.type.cellRegion = originalCell;
        probe.type.drawCell = originalDrawCell;
        matte = null;
        marker.dispose();
    }

    private boolean originalWobble;
    private double calmY, calmSpread, peakMotion;

    // A stationary lamp above a sinking ship. Sum red minus blue across
    // each row to isolate gold from the grey hull and ignore horizontal sway.
    private void reflectedWave(int t) {
        check(probe.within(64 * tilesize, 24 * tilesize, 0.01f), "reflection probe moved");
        var p = Core.camera.project(probe.x, probe.y - drop());
        byte[] image = ScreenUtils.getFrameBufferPixels(Math.round(p.x) - 32, Math.round(p.y) - 32, 64, 64, false);
        double light = 0, y = 0, yy = 0;
        for (int i = 0; i < image.length; i += 4) {
            int weight = Math.max(0, (image[i] & 255) - (image[i + 2] & 255));
            int row = i / (4 * 64);
            light += weight;
            y += weight * row;
            yy += weight * row * row;
        }
        check(light > 100, "lost reflected light");
        y /= light;
        double spread = Math.sqrt(Math.max(0, yy / light - y * y));
        if (t == 0) {
            calmY = y;
            calmSpread = spread;
            ship.kill();
        }
        double motion = Math.max(Math.abs(y - calmY), spread - calmSpread);
        if (t > 20 && t < 100) peakMotion = Math.max(peakMotion, motion);
        if (t == 270) {
            System.out.printf("Vertical reflection peak=%.3fpx tail=%.3fpx%n", peakMotion, motion);
            check(peakMotion > 0.6 && motion < 0.4 && Math.abs(spread - calmSpread) < 0.4, "vertical wave response");
        }
    }

    // A fixed, asymmetric test mask isolates the nose, including at diagonal
    // headings where flipping world Y sends it to the wrong side of the centre.
    private void markNose() {
        plane = unit(UnitTypes.zenith, 64, 23, 315);
        originalBody = plane.type.region;
        originalMask = plane.type.shadowRegion;
        originalDrawCell = plane.type.drawCell;
        plane.type.drawCell = false;
        Pixmap pixels = new Pixmap(128, 128);
        pixels.fillRect(56, 16, 16, 16, Color.white.rgba());
        marker = new Texture(pixels);
        pixels.dispose();
        plane.type.region = new TextureRegion(marker);
        // Transparent corner of the marker so only the reflection can tint the deck.
        plane.type.shadowRegion = new TextureRegion(marker, 0, 0, 8, 8);
    }

    private void checkNose() {
        byte[] pixels = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        float reach = 40f * plane.type.region.scl();
        plane.type.region = originalBody;
        plane.type.shadowRegion = originalMask;
        plane.type.drawCell = originalDrawCell;
        marker.dispose();
        double x = 0, y = 0;
        int n = 0, overdraw = 0;
        for (int i = 0; i < pixels.length; i += 4) {
            if (Math.abs((pixels[i] & 255) - (baseline[i] & 255)) < 8) continue;
            var p = Core.camera.unproject(i / 4 % width + 0.5f, i / 4 / width + 0.5f);
            if (!p.within(plane.x, plane.y, 40f)) continue;
            // Check only pixels known to contain the reflected nose when uncovered.
            if ((deck[i] & 255) > 2 || (deck[i+1] & 255) < 253 || (deck[i+2] & 255) > 2) overdraw++;
            x += p.x - plane.x;
            y += p.y - plane.y;
            n++;
        }
        double dx = x / n, dy = y / n + 0.47f * plane.hitSize + 9f * plane.elevation;
        System.out.printf("Nose angle=%.1f dx=%.2f dy=%.2f pixels=%d%n", plane.rotation, dx, dy, n);
        check(n > 50 && Math.abs(dx - reach * Mathf.cosDeg(plane.rotation)) < 1.5 &&
            Math.abs(dy - reach * Mathf.sinDeg(plane.rotation)) < 1.5, "mirrored aircraft heading");
        System.out.printf("[DECK] reflected=%d overdraw=%d%n", n, overdraw);
        check(overdraw == 0, "aircraft reflection drawn over ship deck");
        deck = null;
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
        for (int x = 48; x <= 80; x++) for (int y = 13; y <= 33; y++) {
            world.tile(x, y).setFloor(Blocks.metalFloor3.asFloor());
        }
        renderer.maxZoom = renderer.maxZoomInGame = 10f;
        renderer.setScale(10f);
        renderer.camerascale = renderer.getScale();
        Core.settings.put("detuned-string-shadow-length", 100);
        Core.settings.put("detuned-string-solar-shadows", false);
    }

    // Follow the light ray south-west from the centre of the south edge.
    private float darkness(byte[] cast, Tile caster, float distance) {
        float half = caster.block().size * 0.5f;
        float wx = caster.drawx() - distance * 12f / 13f * tilesize;
        float wy = caster.drawy() - (half + distance) * tilesize;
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

    // Two source pixels down the metal face, measured from the lower left
    // of the icon. Its blue-grey is distinct from the neutral floor below.
    private boolean plinth(byte[] cast, Tile caster, int x) {
        float half = caster.block().size * 0.5f;
        var p = Core.camera.project(caster.drawx() + ((x - 2f * 0.44f) / 32f - half) * tilesize,
            caster.drawy() - (half + 2f / 32f) * tilesize);
        int i = ((int)p.y * width + (int)p.x) * 4;
        int r = cast[i] & 255, b = cast[i + 2] & 255;
        return r >= 80 && r <= 87 && b - r >= 18;
    }

    private void checkContours() {
        byte[] cast = shot("shadow-contours");
        Tile core = world.tile(67, 23), node = world.tile(60, 22);
        for (int x : new int[]{59, 79, 113, 133}) check(!plinth(cast, core, x), "Acropolis recess at " + x);
        for (int x : new int[]{37, 70, 96, 122, 155}) check(plinth(cast, core, x), "Acropolis tooth at " + x);
        check(!plinth(cast, node, 4) && plinth(cast, node, 32) && !plinth(cast, node, 60),
            "power node must retain both bevels");
        float low = darkness(cast, core, 0.24f), high = darkness(cast, core, 0.80f);
        float beyond = darkness(cast, core, 1.54f), middle = darkness(cast, node, 0.49f);
        System.out.printf("[CONTOURS] foundation=%.3f upper=%.3f beyond=%.3f node=%.3f%n",
            low, high, beyond, middle);
        check(low > high + 0.06f && high > 0.15f && beyond < 0.05f, "two shadow levels with inset upper storey");
        check(middle > 0.12f, "power node must cast a shadow past the base");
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
                case 36 -> probeTrail();
                case 37 -> {
                    check(hiddenTrail && stockTrail > 0f && ship.type.trailScl == stockTrail, "ship trail draw and restore");
                    state.set(State.paused);
                }
                case 41 -> {
                    on = shot("ice-on");
                    Core.settings.put(iceKey, false);
                }
                case 44 -> {
                    off = shot("ice-off");
                    Core.settings.put(iceKey, true);
                    Time.setInternalTime(Time.getInternalTime() + 49);
                }
                case 47 -> {
                    icePixels();
                    // The tip of the reflection can reach the sea below the ice.
                    Core.settings.put("detuned-string-reflections", false);
                    probeBody(overIce);
                }
                case 48 -> changeShadow();
                case 49 -> whiteMatte();
                case 50 -> checkMirror(true);
                case 51 -> enableCell();
                case 52 -> {
                    checkPaint(true);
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
                case 72 -> checkMirror(false);
                case 73 -> enableCell();
                case 74 -> {
                    checkPaint(true);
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
                    // Spawn before pausing so the spatial index includes the ship.
                    ship = unit(UnitTypes.sei, 54, 23, 0);
                }
                case 373 -> {
                    state.set(State.paused);
                    coverNose = true;
                }
                case 374 -> {
                    deck = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
                    coverNose = false;
                }
                case 375 -> {
                    baseline = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
                    Core.settings.put("detuned-string-reflections", false);
                }
                case 376 -> {
                    checkNose();
                    plane.remove();
                    probeBody(ship);
                    paintBody();
                }
                case 377 -> {
                    // No reflection yet. Confirm the ship's weapons leave its reflected centre visible.
                    baseline = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
                    Core.settings.put("detuned-string-reflections", true);
                }
                case 378 -> enableCell();
                case 379 -> {
                    checkPaint(false);
                    probe.remove();
                    Core.settings.put("animatedwater", true);
                    state.set(State.playing);
                    ship = unit(UnitTypes.risso, 64, 18, 90);
                    probeBody(unit(UnitTypes.zenith, 64, 24, 0));
                    originalWobble = probe.type.wobble;
                    probe.type.wobble = false;
                    probe.type.cellRegion = new TextureRegion(marker, 112, 16, 8, 8);
                    probe.type.drawCell = true;
                }
                case 661 -> {
                    probe.type.wobble = originalWobble;
                    restoreProbe();
                    probe.remove();
                    state.set(State.paused);
                    shapeScene();
                }
                case 665 -> {
                    baseline = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
                    world.tile(67, 23).setBlock(Blocks.coreAcropolis, Team.sharded);
                    world.tile(64, 20).setBlock(Blocks.worldMessage, Team.sharded);
                    world.tile(60, 22).setBlock(Blocks.powerNodeLarge, Team.sharded);
                    Core.settings.put("detuned-string-side-shadows", false);
                }
                case 669 -> {
                    shot("shadow-contours-stock");
                    Core.settings.put("detuned-string-side-shadows", true);
                }
                case 672 -> {
                    checkContours();
                    System.out.println("[PASS] Lighting, ice, vanilla wrecks and non-square building shadows");
                    System.exit(0);
                }
            }
            if (frame >= 75 && frame < 379 && plane.isAdded()) plane.elevation = Math.min(plane.elevation, 0.035f);
            if (frame >= 390 && frame <= 660) reflectedWave(frame - 390);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
