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
import arc.input.KeyBind;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.Button;
import arc.scene.ui.Label;
import arc.scene.ui.Slider;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Collapser;
import arc.scene.ui.layout.Table;
import arc.struct.StringMap;
import arc.util.Reflect;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.ai.UnitStance;
import mindustry.content.Blocks;
import mindustry.content.Fx;
import mindustry.content.UnitTypes;
import mindustry.core.GameState.State;
import mindustry.entities.abilities.Ability;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.entities.bullet.LaserBoltBulletType;
import mindustry.gen.Bullet;
import mindustry.entities.units.WeaponMount;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.type.UnitType;
import mindustry.type.Weapon;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.BaseTurret.BaseTurretBuild;
import mindustry.world.blocks.defense.turrets.Turret;

import static mindustry.Vars.*;

/** Stock client and sprites, with either the client-only mod or both jars installed. */
public class LightingUiTest extends ClientLauncher {
    private static final String lighting = "detuned-string-lighting", iceKey = "detuned-string-ice-reflections";
    private static final String iceRefractKey = "detuned-string-ice-refraction";
    private static final String binaryKey = "detuned-string-binary-sun";
    private static final String lightKey = "detuned-string-reflection-light";
    private static final String waterKey = "detuned-string-reflections";
    private static final String airKey = "detuned-string-air-reflection-compat";
    private static final String bulletsKey = "detuned-string-bullet-reflections";
    private static final String lengthKey = "detuned-string-building-reflection-length";
    private static final String water = "detuned-string-water-";
    private Table options;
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
    private UnitType originalType, compatType;
    private WeaponMount[] originalMounts;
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
        options = categories.first().table;
        check(Boolean.TRUE.equals(Core.settings.getDefault(water + "enabled")), "lighting default");
        check(settings.count(s -> binaryKey.equals(s.name)) == 1 && Boolean.FALSE.equals(Core.settings.getDefault(binaryKey)),
            "single opt-in binary switch");
        Core.settings.put(binaryKey, false);
        check(settings.count(s -> iceKey.equals(s.name)) == 1 && Boolean.TRUE.equals(Core.settings.getDefault(iceKey)),
            "ice control and default");
        check(settings.count(s -> iceRefractKey.equals(s.name)) == 1 && Boolean.FALSE.equals(Core.settings.getDefault(iceRefractKey)),
            "opt-in ice refraction control");
        Core.settings.put(iceRefractKey, false);
        check(settings.count(s -> lightKey.equals(s.name)) == 1 && Boolean.FALSE.equals(Core.settings.getDefault(lightKey)),
            "opt-in reflection lighting");
        for (String key : new String[]{airKey, bulletsKey, waterKey}) {
            check(settings.count(s -> key.equals(s.name)) == 1 && Boolean.TRUE.equals(Core.settings.getDefault(key)), key);
            Core.settings.put(key, true);
        }
        check(Integer.valueOf(65).equals(Core.settings.getDefault(lengthKey)), "bank length default");
        Core.settings.put(lengthKey, 65);
        Core.settings.put(lightKey, false);
        for (String name : new String[]{"zenith", "eclipse", "obviate", "disrupt"}) {
            check(Core.atlas.find(lighting + "-" + name + "-underside").found(),
                "missing vanilla underside sprite for " + name);
        }
        check("底面贴图兼容化回退".equals(Core.bundle.get("setting." + airKey + ".name")),
            "underside fallback setting label");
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
            // Keep engine flames and animated sprites (including Flare at x=59, y=60) out of the static wall sample.
            if (p.x < 57 * tilesize && p.y > 53 * tilesize && p.y < 57 * tilesize) {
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
        if (frame >= 376 && frame <= 378) {
            float z = Draw.z();
            Draw.draw(Layer.debris - 0.69f, () -> afterLight = lightPixels());
            Draw.z(z);
        }
        if (frame >= 816 && frame <= 818) {
            // Isolate both channels of the engine. White on bright ice otherwise
            // has essentially no headroom to measure the inner nozzle.
            float z = Draw.z();
            Draw.z(Layer.debris - 0.715f);
            Draw.color(Color.black);
            Fill.rect(plane.x, plane.y - 14f - 0.47f * plane.hitSize - 9f * plane.elevation, 26f, 10f);
            Draw.reset();
            Draw.z(z);
        }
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
        return probe.type.naval ? Mathf.clamp(probe.hitSize * 0.12f, 0.75f, 1.25f)
            : 0.47f * probe.hitSize + 9f * probe.elevation;
    }

    // Compare the same paused frame with two isolated engine discs. Only the
    // reflected positions are sampled, well below the real nozzles and hull.
    private arc.struct.Seq<UnitType.UnitEngine> stockEngines;
    private float heading;

    private void checkExhaust(boolean enabled) {
        byte[] pixels = shot((frame > 816 ? "ice-" : "") + (enabled ? "engine-on" : "engine-off"));
        float y = plane.y - 14f - 0.47f * plane.hitSize - 9f * plane.elevation;
        for (int side : new int[]{-1, 1}) {
            float x = plane.x + 8f * side;
            var p = Core.camera.project(x, y);
            int px = (int)p.x, py = (int)p.y;
            int outer = 0, core = 0;
            for (int j = py - 16; j <= py + 16; j++) for (int i = px - 16; i <= px + 16; i++) {
                int k = (j * width + i) * 4;
                int red = (pixels[k] & 255) - (baseline[k] & 255);
                int green = (pixels[k + 1] & 255) - (baseline[k + 1] & 255);
                if (side * (green - red) > 65) outer++;
                if (Math.min(red, green) > 45) core++;
            }
            System.out.printf("[ENGINE] enabled=%s side=%d colour=%d core=%d%n", enabled, side, outer, core);
            check(enabled ? outer > 40 && core > 15 : outer == 0 && core == 0, "engine reflection " + side);
        }
    }

    private UnitType untexturedAir(UnitType src) {
        if (compatType == null) {
            compatType = new UnitType("detuned-compat-probe");
            compatType.flying = true;
            compatType.naval = false;
        }
        compatType.hitSize = src.hitSize;
        compatType.shadowElevation = src.shadowElevation;
        compatType.shadowElevationScl = src.shadowElevationScl;
        compatType.flyingLayer = src.flyingLayer;
        compatType.groundLayer = src.groundLayer;
        compatType.outlineColor = src.outlineColor;
        compatType.wobble = src.wobble;
        compatType.drawCell = src.drawCell;
        compatType.region = src.region;
        compatType.cellRegion = src.cellRegion;
        compatType.shadowRegion = src.shadowRegion;
        compatType.softShadowRegion = src.softShadowRegion;
        compatType.outlineRegion = src.outlineRegion;
        compatType.drawSoftShadow = src.drawSoftShadow;
        compatType.drawBody = src.drawBody;
        compatType.useEngineElevation = src.useEngineElevation;
        compatType.engineColor = src.engineColor;
        compatType.engineColorInner = src.engineColorInner;
        compatType.engineOffset = src.engineOffset;
        compatType.engineSize = src.engineSize;
        compatType.engines = src.engines.copy();
        compatType.weapons = src.weapons.copy();
        return compatType;
    }

    private void probeBody(Unit u) {
        probe = u;
        originalType = u.type;
        if (u.type.flying && !u.type.naval) {
            u.type = untexturedAir(u.type);
        }
        originalMounts = u.mounts;
        // Isolate the body and lamp markers from the real protruding barrels.
        if (state.isPaused()) u.mounts = new WeaponMount[0];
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
        // Aircraft apply water-computed soft belly AO; ships keep stock steel grey.
        if (probe.type.flying && !probe.type.naval) {
            check(r < 146 && r > 90 && b > r + 4, "aircraft soft belly AO darkening");
        } else {
            check(Math.abs(r - 152) < 5 && Math.abs(g - 154) < 5 && Math.abs(b - 164) < 5, "underside grey");
        }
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
        byte[] lit = aircraft ? lightPixels() : afterLight;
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
        probe.mounts = originalMounts;
        probe.type.outlineColor = outline;
        probe.type.shadowRegion = originalMask;
        probe.type.region = originalBody;
        probe.type.cellRegion = originalCell;
        probe.type.drawCell = originalDrawCell;
        probe.type = originalType;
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
        originalType = plane.type;
        plane.type = untexturedAir(UnitTypes.zenith);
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
        plane.mounts = originalMounts;
        float reach = 40f * plane.type.region.scl();
        plane.type.region = originalBody;
        plane.type.shadowRegion = originalMask;
        plane.type.drawCell = originalDrawCell;
        plane.type = originalType;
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

    // Probe the central ray at the projected sprite coordinates, in art pixels.
    private float projected(byte[] cast, Tile caster, float x, float y) {
        float half = caster.block().size * 0.5f;
        float h = Math.min(200, 48 + caster.block().size * 32) / 125f;
        float reach = 0.83f * h;
        return darkness(cast, caster.drawx() + (x / 32f - half - reach * 12f / 13f) * tilesize,
            caster.drawy() + (y / 32f - half - reach) * tilesize);
    }

    private float darkness(byte[] cast, float wx, float wy) {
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

    // Check both sides of each diagonal and the distance from the south edge.
    private void checkEdges(int scale) {
        byte[] cast = shot("foreshadow-" + scale);
        Tile t = world.tile(63, 24);
        float half = t.block().size * 0.5f;
        int count = 0;
        for (int sign : new int[]{1, -1}) {
            for (float dist = 0.145f; dist <= 0.0092f * scale; dist += 0.025f) {
                float x = t.drawx() + (sign * half - 12f / 13f * dist) * tilesize;
                float y = t.drawy() - (sign * half + dist) * tilesize;
                float offset = sign * (0.065f + 0.25f * dist) * tilesize;
                float inside = darkness(cast, x - offset, y), outside = darkness(cast, x + offset, y);
                check(inside > 0.12f && outside < 0.04f, "Foreshadow edge " + scale + "% side " + sign
                    + " at " + dist + " inside=" + inside + " outside=" + outside);
                count++;
            }
        }
        float bottom = t.drawy() - half * tilesize;
        float reach = 0.83f * 176f / 125f * scale / 100f;
        float near = darkness(cast, t.drawx(), bottom - (reach * 0.82f) * tilesize);
        float far = darkness(cast, t.drawx(), bottom - (reach * 1.26f) * tilesize);
        float edge = darkness(cast, t.drawx(), bottom - reach * tilesize);
        System.out.printf("[SOFT] %d%% inside=%.3f edge=%.3f outside=%.3f%n", scale, near, edge, far);
        check(near > 0.17f && near - edge > 0.045f && edge > 0.045f && far < 0.04f,
            "soft edge at " + scale + "%");
        System.out.printf("[CORNERS] Foreshadow %d%% both edges, %d probe pairs%n", scale, count);
    }

    private void checkContours() {
        byte[] cast = shot("shadow-contours");
        Tile core = world.tile(67, 23), node = world.tile(60, 22);
        float gaps = 0f, teeth = 1f;
        for (int x : new int[]{59, 79, 113, 133}) gaps = Math.max(gaps, projected(cast, core, x, 2.5f));
        for (int x : new int[]{37, 70, 96, 122, 155}) teeth = Math.min(teeth, projected(cast, core, x, 2.5f));
        float bevel = Math.max(projected(cast, node, 4, 4), projected(cast, node, 60, 4));
        float middle = projected(cast, node, 32, 4);
        System.out.printf("[CONTOURS] core gaps=%.3f teeth=%.3f node bevel=%.3f middle=%.3f%n",
            gaps, teeth, bevel, middle);
        check(gaps < 0.10f && teeth > gaps + 0.02f, "Acropolis shadow must keep four recessed slots");
        check(bevel < 0.08f && middle > 0.12f, "power node shadow must retain bevels");
    }

    // One light at each edge of a turret, a shared dark centre. No second
    // shadow on the sunward edge. Probe in world units on the same floor.
    private void twinEdge() {
        var twin = shot("foreshadow-twin");
        Tile t = world.tile(63, 24);
        float x = t.drawx(), y = t.drawy(), half = 2f * tilesize;
        float west = darkness(twin, x - half - 1.04f * tilesize, y);
        float south = darkness(twin, x, y - half - 1.15f * tilesize);
        float common = darkness(twin, x, y - half - 0.5f * tilesize);
        float light = darkness(twin, x + half + 0.25f * tilesize, y);
        System.out.printf("[TWIN] west=%.3f south=%.3f common=%.3f light=%.3f%n", west, south, common, light);
        check(south > 0.025f && west > south + 0.03f && common > west && common < 0.34f && light < 0.015f,
            "two weighted light directions");
    }

    private void twinScene() {
        world.tile(63, 24).setAir();
        for (int x = 65; x <= 81; x++) for (int y = 12; y <= 23; y++) {
            world.tile(x, y).setFloor(Blocks.deepwater.asFloor());
        }
        world.tile(61, 25).setBlock(Blocks.foreshadow, Team.sharded);
        ((BaseTurretBuild)world.tile(61, 25).build).rotation = 30f;
        for (int x = 65; x < 71; x++) world.tile(x, 24).setBlock(Blocks.titaniumWall, Team.sharded);
        world.tile(58, 26).setBlock(Blocks.stoneWall);
        unit(UnitTypes.fortress, 60, 20, 37);
        unit(UnitTypes.risso, 68, 21, 30);
        plane = unit(UnitTypes.zenith, 68, 26, 15);
        plane.elevation = plane.shadowAlpha = 1f;
        Core.settings.put("animatedwater", false);
        // The spatial index used by the renderer updates on simulation ticks.
        state.set(State.playing);
    }

    private void twinUnits(byte[] from, byte[] to) {
        int ground = 0, naval = 0, air = 0, wall = 0;
        for (int i = 0; i < from.length; i += 4) {
            if (Math.abs((from[i] & 255) - (to[i] & 255)) < 3) continue;
            var p = Core.camera.unproject(i / 4 % width + 0.5f, i / 4 / width + 0.5f);
            float x = p.x / tilesize, y = p.y / tilesize;
            if (x < 62 && y < 21.5f) ground++;
            if (x > 65 && y < 22.5f) naval++;
            if (x > 65 && y > 24.5f) air++;
            if (x > 68 && y > 22.6f && y < 23.5f) wall++;
        }
        System.out.printf("[TWIN] ground=%d naval=%d air=%d wall=%d%n", ground, naval, air, wall);
        check(ground > 100 && naval > 100 && air > 100 && wall > 100, "missing twin shadow");
    }

    private float elevation;
    private byte[] turret;

    // Moving the vanilla shadow alone must leave the whole turret unchanged
    // when enabled. With the setting off this same probe must see a difference.
    private void checkTurret(boolean enabled) {
        byte[] pixels = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        int count = 0;
        for (int i = 0; i < pixels.length; i += 4) if (changed(turret, pixels, i)) count++;
        System.out.printf("[TURRET] directional=%b moved-shadow pixels=%d%n", enabled, count);
        check(enabled ? count == 0 : count > 500, "stock turret shadow toggle");
    }

    private byte[] beforeLight, afterLight;
    private final int[] reference = new int[2];
    private float horizonLight;

    private void lightScene(boolean weapons) {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", weapons ? "Weapon mirrors" : "Night flight"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        if (!weapons) {
            // Keep water background constant while measuring WaterLight's linear contrast ratio across ambient changes.
            Core.settings.put("detuned-string-sky-reflection", false);
        }
        state.rules.lighting = !weapons;
        state.rules.unitLight = false;
        state.rules.ambientLight.set(0.08f, 0.10f, 0.18f, 0.78f);
        world.loadGenerator(128, 104, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                tiles.set(x, y, new Tile(x, y, weapons && x >= 64 ? Blocks.ice : Blocks.deepwater, Blocks.air, Blocks.air));
            }
            tiles.getn(19, 77).setBlock(Blocks.coreShard, Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        ui.hudfrag.shown = false;
        Core.settings.put("drawlight", true);
        renderer.setScale(7f);
        renderer.camerascale = renderer.getScale();
        if (weapons) {
            ship = unit(UnitTypes.risso, 57, 24, 90);
            plane = unit(UnitTypes.zenith, 71, 25, 90);
        } else {
            plane = unit(UnitTypes.zenith, 57, 27, 35);
            unit(UnitTypes.horizon, 71, 22, 140);
            horizonLight = UnitTypes.horizon.lightRadius;
        }
        // Isolate the two reflections before the native night overlay, sprites
        // and shadow correction. Only sample on frames used in the comparison.
        Events.run(EventType.Trigger.draw, () -> {
            if (weapons ? frame < 805 || frame > 885 : frame < 728 || frame > 752 || frame % 4 != 0) return;
            float z = Draw.z();
            if (weapons && frame >= 846) Draw.draw(Layer.debris - 0.73f, () -> bankBefore = lightPixels());
            Draw.draw(Layer.debris - 0.71f, () -> beforeLight = lightPixels());
            Draw.draw(Layer.debris - 0.69f, () -> afterLight = lightPixels());
            Draw.z(z);
        });
    }

    private byte[] lightPixels() {
        Draw.flush();
        return ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
    }

    // A one-sided barrel extends 11.5 world units from the centre of a
    // six-unit hull. Read only the mirror, before the gun itself is drawn.
    private void barrel() {
        baseline = afterLight;
        Weapon weapon = new Weapon("mirror-probe");
        weapon.load();
        weapon.rotate = true;
        weapon.x = weapon.y = 0f;
        weapon.recoil = 5f;
        Pixmap pixels = new Pixmap(16, 96);
        pixels.fillRect(2, 2, 12, 49, 0xffa665ff);
        weapon.region = new TextureRegion(new Texture(pixels));
        pixels.dispose();
        probe.mounts = new WeaponMount[]{new WeaponMount(weapon)};
    }

    private void checkBarrel(int phase) {
        int body = 0, leak = 0, nose = 0, side = 0, inner = 0;
        for (int i = 0; i < baseline.length; i += 4) {
            var p = Core.camera.unproject(i / 4 % width + 0.5f, i / 4 / width + 0.5f);
            float x = p.x - probe.x, y = p.y - probe.y + drop();
            boolean diff = changed(baseline, afterLight, i);
            if (Math.abs(x) < 1f && Math.abs(y) < 1f) {
                if (changed(beforeLight, baseline, i)) body++;
                if (diff) leak++;
            }
            if (!diff) continue;
            if (Math.abs(x) < 0.7f && Math.abs(y - 9f) < 0.7f) nose++;
            if (Math.abs(y) < 0.7f && Math.abs(x - 9f) < 0.7f) side++;
            if (Math.abs(y) < 0.7f && Math.abs(x - 5f) < 0.7f) inner++;
        }
        System.out.printf("[BARREL] %s phase=%d body=%d leak=%d forward=%d side=%d root=%d%n",
            probe.type.name, phase, body, leak, nose, side, inner);
        check(body > 40 && leak == 0, "weapon visible through reflected hull");
        check(phase == 0 ? nose > 20 && side == 0 && inner == 0 :
            nose == 0 && inner > 20 && (phase == 1 ? side > 20 : side == 0), "reflected barrel angle or recoil");
        if (phase == 0) probe.mounts[0].rotation = -90f;
        if (phase == 1) probe.mounts[0].recoil = 1f;
        if (phase == 2) {
            probe.mounts[0].weapon.region.texture.dispose();
            restoreProbe();
        }
    }

    // Sample the bank pass alone. A continuous shadow used to hide holes in
    // the mirror, and the stock layer can draw the building before this pass.
    private void bankScene() {
        state.rules.lighting = false;
        Core.settings.put("detuned-string-side-shadows", false);
        Core.settings.put("detuned-string-reflections", true);
        Core.settings.put(iceKey, true);
        for (int x = 54; x <= 61; x++) for (int y = 16; y <= 20; y++) {
            world.tile(x, y).setFloor((x < 58 ? Blocks.ice : Blocks.metalFloor3).asFloor());
        }
        world.tile(57, 24).setBlock(Blocks.powerNodeLarge, Team.sharded);
        world.tile(60, 24).setBlock(Blocks.powerNode, Team.sharded);
        world.tile(64, 24).setBlock(Blocks.coreAcropolis, Team.sharded);
        world.tile(70, 24).setBlock(Blocks.impactDrill, Team.sharded);
        world.tile(55, 18).setBlock(Blocks.powerNodeLarge, Team.sharded);
        world.tile(59, 18).setBlock(Blocks.powerNodeLarge, Team.sharded);
        world.tile(64, 18).setBlock(Blocks.doorLarge, Team.sharded);
        world.tile(70, 18).setBlock(Blocks.powerNodeLarge, Team.sharded);
        for (int x = 70; x <= 71; x++) world.tile(x, 17).setBlock(Blocks.titaniumWall, Team.sharded);
        Events.run(EventType.Trigger.draw, () -> {
            if ((frame < 754 || frame > 756) && frame != 760) return;
            float z = Draw.z();
            Draw.draw(Layer.debris - 0.73f, () -> beforeLight = lightPixels());
            Draw.draw(Layer.debris - 0.71f, () -> afterLight = lightPixels());
            Draw.z(z);
        });
    }

    // Probe centres in art pixels, from the bottom left of the whole block.
    private int bankPixel(Tile t, float x, float y) {
        float half = t.block().size * 0.5f;
        var p = Core.camera.project(t.drawx() + (x / 32f - half) * tilesize, t.drawy() + (y / 32f - half) * tilesize);
        return ((int)p.y * width + (int)p.x) * 4;
    }

    private void checkBank(int x, int y, float u, float v, boolean reflected) {
        int index = bankPixel(world.tile(x, y), u, v);
        check(changed(beforeLight, afterLight, index) == reflected,
            "waterline " + world.tile(x, y).block().name + " at " + u + "," + v + " expected mirror=" + reflected);
    }

    private void checkBanks() {
        for (int i = 2; i <= 13; i++) {
            checkBank(57, 24, i, 14 - i, true);
            checkBank(57, 24, i, -8, false);
            checkBank(55, 18, i, 14 - i, true);
            checkBank(59, 18, i, 14 - i, false);
            // A crisp ice facade mirror reflects real building colour evenly without striping.
            Tile ice = world.tile(55, 18);
            int pixel = bankPixel(ice, i, 15 - i);
            int delta = Math.abs((beforeLight[pixel] & 255) - (afterLight[pixel] & 255))
                + Math.abs((beforeLight[pixel + 1] & 255) - (afterLight[pixel + 1] & 255))
                + Math.abs((beforeLight[pixel + 2] & 255) - (afterLight[pixel + 2] & 255));
            check(delta > 40, "ice bevel facade reflection " + i + " delta=" + delta);
        }
        for (int x : new int[]{57, 64}) {
            checkBank(x, 24, 32, -2, true);
            checkBank(x, 24, 32, -7, false);
        }
        checkBank(55, 18, 32, -7, false);
        checkBank(57, 24, 32, 6, false); // opaque centre
        checkBank(57, 24, 3, 61, false); // no mirror above the bevel
        checkBank(60, 24, 2, 2, true);
        for (int slot : new int[]{59, 79, 113, 133}) checkBank(64, 24, slot, 2, true);
        checkBank(70, 24, 64, 2, true); // recessed bottom edge, across the tile seam
        checkBank(64, 18, 32, -2, true);
        checkBank(64, 18, 32, 51, false);
        baseline = afterLight;
        world.tile(64, 18).build.configured(null, true);
        world.tile(70, 18).setAir();
        world.tile(56, 26).setBlock(Blocks.surgeTower, Team.sharded);
    }

    private void checkOpenDoor() {
        checkBank(64, 18, 20, 59, true);
        checkBank(64, 18, 20, 51, false);
        // A tower immediately north of the node reaches across both
        // sides of the exposed bevel. Neither side can end at the grid.
        for (int x = -2; x <= 6; x++) checkBank(57, 24, x, 62, true);
        Tile wall = world.tile(70, 17);
        for (int x = 4; x < 55; x++) for (int y = -2; y >= -9; y--) {
            int i = bankPixel(wall, x, y);
            check(!changed(baseline, afterLight, i), "node reflected through wall");
        }
        System.out.println("[PASS] Bank bevels on water and ice, solid deck, recessed slots, open door and wall occlusion");
    }

    private void overflight() {
        var node = world.tile(57, 24);
        float elevation = plane.type.shadowElevationScl;
        plane.set(node.drawx() - 6.65f - UnitType.shadowTX * elevation, node.drawy() + 6.65f - UnitType.shadowTY * elevation);
        plane.shadowAlpha = plane.elevation = 1f;
        plane.rotation = 90f;
        Events.run(EventType.Trigger.draw, () -> {
            if (frame != 764 && frame != 767) return;
            float z = Draw.z();
            Draw.draw(Layer.darkness - 0.04f, () -> baseline = lightPixels());
            Draw.draw(Layer.darkness + 0.04f, () -> afterLight = lightPixels());
            Draw.z(z);
        });
    }

    private void checkFlight(boolean shadedCorner) {
        var node = world.tile(57, 24);
        float water = darkness(afterLight, node.drawx() - 6.65f, node.drawy() + 6.65f);
        float roof = darkness(afterLight, node.drawx() - 5f, node.drawy() + 5f);
        System.out.printf("[FLIGHT] shaded=%b corner=%.3f roof=%.3f%n", shadedCorner, water, roof);
        if (shadedCorner) {
            // Surge tower to the north already shades this exposed corner: true occlusion adds zero duplicate shadow.
            check(Math.abs(water) < 0.015f && roof > 0.17f, "duplicate aircraft shadow inside building shadow");
        } else {
            check(water > 0f && water < 0.06f && roof > 0.17f, "square aircraft shadow in exposed corner");
        }
    }

    private void checkFlash() {
        int hits = 0, effects = 0;
        for (var e : Groups.effect) if (e.data == ship && e.effect == Fx.shootBig) effects++;
        for (int i = 0; i < baseline.length; i += 4) {
            if (!changed(baseline, afterLight, i)) continue;
            var p = Core.camera.unproject(i / 4 % width + 0.5f, i / 4 / width + 0.5f);
            if (p.within(ship.x + 24f, ship.y - 1.25f, 3f)) hits++;
        }
        System.out.printf("[FLASH] reflected=%d live effects=%d%n", hits, effects);
        check(hits == 0 && effects == 1, "flash reflected or live effect changed");
    }

    private int mirrorPixels(float x, float y, float w, float h) {
        var low = Core.camera.project(x - w, y - h).cpy();
        var high = Core.camera.project(x + w, y + h);
        int count = 0;
        for (int j = Math.max(0, (int)low.y); j < Math.min(height, (int)high.y); j++) {
            for (int i = Math.max(0, (int)low.x); i < Math.min(width, (int)high.x); i++) {
                if (changed(beforeLight, afterLight, (j * width + i) * 4)) count++;
            }
        }
        return count;
    }

    private void checkPlane(boolean expected) {
        int n = mirrorPixels(plane.x, plane.y - 18f, 22, 22);
        check(expected ? n > 400 : n == 0, "aircraft mirror pixels " + n);
    }

    private void addEngines() {
        for (int side : new int[]{-1, 1}) {
            var e = new UnitType.UnitEngine(8f * side, -14f, 3f, -90f);
            e.color = side == -1 ? Color.red : Color.green;
            plane.type.engines.add(e);
        }
    }

    private Unit showcaseFlyer, showcaseVela, showcaseNova;
    private Bullet groundBolt, antiAirBolt, megaBolt;

    private void showcaseScene() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Boulder and Occlusion"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.lighting = false;
        world.loadGenerator(128, 104, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                tiles.set(x, y, new Tile(x, y, x < 64 ? Blocks.sand : Blocks.metalFloor, Blocks.air, Blocks.air));
            }
            tiles.getn(19, 77).setBlock(Blocks.coreShard, Team.sharded);
            // Irregular natural boulders on sand (left half)
            tiles.getn(59, 23).setBlock(Blocks.boulder);
            tiles.getn(61, 24).setBlock(Blocks.sandBoulder);
            // Raised wall platform on metal floor (right half) for non-duplicate wall + aircraft occlusion check
            for (int x = 67; x <= 70; x++) for (int y = 20; y <= 23; y++) {
                tiles.getn(x, y).setBlock(Blocks.titaniumWall, Team.sharded);
            }
        });
        player.team(Team.sharded);
        logic.play();
        ui.hudfrag.shown = false;
        Core.settings.put("detuned-string-side-shadows", true);
        Core.settings.put("detuned-string-reflections", true);
        Core.settings.put(iceKey, true);
        Core.settings.put(airKey, true);
        Core.settings.put(bulletsKey, true);
        renderer.setScale(6f);
        renderer.camerascale = renderer.getScale();
        // Hover Zenith right over the north-west corner of the wall block (Image 3 scenario).
        showcaseFlyer = unit(UnitTypes.zenith, 67.2f, 23.2f, 0f);
        showcaseFlyer.elevation = showcaseFlyer.shadowAlpha = 1f;
        Events.run(EventType.Trigger.draw, () -> {
            if (frame != 893) return;
            float z = Draw.z();
            Draw.draw(Layer.darkness - 0.04f, () -> baseline = lightPixels());
            Draw.draw(Layer.darkness + 0.04f, () -> afterLight = lightPixels());
            Draw.z(z);
        });
    }

    private void checkBoulderAndOcclusion() {
        shot("boulder-and-occlusion");
        // 1) Non-duplicate wall + aircraft occlusion: inside the titanium wall's west shadow strip
        // at (66.15, 22.0), the wall already blocks 100% of the sun so Zenith must add ~0 extra darkness,
        // while on top of the sunlit titanium wall roof at (66.6+0.5=67.1, 22.2), Zenith casts a crisp shadow.
        float wallShadowExtra = darkness(afterLight, 66.2f * tilesize, 22.0f * tilesize);
        float roofShadow = darkness(afterLight, 67.0f * tilesize, 22.4f * tilesize);
        System.out.printf("[OCCLUSION] wallExtra=%.3f roof=%.3f%n", wallShadowExtra, roofShadow);
        check(Math.abs(wallShadowExtra) < 0.025f && roofShadow > 0.16f,
            "airborne shadow duplicated inside wall shadow or missing on roof");
    }

    private void showcaseWaterScene() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Boost Feet and Bullets"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.lighting = false;
        world.loadGenerator(128, 104, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                tiles.set(x, y, new Tile(x, y, x >= 66 ? Blocks.ice : Blocks.deepwater, Blocks.air, Blocks.air));
            }
            tiles.getn(19, 77).setBlock(Blocks.coreShard, Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        ui.hudfrag.shown = false;
        Core.settings.put("animatedwater", false);
        Core.settings.put("detuned-string-reflections", true);
        Core.settings.put(iceKey, true);
        Core.settings.put(airKey, true);
        Core.settings.put(bulletsKey, true);
        renderer.setScale(6f);
        renderer.camerascale = renderer.getScale();

        // Boosting support mechs (canBoost = true) over open water and ice, clear of Antumbra.
        showcaseVela = unit(UnitTypes.vela, 63.0f, 25.5f, 0f);
        showcaseVela.elevation = showcaseVela.shadowAlpha = 1f;
        showcaseNova = unit(UnitTypes.nova, 69.5f, 25.5f, 0f);
        showcaseNova.elevation = showcaseNova.shadowAlpha = 1f;

        // Antumbra firing ground-capable vs pure anti-air bullets, plus Mega firing LaserBoltBulletType.
        Unit antumbra = unit(UnitTypes.antumbra, 57.0f, 25.0f, 0f);
        antumbra.elevation = antumbra.shadowAlpha = 1f;
        BasicBulletType groundType = new BasicBulletType(0f, 0f);
        groundType.lifetime = 100f;
        groundType.width = 7f;
        groundType.height = 10f;
        groundType.collidesAir = true;
        groundType.collidesGround = true;
        groundType.shrinkX = groundType.shrinkY = 0f;
        groundType.load();
        groundBolt = groundType.create(antumbra, Team.sharded, 61.5f * tilesize, 22.0f * tilesize, 0f);

        BasicBulletType aaType = new BasicBulletType(0f, 0f);
        aaType.lifetime = 100f;
        aaType.width = 7f;
        aaType.height = 10f;
        aaType.collidesAir = true;
        aaType.collidesGround = false;
        aaType.shrinkX = aaType.shrinkY = 0f;
        aaType.load();
        antiAirBolt = aaType.create(antumbra, Team.sharded, 64.0f * tilesize, 22.0f * tilesize, 0f);

        LaserBoltBulletType boltType = new LaserBoltBulletType(0f, 0f);
        boltType.lifetime = 100f;
        boltType.width = 2f;
        boltType.height = 7f;
        boltType.backColor = mindustry.graphics.Pal.heal;
        boltType.frontColor = Color.white;
        boltType.load();
        megaBolt = boltType.create(null, Team.sharded, 69.5f * tilesize, 21.5f * tilesize, 0f);

        Events.run(EventType.Trigger.draw, () -> {
            if (frame != 899 && frame != 902) return;
            float z = Draw.z();
            Draw.draw(Layer.debris - 0.71f, () -> beforeLight = lightPixels());
            Draw.draw(Layer.debris - 0.69f, () -> afterLight = lightPixels());
            Draw.z(z);
        });
    }

    private void checkBoostAndBullets() {
        // Advance both shooter-owned bullets to 75% lifetime (after frame 895 initial launch drop capture).
        // At frame 899 they are still at ~4% lifetime; let's inspect the rendered frame first!
        shot("boost-feet-and-bullets");
        // Verify Vela (water) and Nova (ice) reflections exist with feet included, and Mega laser bolt is slim (~2px, not 5px!).
        float antDrop = 0.47f * UnitTypes.antumbra.hitSize + 9f; // ~29.7 world units
        int groundAtLaunch = mirrorPixels(groundBolt.x, groundBolt.y - antDrop, 4f, 4f);
        int aaAtLaunch = mirrorPixels(antiAirBolt.x, antiAirBolt.y - antDrop, 4f, 4f);
        // Mega LaserBoltBulletType (width=2, height=7, rotation=0 horizontal):
        // Reflection center at y - 1.5; at +/-2.0 world units perpendicular (above/below), a 2px bolt has 0 pixels,
        // whereas the old 5px bug filled +/-2.5 world units!
        float boltY = megaBolt.y - 1.5f;
        int boltCore = mirrorPixels(megaBolt.x, boltY, 2f, 0.7f);
        int boltWide = mirrorPixels(megaBolt.x, boltY + 2.1f, 2f, 0.4f);
        // Vela splayed feet stick out behind/beside its torso at drop = edge + 9f (~10.25)
        float velaDrop = 1.25f + 9f;
        int velaMirror = mirrorPixels(showcaseVela.x, showcaseVela.y - velaDrop, 16f, 16f);
        int novaMirror = mirrorPixels(showcaseNova.x, showcaseNova.y - (0.96f + 9f), 8f, 8f);
        System.out.printf("[SHOWCASE] groundLaunch=%d aaLaunch=%d boltCore=%d boltWide=%d vela=%d nova=%d%n",
            groundAtLaunch, aaAtLaunch, boltCore, boltWide, velaMirror, novaMirror);
        check(groundAtLaunch > 10 && aaAtLaunch > 10, "aircraft bullets did not align with shooter drop");
        check(boltCore > 10 && boltWide == 0, "LaserBoltBulletType reflection still oversized: wide=" + boltWide);
        check(velaMirror > 300 && novaMirror > 80, "boost mech reflection missing");
    }

    private void checkBulletLifetimeConvergence() {
        shot("boost-feet-and-bullets-late");
        float antDrop = 0.47f * UnitTypes.antumbra.hitSize + 9f;
        int groundAtOld = mirrorPixels(groundBolt.x, groundBolt.y - antDrop, 3f, 3f);
        int groundNear = mirrorPixels(groundBolt.x, groundBolt.y - antDrop * 0.25f, 4f, 4f);
        int aaStillLow = mirrorPixels(antiAirBolt.x, antiAirBolt.y - antDrop, 4f, 4f);
        int aaNear = mirrorPixels(antiAirBolt.x, antiAirBolt.y - antDrop * 0.25f, 3f, 3f);
        System.out.printf("[BULLET-TRAJ] groundOld=%d groundNear=%d aaLow=%d aaNear=%d%n",
            groundAtOld, groundNear, aaStillLow, aaNear);
        check(groundAtOld == 0 && groundNear > 10, "ground-capable bullet reflection did not converge toward bullet");
        check(aaStillLow > 10 && aaNear == 0, "anti-air bullet reflection did not keep shooter relative offset");
    }

    private Bullet seaShot, iceShot, submergedShot;
    private float shotAge;

    private Bullet round(int x, int y, boolean underwater) {
        var type = new BasicBulletType(0.25f, 0f);
        type.lifetime = 180f;
        type.collides = false;
        type.hitEffect = type.despawnEffect = Fx.none;
        type.underwater = underwater;
        type.width = 6f;
        type.height = 16f;
        type.shrinkX = type.shrinkY = 0f;
        type.load();
        check(type.frontRegion.found(), "no bullet sprite");
        return type.create(null, Team.sharded, x * tilesize, y * tilesize, 0f);
    }

    private void checkRounds(boolean sea, boolean ice) {
        int a = mirrorPixels(seaShot.x, seaShot.y - 3.6f, 10f, 5f);
        int b = mirrorPixels(iceShot.x, iceShot.y - 3.6f, 10f, 5f);
        int c = mirrorPixels(submergedShot.x, submergedShot.y - 3.6f, 10f, 5f);
        System.out.printf("[ROUNDS] water=%d ice=%d submerged=%d%n", a, b, c);
        check((sea ? a > 30 : a == 0) && (ice ? b > 30 : b == 0) && c == 0, "bullet surface switch");
        check(seaShot.time == shotAge && seaShot.isAdded() && iceShot.isAdded(), "mirror changed live rounds");
    }

    private KeyBind unitKey, buildingKey;
    private byte[] bankBefore;

    private KeyBind bind(String name, KeyCode code) {
        check(KeyBind.all.count(k -> k.name.equals(name)) == 1, "duplicate or missing " + name);
        KeyBind key = KeyBind.all.find(k -> k.name.equals(name));
        check(key.defaultValue == KeyCode.unset, "occupied default key");
        key.value = new KeyBind.Axis(code);
        key.save();
        key.unset();
        key.load();
        check(key.value.key == code, "binding did not persist");
        return key;
    }

    private void visibility(boolean units, boolean buildings) {
        int aircraft = mirrorPixels(57 * tilesize, 26 * tilesize - 18f, 12f, 12f);
        int banks = 0;
        for (int i = 0; i < bankBefore.length; i += 4) if (changed(bankBefore, beforeLight, i)) banks++;
        int bullet = mirrorPixels(60 * tilesize, 23 * tilesize - 3.6f, 9f, 4f);
        System.out.printf("[HIDE] aircraft=%d banks=%d round=%d%n", aircraft, banks, bullet);
        check((units ? aircraft > 200 : aircraft == 0) && (buildings ? banks > 40 : banks == 0)
            && bullet > 30, "independent lighting keys");
    }

    private void keys() {
        // Inject into the actual keyboard, before the client polls justPressed.
        KeyCode key = switch (frame) {
            case 849, 855, 858, 864 -> KeyCode.f9;
            case 852 -> KeyCode.f10;
            default -> null;
        };
        if (key != null) Core.input.getKeyboard().keyDown(key);
        else if (frame >= 849 && frame <= 866) {
            Core.input.getKeyboard().keyUp(KeyCode.f9);
            Core.input.getKeyboard().keyUp(KeyCode.f10);
        }
    }

    private void mirrorStrength(String scene, float ambient) {
        check(beforeLight != null && afterLight != null, "missing reflection pass");
        int[] contrast = new int[2];
        for (int i = 0; i < beforeLight.length; i += 4) {
            int side = i / 4 % width < width / 2 ? 0 : 1;
            for (int j = i; j < i + 3; j++) contrast[side] += Math.abs((beforeLight[j] & 255) - (afterLight[j] & 255));
        }
        beforeLight = afterLight = null;
        if (reference[0] == 0) {
            check(contrast[0] > 10000 && contrast[1] > 10000, "missing baseline reflections");
            System.arraycopy(contrast, 0, reference, 0, 2);
        }
        float a = (float)contrast[0] / reference[0], b = (float)contrast[1] / reference[1];
        System.out.printf("[LIGHT] %s zenith=%.3f horizon=%.3f%n", scene, a, b);
        shot("light-" + scene);
        check(Math.abs(b - ambient) < 0.05f, "unlit control " + scene);
        check(state.rules.unitLight ? a > b + 0.15f && a <= 1.02f : Math.abs(a - ambient) < 0.05f,
            "reflection lighting " + scene);
    }

    @Override
    public void update() {
        try {
            keys();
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
                    Core.settings.put(iceRefractKey, true);
                }
                case 42 -> {
                    var refracted = shot("ice-refract");
                    int shifted = 0;
                    for (int i = 0; i < on.length; i += 4) if (changed(on, refracted, i)) shifted++;
                    System.out.printf("[ICE-REFRACT] shifted=%d%n", shifted);
                    check(shifted > 200, "optional ice highlight refraction had no effect");
                    Core.settings.put(iceRefractKey, false);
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
                case 60 -> {
                    state.set(State.paused);
                    heading = plane.rotation;
                    plane.rotation = 90f;
                    stockEngines = plane.type.engines;
                    plane.type.engines = new arc.struct.Seq<>();
                }
                case 62 -> {
                    baseline = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
                    addEngines();
                }
                case 63 -> {
                    checkExhaust(true);
                    Core.settings.put("detuned-string-reflections", false);
                }
                case 64 -> {
                    checkExhaust(false);
                    Core.settings.put("detuned-string-reflections", true);
                    plane.type.engines = stockEngines;
                    plane.rotation = heading;
                    state.set(State.playing);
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
                    originalMounts = plane.mounts;
                    plane.mounts = new WeaponMount[0];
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
                    // Read before the ship covers the short contact reflection.
                    baseline = afterLight;
                    Core.settings.put(waterKey, true);
                }
                case 378 -> {
                    black = afterLight;
                    probe.type.drawCell = true;
                }
                case 379 -> {
                    checkPaint(false);
                    // Isolate the sinking impulse. An open sea keeps moving
                    // after it dissipates; WaveUiTest covers that surface.
                    options.<Slider>find(water + "ocean").setValue(0f);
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
                    options.<Slider>find(water + "ocean").setValue(100f);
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
                    world.tile(67, 23).setAir();
                    world.tile(64, 20).setAir();
                    world.tile(60, 22).setAir();
                    var t = world.tile(63, 24);
                    t.setBlock(Blocks.foreshadow, Team.crux);
                    ((BaseTurretBuild)t.build).rotation = 270f;
                }
                case 676 -> {
                    checkEdges(100);
                    Core.settings.put("detuned-string-shadow-length", 50);
                }
                case 680 -> {
                    checkEdges(50);
                    Core.settings.put("detuned-string-shadow-length", 150);
                }
                case 684 -> {
                    checkEdges(150);
                    Core.settings.put("detuned-string-shadow-length", 100);
                }
                case 688 -> {
                    turret = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
                    elevation = ((Turret)Blocks.foreshadow).elevation;
                    ((Turret)Blocks.foreshadow).elevation = elevation + 5f;
                }
                case 692 -> {
                    checkTurret(true);
                    ((Turret)Blocks.foreshadow).elevation = elevation;
                    Core.settings.put("detuned-string-side-shadows", false);
                }
                case 696 -> {
                    turret = shot("foreshadow-stock");
                    ((Turret)Blocks.foreshadow).elevation = elevation + 5f;
                }
                case 700 -> {
                    ((Turret)Blocks.foreshadow).elevation = elevation;
                    checkTurret(false);
                    Core.settings.put("detuned-string-side-shadows", true);
                    Core.settings.put(binaryKey, true);
                }
                case 704 -> {
                    twinEdge();
                    twinScene();
                    Core.settings.put(binaryKey, false);
                }
                case 707 -> state.set(State.paused);
                case 710 -> {
                    off = shot("sun-single");
                    Core.settings.put(binaryKey, true);
                }
                case 713 -> {
                    on = shot("sun-twin");
                    twinUnits(off, on);
                    Core.settings.put(binaryKey, false);
                }
                case 716 -> {
                    check(java.util.Arrays.equals(off, ScreenUtils.getFrameBufferPixels(0, 0, width, height, false)),
                        "single sun not restored");
                    if (Boolean.getBoolean("lighting.both")) {
                        state.rules.planet = content.planet("detuned-string-chorda");
                        check(state.rules.planet != null, "missing Chorda");
                    }
                }
                case 720 -> {
                    if (Boolean.getBoolean("lighting.both")) {
                        var chorda = shot("sun-chorda");
                        check(!java.util.Arrays.equals(off, chorda), "Chorda should use both stars automatically");
                        state.rules.planet = mindustry.content.Planets.serpulo;
                    }
                    lightScene(false);
                }
                case 725 -> state.set(State.paused);
                case 729 -> {
                    mirrorStrength("off", 1f);
                    Core.settings.put(lightKey, true);
                    state.rules.ambientLight.a = 0f;
                }
                case 733 -> {
                    mirrorStrength("day", 1f);
                    state.rules.ambientLight.a = 0.78f;
                }
                case 737 -> {
                    mirrorStrength("night", 0.22f);
                    // Keep the right-hand aircraft dark as a simultaneous control.
                    UnitTypes.horizon.lightRadius = 0f;
                    state.rules.unitLight = true;
                }
                case 741 -> {
                    mirrorStrength("unit", 0.22f);
                    state.rules.unitLight = false;
                    UnitTypes.horizon.lightRadius = horizonLight;
                }
                case 745 -> {
                    mirrorStrength("extinguished", 0.22f);
                    Core.settings.put("drawlight", false);
                }
                case 749 -> {
                    mirrorStrength("no-lighting", 1f);
                    Core.settings.put("drawlight", true);
                    Core.settings.put(lightKey, false);
                    Core.settings.put("detuned-string-sky-reflection", true);
                    options.find(water + "off").fireClick();
                }
                case 753 -> {
                    mirrorStrength("vanilla", 0f);
                    check(!Core.settings.getBool(water + "enabled") && Core.settings.getBool("detuned-string-reflections"),
                        "vanilla mode changed individual controls");
                    options.find(water + "balanced").fireClick();
                    bankScene();
                    Core.settings.put(lengthKey, 100);
                }
                case 755 -> {
                    checkBank(64, 24, 96, -6, true);
                    checkBank(64, 24, 96, -10, false);
                    Core.settings.put(lengthKey, 0);
                }
                case 756 -> {
                    checkBank(64, 24, 96, -2, false);
                    checkBank(55, 18, 32, -2, true);
                    Core.settings.put(lengthKey, 65);
                }
                case 757 -> {
                    shot("bank-contours");
                    checkBanks();
                }
                case 761 -> {
                    checkOpenDoor();
                    Core.settings.put("detuned-string-side-shadows", true);
                    overflight();
                }
                case 765 -> {
                    checkFlight(true);
                    // Remove the shading surge tower north of the node to expose the bevel corner to direct sun.
                    world.tile(56, 26).setAir();
                }
                case 768 -> {
                    checkFlight(false);
                    ui.settings.show();
                }
                case 777 -> {
                    Table menu = Reflect.get(ui.settings, "menu");
                    menu.find(e -> e instanceof TextButton b && b.getText().toString().equals("光影")).fireClick();
                }
                case 785 -> {
                    Collapser fold = options.find(water + "sliders");
                    Button balanced = options.find(water + "balanced");
                    check(fold.isCollapsed() && balanced.isChecked(), "default preset and collapsed sliders");
                    shot("lighting-presets");
                    Collapser section = options.find(water + "reflection-controls");
                    Label warning = options.find(water + "warning");
                    check(section.isCollapsed() && warning.getText().toString().contains("尚未优化"), "reflection section");
                    options.find(water + "reflections").fireClick();
                }
                case 787 -> {
                    Collapser section = options.find(water + "reflection-controls");
                    check(!section.isCollapsed(), "reflection controls hidden");
                    shot("lighting-reflections");
                    options.find(airKey).fireClick();
                    options.find(bulletsKey).fireClick();
                    options.<Slider>find(lengthKey).setValue(40f);
                    options.find(water + "reflections").fireClick();
                    options.find(water + "fine").fireClick();
                    options.find(water + "details").fireClick();
                }
                case 789 -> {
                    Collapser fold = options.find(water + "sliders");
                    Slider foam = options.find(water + "foam");
                    check(!fold.isCollapsed() && foam.getValue() > 100f && foam.getMaxValue() == 150f,
                        "detailed preset and slider range");
                    foam.setValue(65f);
                }
                case 793 -> {
                    Label mode = options.find(water + "mode");
                    check(mode.getText().toString().equals("自定义"), "custom preset");
                    shot("lighting-custom");
                    Core.settings.manualSave();
                    Core.settings.load();
                    check(Core.settings.getInt(water + "foam") == 65, "foam not saved");
                    check(!Core.settings.getBool(airKey) && !Core.settings.getBool(bulletsKey)
                        && Core.settings.getInt(lengthKey) == 40, "reflection options not saved");
                    options.find(water + "off").fireClick();
                }
                case 797 -> {
                    check(!Core.settings.getBool(water + "enabled"), "vanilla preset");
                    TextButton nativeButton = options.find(water + "off");
                    Label mode = options.find(water + "mode");
                    check(nativeButton.isChecked() && nativeButton.getText().toString().equals("原生")
                        && mode.getText().toString().equals("原生"), "native preset label");
                    shot("lighting-vanilla");
                    options.getChildren().peek().fireClick(); // native Reset to Defaults
                }
                case 801 -> {
                    Button balanced = options.find(water + "balanced");
                    check(Core.settings.getBool(water + "enabled") && balanced.isChecked(), "reset to balanced");
                    check(Core.settings.getBool(airKey) && Core.settings.getBool(bulletsKey)
                        && Core.settings.getInt(lengthKey) == 65, "reflection defaults not restored");
                    for (String key : new String[]{"hull", "spread", "dispersion", "foam", "turbulence", "lighting", "rain", "wind", "ocean", "breakers", "spray"}) {
                        Slider s = options.find(water + key);
                        check(s.getValue() == 100f && Core.settings.getInt(water + key) == 100, "reset " + key);
                    }
                    Core.settings.manualSave();
                    System.out.println("[PASS] Lighting presets, native rendering, custom sliders and reset");
                    ui.settings.hide(null);
                    lightScene(true);
                }
                case 805, 809 -> {
                    if (frame == 809) checkBarrel(2);
                    state.set(State.paused);
                    probeBody(frame == 805 ? ship : plane);
                    probe.rotation = 90f;
                }
                case 806, 810 -> barrel();
                case 807, 811 -> checkBarrel(0);
                case 808, 812 -> checkBarrel(1);
                case 813 -> checkBarrel(2);
                case 815 -> {
                    baseline = afterLight;
                    Fx.shootBig.at(ship.x + 16f, ship.y, 0f, Color.white, ship);
                }
                case 816 -> {
                    checkFlash();
                    // Switch plane to an untextured air type to verify air-reflection-compat toggling.
                    plane.type = untexturedAir(UnitTypes.zenith);
                    stockEngines = plane.type.engines;
                    plane.type.engines = new arc.struct.Seq<>();
                    plane.rotation = 90f;
                }
                case 817 -> {
                    baseline = lightPixels();
                    addEngines();
                }
                case 818 -> {
                    checkExhaust(true);
                    checkPlane(true);
                    Core.settings.put(airKey, false);
                }
                case 819 -> {
                    checkPlane(false);
                    checkExhaust(false);
                    ship.remove();
                    plane.set(57 * tilesize, 25 * tilesize);
                    state.set(State.playing);
                }
                case 821 -> state.set(State.paused);
                case 822 -> {
                    checkPlane(false);
                    baseline = lightPixels();
                    Core.settings.put(waterKey, false);
                }
                case 823 -> {
                    check(java.util.Arrays.equals(baseline, lightPixels()), "missing belly altered the stock water shadow");
                    Core.settings.put(airKey, true);
                    Core.settings.put(waterKey, true);
                }
                case 824 -> {
                    checkPlane(true);
                    plane.type.engines = stockEngines;
                    plane.remove();
                    Core.settings.put(airKey, false);
                    // Built-in vanilla underside (zenith) must reflect with compatibility off,
                    // and explicit <unit>-underside (eclipse override) must override built-ins without leaking cell outside.
                    Pixmap px = new Pixmap(32, 32);
                    px.fill(0x24ffcaff);
                    marker = new Texture(px);
                    px.dispose();
                    Core.atlas.addRegion(UnitTypes.eclipse.name + "-underside", marker, 0, 0, 32, 32);
                    plane = unit(UnitTypes.eclipse, 62, 26, 90);
                    state.set(State.playing);
                }
                case 827 -> {
                    state.set(State.paused);
                    plane.rotation = 90f;
                }
                case 828, 829 -> {
                    float y = plane.y - 0.47f * plane.hitSize - 9f * plane.elevation;
                    int centre = mirrorPixels(plane.x, y, 3f, 3f);
                    int wing = mirrorPixels(plane.x + 10f, y, 4f, 4f);
                    check(centre > 200 && wing == 0, "dedicated underside " + centre + "/" + wing);
                    Core.settings.put(airKey, true);
                    if (frame == 829) {
                        plane.remove();
                        seaShot = round(58, 25, false);
                        iceShot = round(69, 25, false);
                        submergedShot = round(58, 20, true);
                        state.set(State.playing);
                    }
                }
                case 833 -> {
                    state.set(State.paused);
                    shotAge = seaShot.time;
                }
                case 834 -> {
                    checkRounds(true, true);
                    shot("projectiles");
                    Core.settings.put(bulletsKey, false);
                }
                case 835 -> {
                    checkRounds(false, false);
                    shot("projectiles-off");
                    Core.settings.put(bulletsKey, true);
                    Core.settings.put(iceKey, false);
                }
                case 836 -> {
                    checkRounds(true, false);
                    Core.settings.put(waterKey, false);
                    Core.settings.put(iceKey, true);
                }
                case 837 -> {
                    checkRounds(false, true);
                    Core.settings.put(waterKey, true);
                    seaShot.rotation(90f);
                }
                case 838 -> {
                    float x = seaShot.x, y = seaShot.y - 3.6f;
                    check(mirrorPixels(x, y + 4f, 1f, 1f) > 10 && mirrorPixels(x + 6f, y, 1f, 1f) == 0,
                        "reflected round did not turn");
                    seaShot.remove();
                    iceShot.remove();
                }
                case 839 -> {
                    check(mirrorPixels(seaShot.x, seaShot.y - 3.6f, 10f, 10f) == 0, "removed round still reflected");
                    submergedShot.remove();
                    // Compare only the compatibility option against the same paused scene.
                    for (int x : new int[]{57, 70}) {
                        unit(UnitTypes.zenith, x, 26, 42);
                        round(x + 3, 23, false);
                        world.tile(x + 2, 20).setBlock(Blocks.powerNodeLarge, Team.sharded);
                        world.tile(x + 1, 20).setBlock(Blocks.titaniumWall, Team.sharded);
                    }
                    unit(UnitTypes.risso, 55, 20, 32);
                    unit(UnitTypes.dagger, 68, 20, 32);
                    state.set(State.playing);
                }
                case 844 -> state.set(State.paused);
                case 845 -> {
                    shot("compat-on");
                    Core.settings.put(airKey, false);
                }
                case 846 -> {
                    shot("compat-off");
                    Core.settings.put(airKey, true);
                    System.out.println("[PASS] Compatibility, dedicated underside, ice exhaust and live projectile mirrors");
                    unitKey = bind("detuned-string-unit-lighting", KeyCode.f9);
                    buildingKey = bind("detuned-string-building-lighting", KeyCode.f10);
                }
                case 849 -> visibility(true, true);
                case 852 -> visibility(false, true);
                case 855 -> {
                    visibility(false, false);
                    buildingKey.value = new KeyBind.Axis(KeyCode.f9);
                }
                case 858 -> visibility(true, true);
                case 861 -> {
                    visibility(false, false);
                    unitKey.resetToDefault();
                    buildingKey.resetToDefault();
                    ui.controls.show();
                }
                case 864 -> {
                    ScrollPane pane = ui.controls.find(e -> e instanceof ScrollPane);
                    pane.setScrollY(pane.getMaxY());
                    pane.updateVisualScroll();
                    unitKey.value = new KeyBind.Axis(KeyCode.f9);
                }
                case 869 -> {
                    for (String text : new String[]{"切换单位光影", "切换建筑光影"}) {
                        check(ui.controls.find(e -> e instanceof Label l && l.getText().toString().equals(text)) != null,
                            "missing key label " + text);
                    }

                    ui.controls.hide(null);
                }
                case 875 -> {
                    visibility(true, true);
                    unitKey.resetToDefault();
                    ui.controls.show();
                }
                case 881 -> {
                    ScrollPane pane = ui.controls.find(e -> e instanceof ScrollPane);
                    pane.setScrollY(pane.getMaxY());
                    pane.updateVisualScroll();
                }
                case 888 -> {
                    shot("lighting-keys");
                    System.out.println("[PASS] Native lighting key bindings, shared key, reset and dialog guard");
                    ui.controls.hide(null);
                    showcaseScene();
                }
                case 892 -> {
                    state.set(State.paused);
                }
                case 894 -> {
                    checkBoulderAndOcclusion();
                    showcaseWaterScene();
                }
                case 898 -> {
                    state.set(State.paused);
                }
                case 900 -> {
                    checkBoostAndBullets();
                    groundBolt.time = 75f;
                    antiAirBolt.time = 75f;
                }
                case 903 -> {
                    checkBulletLifetimeConvergence();
                    System.out.println("[PASS] Lighting, ice, vanilla wrecks, building edges, twin suns, local lights, boulder contours, non-duplicate occlusion, bullet trajectory, laser bolt width and boost mech feet");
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
