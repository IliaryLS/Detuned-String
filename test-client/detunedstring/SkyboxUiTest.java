package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.Pixmap;
import arc.graphics.PixmapIO;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.ai.UnitStance;
import mindustry.content.Blocks;
import mindustry.content.Planets;
import mindustry.content.UnitTypes;
import mindustry.core.GameState.State;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.type.Planet;
import mindustry.type.Sector;
import mindustry.world.Block;
import mindustry.world.Tile;

import java.lang.reflect.Proxy;

import static mindustry.Vars.*;

/** Live OpenGL verification for the unified S3 Skybox, Chorda binary/ring sky, Tier-3 SkyProvider API, and dynamic space backdrop. */
public class SkyboxUiTest extends ClientLauncher {
    private static final String skyKey = "detuned-string-sky-reflection";
    private static final String strengthKey = "detuned-string-sky-strength";
    private static final String backdropKey = "detuned-string-space-backdrop";
    private static final String waterKey = "detuned-string-reflections";
    private static final String iceKey = "detuned-string-ice-reflections";
    private static final String binaryKey = "detuned-string-binary-sun";
    private static final int width = 1280, height = 800;
    private static Fi dir;

    private boolean fullMod;
    private int frame;
    private UiEphemeris ephemeris;
    private Planet chorda;
    private Sector chordaSector;
    private byte[] skyOff, skyOn, skyPaused2, duskShot, eclipseShot, nightShot;
    private byte[] orbBase, orbPanned, orbStatic;
    private byte[] standaloneOff, standaloneOn, standaloneBinary, providerOn;
    private Object registeredProvider;
    private Class<?> surfaceEffectsClass;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = width;
        cfg.height = height;
        new SdlApplication(new SkyboxUiTest(), cfg);
    }

    private void check(boolean ok, String why) {
        if (!ok) throw new AssertionError("frame " + frame + " " + why);
    }

    private byte[] snap(String name) {
        byte[] raw = ScreenUtils.getFrameBufferPixels(0, 0, width, height, true);
        if (name != null) {
            Pixmap pm = new Pixmap(width, height);
            pm.pixels.put(raw);
            pm.pixels.position(0);
            PixmapIO.writePng(dir.child(name + ".png"), pm);
            pm.dispose();
        }
        return ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
    }

    private static boolean changed(byte[] a, byte[] b, int i) {
        return Math.abs((a[i] & 255) - (b[i] & 255)) > 2
            || Math.abs((a[i + 1] & 255) - (b[i + 1] & 255)) > 2
            || Math.abs((a[i + 2] & 255) - (b[i + 2] & 255)) > 2;
    }

    private float[] avgRgb(byte[] px, float tileX, float tileY, int halfW, int halfH) {
        Vec2 p = Core.camera.project(tileX * tilesize, tileY * tilesize);
        int cx = Math.round(p.x), cy = Math.round(p.y);
        double r = 0, g = 0, b = 0;
        int n = 0;
        for (int j = Math.max(0, cy - halfH); j <= Math.min(height - 1, cy + halfH); j++) {
            for (int i = Math.max(0, cx - halfW); i <= Math.min(width - 1, cx + halfW); i++) {
                int k = (j * width + i) * 4;
                r += px[k] & 255;
                g += px[k + 1] & 255;
                b += px[k + 2] & 255;
                n++;
            }
        }
        return n == 0 ? new float[]{0f, 0f, 0f} : new float[]{(float)(r / n), (float)(g / n), (float)(b / n)};
    }

    private int diffCount(byte[] a, byte[] b, Block floorFilter) {
        int count = 0;
        for (int i = 0; i < a.length; i += 4) {
            if (!changed(a, b, i)) continue;
            if (floorFilter != null) {
                var w = Core.camera.unproject(i / 4 % width + 0.5f, i / 4 / width + 0.5f);
                Tile t = world.tileWorld(w.x, w.y);
                if (t == null || t.floor() != floorFilter) continue;
            }
            count++;
        }
        return count;
    }

    private int diffCountOuterVoid(byte[] a, byte[] b, boolean leftSide) {
        int count = 0;
        int x0 = leftSide ? 220 : 880;
        int x1 = leftSide ? 440 : 1120;
        for (int y = 120; y < height - 120; y++) {
            for (int x = x0; x < x1; x++) {
                int i = (y * width + x) * 4;
                if (changed(a, b, i)) count++;
            }
        }
        return count;
    }

    private void checkSettings() {
        fullMod = mods.locateMod("detuned-string") != null;
        var categories = ui.settings.getCategories().select(c -> c.name.equals("光影"));
        check(categories.size == 1, "expected 1 lighting category, got " + categories.size);
        var settings = categories.first().table.getSettings();
        check(settings.count(s -> skyKey.equals(s.name)) == 1 && Boolean.TRUE.equals(Core.settings.getDefault(skyKey)),
            "sky reflection setting default");
        check(settings.count(s -> strengthKey.equals(s.name)) == 1 && Integer.valueOf(100).equals(Core.settings.getDefault(strengthKey)),
            "sky strength setting default");
        check(settings.count(s -> backdropKey.equals(s.name)) == 1 && Boolean.TRUE.equals(Core.settings.getDefault(backdropKey)),
            "space backdrop setting default");
        check("天空盒反射".equals(Core.bundle.get("setting." + skyKey + ".name")), "sky reflection zh label");
        check("天空盒反射强度".equals(Core.bundle.get("setting." + strengthKey + ".name")), "sky strength zh label");
        check("动态太空背景".equals(Core.bundle.get("setting." + backdropKey + ".name")), "space backdrop zh label");
        System.out.println("[PASS] Skybox settings and localized labels verified (fullMod=" + fullMod + ")");
    }

    private void loadCoastalScene(Planet planet) {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Skybox Coastal QA"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.lighting = false;
        state.rules.planet = planet;
        state.rules.sector = null;
        state.rules.planetBackground = null;
        world.loadGenerator(128, 96, tiles -> {
            for (int x = 0; x < tiles.width; x++) {
                for (int y = 0; y < tiles.height; y++) {
                    int shore = 64 + Math.round(2.4f * Mathf.sin(y * 0.28f));
                    Block fl;
                    if (x < shore - 3) fl = Blocks.deepwater;
                    else if (x < shore) fl = Blocks.water;
                    else if (y > 68) fl = Blocks.snow;
                    else if (x < shore + 24) fl = Blocks.ice;
                    else fl = Blocks.redIce;
                    tiles.set(x, y, new Tile(x, y, fl, Blocks.air, Blocks.air));
                }
            }
            tiles.getn(98, 76).setBlock(Blocks.coreShard, Team.sharded);
            for (int y = 44; y <= 49; y++) {
                tiles.getn(70, y).setBlock(Blocks.titaniumWall, Team.sharded);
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
        Core.settings.put("detuned-string-water-enabled", true);
        Core.settings.put("detuned-string-side-shadows", true);
        Core.settings.put(waterKey, true);
        Core.settings.put(iceKey, true);
        Core.settings.put(skyKey, true);
        Core.settings.put(strengthKey, 100);
        Core.settings.put(backdropKey, true);
        ui.hudfrag.shown = false;
        renderer.setScale(4f);
        Core.camera.position.set(64 * tilesize, 48 * tilesize);
        Core.camera.update();

        Unit plane = UnitTypes.zenith.spawn(Team.sharded, 56 * tilesize, 52 * tilesize);
        plane.rotation = 35f;
        if (plane.isCommandable()) plane.command().setStance(UnitStance.holdFire);
        Unit ship = UnitTypes.risso.spawn(Team.sharded, 48 * tilesize, 42 * tilesize);
        ship.rotation = 20f;
        if (ship.isCommandable()) ship.command().setStance(UnitStance.holdFire);
    }

    private void loadOrbitalScene(Planet planet) {
        Core.settings.put("detach-camera", true);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("skipcoreanimation", true);
        Core.settings.put("screenshake", 0);
        Core.settings.put("fpscap", 0);
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Skybox Orbital QA"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.lighting = false;
        state.rules.planet = planet;
        state.rules.sector = null;
        PlanetParams bg = new PlanetParams();
        bg.planet = planet;
        bg.zoom = 0.78f;
        bg.camPos.set(1.2f, 0.55f, 1.5f);
        bg.drawSkybox = true;
        bg.alwaysDrawAtmosphere = true;
        state.rules.planetBackground = bg;
        world.loadGenerator(96, 96, tiles -> {
            for (int x = 0; x < tiles.width; x++) {
                for (int y = 0; y < tiles.height; y++) {
                    boolean deck = x >= 46 && x <= 50 && y >= 46 && y <= 50;
                    tiles.set(x, y, new Tile(x, y, deck ? Blocks.metalFloor : Blocks.empty, Blocks.air, Blocks.air));
                }
            }
            tiles.getn(48, 48).setBlock(Blocks.coreShard, Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        ui.hudfrag.shown = false;
        renderer.setScale(4f);
        Core.camera.position.set(48 * tilesize, 48 * tilesize);
        Core.camera.update();
    }

    private void installCustomProvider(Planet planet) throws Exception {
        var mod = mods.locateMod(fullMod ? "detuned-string" : "detuned-string-lighting");
        String pkg = fullMod ? "detunedstring.graphics" : "detunedstring.lighting.graphics";
        surfaceEffectsClass = mod.loader.loadClass(pkg + ".SurfaceEffects");
        Class<?> providerIf = mod.loader.loadClass(pkg + ".SurfaceEffects$SkyProvider");
        Class<?> stateCls = mod.loader.loadClass(pkg + ".SurfaceEffects$SkyState");
        Class<?> lightCls = mod.loader.loadClass(pkg + ".SurfaceEffects$CelestialLight");

        registeredProvider = Proxy.newProxyInstance(mod.loader, new Class<?>[]{providerIf}, (proxy, method, args) -> {
            if ("sampleSky".equals(method.getName())) {
                Object out = args[2];
                ((Color)stateCls.getField("atmosphereZenith").get(out)).set(0.58f, 0.08f, 0.56f, 1f);
                ((Color)stateCls.getField("atmosphereHorizon").get(out)).set(0.95f, 0.25f, 0.72f, 1f);
                ((Color)stateCls.getField("twilightColor").get(out)).set(0.18f, 0.96f, 0.55f, 1f);
                stateCls.getField("atmosphereDensity").setFloat(out, 1.15f);
                stateCls.getField("reflectionStrength").setFloat(out, 1.25f);
                stateCls.getField("iceReflectionStrength").setFloat(out, 1.25f);
                stateCls.getField("daylight").setFloat(out, 0.95f);
                stateCls.getField("nightFactor").setFloat(out, 0.05f);
                stateCls.getField("starCount").setInt(out, 0);
                Object star = stateCls.getMethod("addStar").invoke(out);
                lightCls.getMethod("set", float.class, float.class, float.class, Color.class, float.class, float.class, float.class, float.class)
                    .invoke(star, -0.22f, 0.18f, 0.95f, Color.valueOf("ff55dd"), 1.6f, 1f, 0.09f, 1.4f);
                return null;
            }
            if ("renderSkyDome".equals(method.getName()) || "configureSpaceBackdrop".equals(method.getName())) {
                return Boolean.FALSE;
            }
            return null;
        });
        surfaceEffectsClass.getMethod("registerSkyProvider", Planet.class, providerIf)
            .invoke(null, planet, registeredProvider);
    }

    private void removeCustomProvider(Planet planet) throws Exception {
        if (surfaceEffectsClass != null) {
            surfaceEffectsClass.getMethod("unregisterSkyProvider", Planet.class).invoke(null, planet);
        }
    }

    private boolean started;
    private boolean lockCoastalCam;

    @Override
    public void update() {
        try {
            super.update();
            if (!clientLoaded) return;
            frame++;
            if (frame >= 8 && frame < 24 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            if (!started) {
                if (frame < 8) return;
                started = true;
                checkSettings();
                if (fullMod) {
                    chorda = content.planet("detuned-string-chorda");
                    check(chorda != null, "missing chorda planet");
                    chordaSector = chorda.sectors.get(2);
                    ephemeris = new UiEphemeris();
                    ephemeris.setDay(0.74);
                    Events.run(EventType.Trigger.preDraw, () -> {
                        if (ephemeris != null && state != null && state.rules != null && state.rules.planet == chorda) {
                            ephemeris.apply();
                        }
                    });
                    loadCoastalScene(chorda);
                } else {
                    loadCoastalScene(Planets.serpulo);
                }
                lockCoastalCam = true;
                frame = 0;
                return;
            }
            if (!state.isGame()) return;
            if (lockCoastalCam) {
                Core.camera.position.set(64 * tilesize, 48 * tilesize);
                Core.camera.update();
            }
            if (fullMod) stepFullMod();
            else stepStandalone();
        } catch (Throwable ex) {
            ex.printStackTrace();
            Core.app.exit();
            throw new RuntimeException(ex);
        }
    }

    private void loadSeamScene() {
        lockCoastalCam = false;
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Shadow Seam Zoom QA"));
        state.rules.canGameOver = state.rules.pvpAutoPause = state.rules.waves = false;
        state.rules.lighting = false;
        state.rules.planet = Planets.serpulo;
        state.rules.sector = null;
        state.rules.planetBackground = null;
        world.loadGenerator(64, 64, tiles -> {
            for (int x = 0; x < tiles.width; x++) {
                for (int y = 0; y < tiles.height; y++) {
                    tiles.set(x, y, new Tile(x, y, Blocks.stone, Blocks.air, Blocks.air));
                }
            }
            tiles.getn(12, 12).setBlock(Blocks.coreShard, Team.sharded);
            tiles.getn(32, 34).setBlock(Blocks.surgeSmelter, Team.sharded);
            tiles.getn(34, 31).setBlock(Blocks.titaniumWallLarge, Team.sharded);
            tiles.getn(28, 34).setBlock(Blocks.titaniumWallLarge, Team.sharded);
            // L-bend conveyors (south->east bend at (28,31) with chamfered bottom-left corner,
            // and east->north bend at (30,31) with chamfered bottom-right corner) for corner chamfer shadow QA.
            tiles.getn(28, 32).setBlock(Blocks.titaniumConveyor, Team.sharded, 3); // heading south
            tiles.getn(28, 31).setBlock(Blocks.titaniumConveyor, Team.sharded, 0); // corner: north->east (chamfer at bottom-left!)
            tiles.getn(29, 31).setBlock(Blocks.titaniumConveyor, Team.sharded, 0); // heading east
            tiles.getn(30, 31).setBlock(Blocks.titaniumConveyor, Team.sharded, 1); // corner: west->north
            tiles.getn(30, 32).setBlock(Blocks.titaniumConveyor, Team.sharded, 1); // heading north
        });
        player.team(Team.sharded);
        logic.play();
        state.set(State.paused);
        Core.settings.put("detuned-string-side-shadows", true);
        ui.hudfrag.shown = false;
        renderer.setScale(2.73f);
        Core.camera.position.set(32 * tilesize + 1.3f, 33 * tilesize + 0.7f);
        Core.camera.update();
    }

    private void stepFullMod() throws Exception {
        switch (frame) {
            case 40 -> {
                state.set(State.paused);
                state.rules.sector = chordaSector;
                ephemeris.setDay(0.74);
                Core.settings.put(skyKey, false);
            }
            case 43 -> {
                skyOff = snap(null);
                Core.settings.put(skyKey, true);
            }
            case 47 -> {
                skyOn = snap("skybox-chorda-midday");
                int waterDiff = diffCount(skyOff, skyOn, Blocks.deepwater) + diffCount(skyOff, skyOn, Blocks.water);
                int iceDiff = diffCount(skyOff, skyOn, Blocks.ice) + diffCount(skyOff, skyOn, Blocks.redIce);
                int snowDiff = diffCount(skyOff, skyOn, Blocks.snow);
                System.out.printf("[SKY-CHORDA-MIDDAY] waterDiff=%d iceDiff=%d snowLeak=%d%n", waterDiff, iceDiff, snowDiff);
                check(waterDiff > 5000, "Chorda midday water sky reflection too weak: " + waterDiff);
                check(iceDiff > 5000, "Chorda midday ice sky reflection too weak: " + iceDiff);
                check(snowDiff == 0, "Sky reflection leaked onto snow: " + snowDiff);
                Time.setInternalTime(Time.getInternalTime() + 45f);
            }
            case 50 -> {
                skyPaused2 = snap(null);
                int iceDrift = diffCount(skyOn, skyPaused2, Blocks.ice) + diffCount(skyOn, skyPaused2, Blocks.redIce);
                float[] aIce = avgRgb(skyOn, 76, 48, 25, 25);
                float[] bIce = avgRgb(skyPaused2, 76, 48, 25, 25);
                System.out.printf("[SKY-ICE-STEADY] pausedIceDrift=%d cam=(%.2f,%.2f) a=(%.1f,%.1f,%.1f) b=(%.1f,%.1f,%.1f)%n",
                    iceDrift, Core.camera.position.x, Core.camera.position.y,
                    aIce[0], aIce[1], aIce[2], bIce[0], bIce[1], bIce[2]);
                check(iceDrift == 0, "Still ice sky reflection flickered/drifted while paused: " + iceDrift);

                // Binary dusk: Yaoyang low warm sunset + Chaoyang cool zenith
                ephemeris.setDay(0.47);
            }
            case 54 -> {
                duskShot = snap("skybox-chorda-dusk");
                float[] midIce = avgRgb(skyOn, 76, 48, 25, 25);
                float[] duskIce = avgRgb(duskShot, 76, 48, 25, 25);
                float[] midWater = avgRgb(skyOn, 48, 48, 25, 25);
                float[] duskWater = avgRgb(duskShot, 48, 48, 25, 25);
                System.out.printf("[SKY-CHORDA-DUSK] midWater=(%.1f,%.1f,%.1f) duskWater=(%.1f,%.1f,%.1f) midIce=(%.1f,%.1f,%.1f) duskIce=(%.1f,%.1f,%.1f)%n",
                    midWater[0], midWater[1], midWater[2], duskWater[0], duskWater[1], duskWater[2],
                    midIce[0], midIce[1], midIce[2], duskIce[0], duskIce[1], duskIce[2]);
                check(diffCount(skyOn, duskShot, Blocks.ice) > 2000, "Chorda binary dusk did not shift ice sky reflection");
                check(diffCount(skyOn, duskShot, Blocks.deepwater) > 2000, "Chorda binary dusk did not shift water sky reflection");

                // Primary ring eclipse transit
                ephemeris.setDay(91.0 / 144.0);
            }
            case 58 -> {
                eclipseShot = snap("skybox-chorda-eclipse");
                int ecDiff = diffCount(skyOn, eclipseShot, Blocks.ice);
                System.out.printf("[SKY-CHORDA-ECLIPSE] iceDiffVsMidday=%d%n", ecDiff);
                check(ecDiff > 1500, "Chorda ring eclipse did not alter ice sky reflection");

                // Starry night + twin moons
                ephemeris.setDay(0.0);
            }
            case 62 -> {
                nightShot = snap("skybox-chorda-night");
                float[] midIce = avgRgb(skyOn, 76, 48, 25, 25);
                float[] nightIce = avgRgb(nightShot, 76, 48, 25, 25);
                System.out.printf("[SKY-CHORDA-NIGHT] midIce=(%.1f,%.1f,%.1f) nightIce=(%.1f,%.1f,%.1f)%n",
                    midIce[0], midIce[1], midIce[2], nightIce[0], nightIce[1], nightIce[2]);
                check(nightIce[2] < midIce[2] - 8f, "Chorda night sky was not darker than midday on ice");

                // Orbital / space dynamic backdrop with live ephemeris + camera parallax
                lockCoastalCam = false;
                ephemeris.setDay(0.74);
                loadOrbitalScene(chorda);
            }
            case 106 -> {
                state.set(State.paused);
                orbBase = snap("skybox-orbital-backdrop");
                Core.camera.position.add(10 * tilesize, 6 * tilesize);
                Core.camera.update();
            }
            case 110 -> {
                orbPanned = snap(null);
                int orbShift = diffCountOuterVoid(orbBase, orbPanned, false);
                System.out.printf("[SKY-ORBITAL-PARALLAX] outerVoidChanged=%d%n", orbShift);
                check(orbShift > 300, "Dynamic space backdrop did not shift with camera parallax: " + orbShift);

                // Verify disabling dynamic space backdrop keeps background frozen
                Core.settings.put(backdropKey, false);
                Core.camera.position.set(48 * tilesize, 48 * tilesize);
                Core.camera.update();
            }
            case 113 -> {
                orbStatic = snap(null);
                Core.camera.position.add(10 * tilesize, -6 * tilesize);
                Core.camera.update();
            }
            case 116 -> {
                byte[] orbStatic2 = snap(null);
                int staticShift = diffCountOuterVoid(orbStatic, orbStatic2, false);
                System.out.printf("[SKY-ORBITAL-OFF] outerVoidChanged=%d%n", staticShift);
                check(staticShift == 0, "Disabled space backdrop still mutated empty void: " + staticShift);
                ephemeris.restore();
                // Fractional-zoom shadow seam + conveyor bend chamfer verification (2.73x zoom on stone floor)
                loadSeamScene();
            }
            case 160 -> {
                byte[] seamImg = snap("shadow-seam-273x");
                // Sample a horizontal line 1px below surgeSmelter's bottom edge (y = 32.5 tiles):
                // ensure it is darker than unshadowed open stone floor far away (22, 32).
                float[] openStone = avgRgb(seamImg, 22, 32, 12, 12);
                float openLum = (openStone[0] + openStone[1] + openStone[2]) / 3f;
                Vec2 bottomEdge = Core.camera.project(32 * tilesize, 32.5f * tilesize);
                int by = Math.round(bottomEdge.y);
                int bx = Math.round(bottomEdge.x);
                int unshadowedSeam = 0;
                for (int dx = -18; dx <= 18; dx++) {
                    int k = ((by - 1) * width + (bx + dx)) * 4;
                    float lum = ((seamImg[k] & 255) + (seamImg[k + 1] & 255) + (seamImg[k + 2] & 255)) / 3f;
                    if (lum > openLum * 0.92f) unshadowedSeam++;
                }
                // Check conveyor L-bends at (28, 31) and (30, 31):
                // - SW outer bevel tip (27.33, 30.33) outside the 45-degree chamfered shadow of (28,31) stays lit
                // - SE chamfered corner (30.44, 30.44) of (30,31) stays lit
                // - South edge below straight arm (29.0, 30.36) is shadowed.
                float[] swCornerRgb = avgRgb(seamImg, 27.33f, 30.33f, 1, 1);
                float[] seCornerRgb = avgRgb(seamImg, 30.44f, 30.44f, 1, 1);
                float[] armShadowRgb = avgRgb(seamImg, 29.0f, 30.36f, 1, 1);
                float swCornerLum = (swCornerRgb[0] + swCornerRgb[1] + swCornerRgb[2]) / 3f;
                float seCornerLum = (seCornerRgb[0] + seCornerRgb[1] + seCornerRgb[2]) / 3f;
                float armShadowLum = (armShadowRgb[0] + armShadowRgb[1] + armShadowRgb[2]) / 3f;
                System.out.printf("[SHADOW-SEAM-2.73x] openLum=%.1f brightGapPixels=%d/37 swBevelLum=%.1f seChamferLum=%.1f convArmShadowLum=%.1f%n",
                    openLum, unshadowedSeam, swCornerLum, seCornerLum, armShadowLum);
                check(unshadowedSeam == 0, "Bright hairline seam detected below building at 2.73x zoom: " + unshadowedSeam);
                check(swCornerLum > armShadowLum + 10f, "SW conveyor bend cast square shadow instead of 45-degree chamfered shadow");
                check(seCornerLum > armShadowLum + 10f, "SE conveyor bend cast square shadow instead of 45-degree chamfered shadow");
                System.out.println("[PASS] Full-mod Chorda Skybox + Orbital Backdrop + Fractional-Zoom Shadow Seam + Conveyor Chamfer QA PASSED");
                Core.app.exit();
            }
        }
    }

    private void stepStandalone() throws Exception {
        switch (frame) {
            case 40 -> {
                state.set(State.paused);
                Core.settings.put(skyKey, false);
            }
            case 43 -> {
                standaloneOff = snap(null);
                Core.settings.put(skyKey, true);
            }
            case 47 -> {
                standaloneOn = snap("skybox-standalone-serpulo");
                int waterDiff = diffCount(standaloneOff, standaloneOn, Blocks.deepwater) + diffCount(standaloneOff, standaloneOn, Blocks.water);
                int iceDiff = diffCount(standaloneOff, standaloneOn, Blocks.ice) + diffCount(standaloneOff, standaloneOn, Blocks.redIce);
                int snowDiff = diffCount(standaloneOff, standaloneOn, Blocks.snow);
                System.out.printf("[SKY-STANDALONE] waterDiff=%d iceDiff=%d snowLeak=%d%n", waterDiff, iceDiff, snowDiff);
                check(waterDiff > 4000, "Standalone Serpulo water sky reflection missing: " + waterDiff);
                check(iceDiff > 4000, "Standalone Serpulo ice sky reflection missing: " + iceDiff);
                check(snowDiff == 0, "Standalone sky reflection leaked onto snow: " + snowDiff);

                // Toggle virtual binary sun simulation on standalone vanilla map
                Core.settings.put(binaryKey, true);
            }
            case 51 -> {
                standaloneBinary = snap("skybox-standalone-binary");
                int binDiff = diffCount(standaloneOn, standaloneBinary, Blocks.ice) + diffCount(standaloneOn, standaloneBinary, Blocks.deepwater);
                System.out.printf("[SKY-STANDALONE-BINARY] diff=%d%n", binDiff);
                check(binDiff > 1000, "Standalone binary-sun sky mode produced no visible change: " + binDiff);
                Core.settings.put(binaryKey, false);

                // Tier-3 Java API test: register custom magenta SkyProvider on Planets.serpulo
                installCustomProvider(Planets.serpulo);
            }
            case 55 -> {
                providerOn = snap("skybox-standalone-provider");
                float[] baseIce = avgRgb(standaloneOn, 76, 48, 25, 25);
                float[] customIce = avgRgb(providerOn, 76, 48, 25, 25);
                System.out.printf("[SKY-TIER3-PROVIDER] baseIce=(%.1f,%.1f,%.1f) customIce=(%.1f,%.1f,%.1f)%n",
                    baseIce[0], baseIce[1], baseIce[2], customIce[0], customIce[1], customIce[2]);
                check(customIce[0] > baseIce[0] + 10f, "Tier-3 SkyProvider did not tint ice reflection magenta");
                removeCustomProvider(Planets.serpulo);
            }
            case 59 -> {
                byte[] restored = snap(null);
                float[] baseIce = avgRgb(standaloneOn, 76, 48, 25, 25);
                float[] restIce = avgRgb(restored, 76, 48, 25, 25);
                check(Math.abs(restIce[0] - baseIce[0]) < 3f, "Unregistering Tier-3 SkyProvider did not restore sky");

                // Orbital backdrop on vanilla Serpulo
                lockCoastalCam = false;
                loadOrbitalScene(Planets.serpulo);
            }
            case 103 -> {
                state.set(State.paused);
                orbBase = snap("skybox-standalone-orbital");
                Core.camera.position.add(-10 * tilesize, 6 * tilesize);
                Core.camera.update();
            }
            case 107 -> {
                orbPanned = snap(null);
                int orbShift = diffCountOuterVoid(orbBase, orbPanned, true);
                System.out.printf("[SKY-STANDALONE-ORBITAL] outerVoidChanged=%d%n", orbShift);
                check(orbShift > 300, "Standalone dynamic space backdrop did not shift with parallax: " + orbShift);
                System.out.println("[PASS] Standalone DetunedStringLighting Skybox + Tier-3 API QA PASSED");
                Core.app.exit();
            }
        }
    }
}
