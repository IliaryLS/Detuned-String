package detunedstring.graphics;

import arc.Core;
import arc.func.Boolf;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.Texture.TextureWrap;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.FrameBuffer;
import arc.graphics.gl.Shader;
import arc.math.Mat;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import arc.struct.Seq;
import arc.util.Log;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Shaders;
import mindustry.type.Planet;
import mindustry.type.Sector;
import mindustry.type.UnitType;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.AutoDoor;
import mindustry.world.blocks.defense.Door;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.Duct;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.draw.DrawTurret;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.environment.Prop;
import mindustry.world.blocks.environment.StaticWall;

import static mindustry.Vars.*;

/** Client-only, world-space directional light. No changes to content or the world's shadow map. */
final class Sunlight {
    static final String setting = "detuned-string-side-shadows";
    static final String lengthSetting = "detuned-string-shadow-length";
    static final String binarySetting = "detuned-string-binary-sun";
    static final String solarSetting = "detuned-string-solar-shadows";
    static final String ambientSetting = "detuned-string-sky-light";
    private static final float length = Mathf.len(UnitType.shadowTX, UnitType.shadowTY);
    static final float sx = UnitType.shadowTX / length, sy = UnitType.shadowTY / length;
    private static final float stockLayer = Layer.block - 1f;
    private static final Blending multiply = new Blending(Gl.dstColor, Gl.zero, Gl.zero, Gl.one);
    // Directions towards each star, in units of the vanilla vertical reach.
    final Vec2 primary = new Vec2(), secondary = new Vec2();
    // Wave lighting needs unscaled directions, even when the shadows are long.
    final Vec2 castA = new Vec2(), castB = new Vec2();
    // Shares of the *unobscured* light. Their sum can fall to zero behind the ring.
    final Vec2 shares = new Vec2(1f, 0f);
    private final WaterRenderer.Sky sky;
    private WaterSkybox skybox;
    private final Vec3 tideMoon = new Vec3(), frostMoon = new Vec3();
    private final Vec2 transmission = new Vec2(), elevation = new Vec2();
    private final Color daylight = new Color();
    private final Color skyTint = new Color();
    private float binaryDarkness;
    private Shaders.LightShader localLight, previousLight;
    private float extent;
    private final Rect bounds = new Rect();
    private final float[] quad = new float[24];
    private int[] heights = new int[0], reachMask = new int[0];
    private final Mat saved = new Mat();
    private FrameBuffer footprint, occlusion;
    private boolean noMask, hasOcclusion, noOcclusion, occlusionRecorded;
    private int maskX, maskY, density, mode;
    private Shader shader, turretFilter;
    private final Seq<Unit> units = new Seq<>();
    private TextureRegion sprite;
    private ShadowPass replacement;
    private boolean enabled, lunar;
    boolean lightingPack;
    private float scale = 1f;
    private Team viewer;
    private Boolf<Tile> replaced;

    Sunlight(WaterRenderer.Sky sky) {
        this.sky = sky;
    }

    void setSkybox(WaterSkybox skybox) {
        this.skybox = skybox;
    }

    static final float lowFlightHeight = 1.9f, highFlightHeight = 3.2f, maxFlightHeight = 4.0f;

    /** Unified Layer -> physical height in tiles for point lights and directional shadows. */
    static float layerHeight(float layer) {
        if (layer <= Layer.groundUnit) return 0.6f;
        if (layer < Layer.flyingUnitLow) {
            return Mathf.lerp(0.6f, lowFlightHeight, (layer - Layer.groundUnit) / (Layer.flyingUnitLow - Layer.groundUnit));
        }
        float slope = (highFlightHeight - lowFlightHeight) / (Layer.flyingUnit - Layer.flyingUnitLow);
        return Mathf.clamp(lowFlightHeight + (layer - Layer.flyingUnitLow) * slope, lowFlightHeight, maxFlightHeight);
    }

    static float unitAltitude(Unit u) {
        float e = Mathf.clamp(u.elevation);
        if (e <= 0f) return 0f;
        return layerHeight(u.type.flyingLayer) * e;
    }

    static float shadowAltitude(Unit u) {
        var type = u.type;
        float e = Mathf.clamp(u.elevation, type.shadowElevation, 1f) * type.shadowElevationScl * (1f - u.drownTime);
        if (e <= 0f) return 0f;
        float layer = (type.flying || u.elevation > 0f) ? type.flyingLayer : type.groundLayer;
        return layerHeight(layer) * e;
    }

    boolean enabled() {
        return enabled;
    }

    float scale() {
        return scale;
    }

    boolean binary() {
        // Even a fully eclipsed companion leaves the first shadow off the vanilla axis.
        return shares.y > 0f || shares.x < 1f;
    }

    void load() {
        lightingPack = mods.locateMod("detuned-string-lighting") != null;
        try {
            shader = new Shader(tree.get("shaders/detuned-string-sun.vert"), tree.get("shaders/detuned-string-sun.frag")) {
                @Override public void apply() {
                    setUniformf("u_rays", castA.x, castA.y, castB.x, castB.y);
                    setUniformf("u_shares", shares);
                    setUniformf("u_length", scale);
                    setUniformi("u_unit", sprite == null ? 0 : 1);
                    setUniformi("u_mode", mode);
                    if (sprite == null && mode != 2 && footprint != null) {
                        footprint.getTexture().bind(1);
                        Gl.activeTexture(Gl.texture0);
                        setUniformi("u_footprint", 1);
                        setUniformf("u_map", maskX - 0.5f, maskY - 0.5f,
                            (float)density / footprint.getWidth(), (float)density / footprint.getHeight());
                    } else {
                        setUniformi("u_footprint", 0);
                        setUniformf("u_map", 0f, 0f, 0f, 0f);
                    }
                    if (sprite != null) {
                        setUniformf("u_region", sprite.u, sprite.v, sprite.u2 - sprite.u, sprite.v2 - sprite.v);
                        setUniformf("u_tile", tilesize / (sprite.width * sprite.scl()), tilesize / (sprite.height * sprite.scl()));
                        if (!hasOcclusion()) setUniformi("u_sunOcc", 0);
                        bindOcclusion(this, 2);
                    } else {
                        setUniformf("u_hasOcclusion", 0f);
                        setUniformi("u_sunOcc", 0);
                    }
                }
            };
            turretFilter = new Shader(tree.get("shaders/detuned-string-turret.vert"), Core.files.internal("shaders/default.frag"));
            replacement = new ShadowPass();
            if (sky != null) localLight = new Shaders.LightShader() {
                @Override public void apply() {
                    // LightRenderer supplies the actual campaign / scripted ambient just before blitting.
                    // Keep the stock shader's lamp mask and never modify the Rules object.
                    boolean natural = naturalNight(ambient);
                    float t = skyTint.a * (natural ? 1f : 0.35f);
                    setUniformf("u_ambient", Mathf.lerp(ambient.r, skyTint.r, t),
                        Mathf.lerp(ambient.g, skyTint.g, t), Mathf.lerp(ambient.b, skyTint.b, t),
                        natural ? binaryDarkness : ambient.a);
                }
            };
            Log.info("[detuned-string] Directional shadow shader ready.");
        } catch (RuntimeException ex) {
            dispose();
            Log.warn("[detuned-string] Using stock shadows: @", ex.getMessage());
        }
    }

    void clear() {
        restoreLight();
        if (replacement != null) replacement.restore();
        heights = reachMask = new int[0];
        if (footprint != null) footprint.dispose();
        footprint = null;
        if (occlusion != null) occlusion.dispose();
        occlusion = null;
        hasOcclusion = false;
        occlusionRecorded = false;
        mode = 0;
        units.clear();
        viewer = null;
    }

    boolean hasOcclusion() {
        return enabled && hasOcclusion && occlusion != null;
    }

    void bindOcclusion(Shader target, int unit) {
        boolean active = hasOcclusion();
        target.setUniformf("u_hasOcclusion", active ? 1f : 0f);
        if (active) {
            occlusion.getTexture().bind(unit);
            Gl.activeTexture(Gl.texture0);
            target.setUniformi("u_sunOcc", unit);
        }
    }

    void dispose() {
        clear();
        if (replacement != null) replacement.dispose();
        if (shader != null) shader.dispose();
        if (turretFilter != null) turretFilter.dispose();
        if (localLight != null) localLight.dispose();
        localLight = null;
        turretFilter = null;
        replacement = null;
        shader = null;
    }

    private void cast(Vec2 out, Vec2 direction, float altitude, boolean dynamic) {
        // Soften the horizon singularity and stay inside the three-row terrain mask.
        float component = Math.max(direction.x, direction.y);
        float factor = dynamic ? 1f + .65f * (1f - smooth(altitude)) : 1f;
        if (lunar) factor *= .62f;
        float limit = Math.max(1f, 3f / ((1.6f * scale + .18f) * component));
        out.set(direction).scl(Math.min(factor, limit));
        extent = Math.max(extent, Math.max(out.x, out.y));
    }

    private void project() {
        scale = Mathf.clamp(Core.settings.getInt(lengthSetting, 100), 50, 150) / 100f;
        boolean dynamic = Core.settings.getBool(solarSetting, true);
        cast(castA, primary, lunar ? tideMoon.y : elevation.x, dynamic);
        cast(castB, secondary, lunar ? frostMoon.y : elevation.y, dynamic);
    }

    private void lunarRay(Vec2 ray, Vec3 moon) {
        // Keep the two bearings inside the same positive quadrant as the solar mask.
        ray.set(sx / sy, 1f).rotate(17f * moon.x);
    }

    // Resolve content by name so the standalone jar needs no planet classes
    // from Detuned String. Planet.getOrbitAngle() reads the shared ephemeris.
    private void lights() {
        primary.set(sx / sy, 1f);
        secondary.set(primary);
        extent = 1f;
        shares.set(1f, 0f);
        transmission.set(1f, 1f);
        elevation.set(1f, 1f);
        lunar = false;
        skyTint.a = 0f;
        var planet = state.rules.sector == null ? state.rules.planet : state.rules.sector.planet;
        boolean chorda = planet != null && planet.name.equals("detuned-string-chorda");
        if (!chorda && enabled && state.rules.sector != null) {
            // Vanilla Sector.getLight remaps the geometric dot product to [0, 1].
            float altitude = state.rules.sector.getLight() * 2f - 1f;
            elevation.set(altitude, altitude);
        }
        boolean localSky = chorda && sky != null && state.rules.sector != null && Core.settings.getBool(ambientSetting, true);
        if (!enabled && !localSky) return;
        float a, b;
        if (chorda) {
            Planet first = content.planet("detuned-string-yaoyang"), second = content.planet("detuned-string-chaoyang");
            if (first == null || second == null) return;
            float angle = planet.getOrbitAngle();
            a = star(primary, planet.orbitRadius, first.orbitRadius, first.getOrbitAngle() - angle, 1.70f);
            b = star(secondary, planet.orbitRadius, second.orbitRadius, second.getOrbitAngle() - angle, 0.75f);
            if (sky != null && state.rules.sector != null) {
                sky.sample(state.rules.sector, transmission, elevation, tideMoon, frostMoon);
            }
        } else if (skybox != null && skybox.skyState.starCount >= 2
            && !(lightingPack && Core.settings.getBool(binarySetting, false) && state.rules.sector == null)) {
            SurfaceEffects.CelestialLight s0 = skybox.skyState.stars[0];
            SurfaceEffects.CelestialLight s1 = skybox.skyState.stars[1];
            primary.set(sx / sy, 1f).rotate(22f * Mathf.clamp(s0.dir.x, -0.8f, 0.8f));
            secondary.set(sx / sy, 1f).rotate(22f * Mathf.clamp(s1.dir.x, -0.8f, 0.8f));
            elevation.set(s0.elevation, s1.elevation);
            transmission.set(s0.transmission, s1.transmission);
            a = Math.max(0.01f, s0.luminosity);
            b = Math.max(0.01f, s1.luminosity);
        } else if (lightingPack && Core.settings.getBool(binarySetting, false)) {
            // Standalone maps have no binary ephemeris. Use Chorda at quadrature.
            a = star(primary, 15f, 2.4f, 90f, 1.70f);
            b = star(secondary, 15f, 3.0f, -90f, 0.75f);
        } else {
            return;
        }
        float companion = b / (a + b);
        // Direct shadows gain contrast across the horizon, much faster than the
        // diffuse sky brightens. At first landing the two stars straddle it.
        float sun = (1f - companion) * smooth((elevation.x + .04f) / .05f);
        float tide = companion * smooth((elevation.y + .04f) / .05f);
        if (enabled) shares.set(sun * transmission.x, tide * transmission.y);
        if (localSky) {
            ambient(companion, sun * (1f - transmission.x), tide * (1f - transmission.y));
        }
        // Once both direct rays have faded, reuse their slots for weak moonlight.
        // Ring eclipses during the day must never turn into moonlit nights.
        float highest = Math.max(elevation.x, elevation.y);
        if (enabled && chorda && highest < -.04f) {
            lunar = true;
            float night = smooth((-highest - .04f) / .18f);
            shares.set(.18f * night * tideMoon.z, .12f * night * frostMoon.z);
            lunarRay(primary, tideMoon);
            lunarRay(secondary, frostMoon);
        }
    }

    private static float smooth(float value) {
        float t = Mathf.clamp(value);
        return t * t * (3f - 2f * t);
    }

    // The horizon cuts off a direct shadow before it removes the diffuse skylight.
    // Yaoyang lights a warm dusk, Chaoyang a cooler one. A missing star reverses that tint.
    private void ambient(float companion, float goldLoss, float blueLoss) {
        float a = smooth((elevation.x + 0.24f) / 0.66f);
        float b = smooth((elevation.y + 0.24f) / 0.66f);
        float night = 1f - Mathf.lerp(a, b, companion);
        // Even above the twilight band the two stars continue to change elevation separately.
        float slope = (1f - companion) * a * (1f - Mathf.clamp(elevation.x)) * transmission.x
            + companion * b * (1f - Mathf.clamp(elevation.y)) * transmission.y;
        float warm = (1f - companion) * 4f * a * (1f - a) * transmission.x;
        float cool = companion * 4f * b * (1f - b) * transmission.y;
        float dusk = warm + cool;
        float dark = night * night;
        float eclipse = goldLoss + blueLoss;
        daylight.set(1f - .05f * slope - .50f * dark - .19f * cool - .52f * goldLoss - .23f * blueLoss,
            1f - .11f * slope - .39f * dark - .10f * dusk - .36f * eclipse,
            1f - .15f * slope - .22f * dark - .24f * warm - .21f * goldLoss - .55f * blueLoss, 1f);
        skyTint.set(.025f + .16f * warm + .12f * blueLoss, .045f + .035f * dusk,
            .065f + .095f * night + .10f * cool + .12f * goldLoss,
            Mathf.clamp(.82f * dark + dusk + eclipse + .25f * slope));
        if (state.rules.lighting) {
            // Replace the barycentre estimate only when Universe owns the current alpha.
            // This keeps authored dark levels and power-restoration sequences intact.
            Sector sector = state.rules.sector;
            Planet p = sector.planet;
            float source = state.rules.ambientLight.a;
            binaryDarkness = source;
            if (p.updateLighting && (sector.preset == null || !sector.preset.noLighting)
                && Math.abs(source - darkness(p, sector.getLight())) < .005f) {
                float gold = darkness(p, .5f + .5f * elevation.x);
                float blue = darkness(p, .5f + .5f * elevation.y);
                binaryDarkness = Math.max(Mathf.lerp(gold, blue, companion), 1f - daylight.g);
            }
        }
    }

    private static float darkness(Planet p, float light) {
        return 1f - Mathf.clamp(Mathf.map(light, p.lightSrcFrom, p.lightSrcTo, p.lightDstFrom, p.lightDstTo));
    }

    private static boolean naturalNight(Color ambient) {
        return Math.abs(ambient.r - .01f) < .004f && Math.abs(ambient.g - .01f) < .004f && Math.abs(ambient.b - .04f) < .004f;
    }

    // Match the ambient applied by the compositor, including scripted nights.
    float ambientDarkness() {
        if (!state.rules.lighting) return 0f;
        Color ambient = state.rules.ambientLight;
        boolean binarySky = skyTint.a >= .001f && localLight != null && naturalNight(ambient)
            && Shaders.light != null && Shaders.light.getClass() == Shaders.LightShader.class;
        return binarySky ? binaryDarkness : ambient.a;
    }

    float daylightGain() {
        return smooth(1f - ambientDarkness() / .72f);
    }

    private void beginLight() {
        if (Shaders.light != null && Shaders.light.getClass() == Shaders.LightShader.class) {
            previousLight = Shaders.light;
            Shaders.light = localLight;
        }
    }

    void restoreLight() {
        if (previousLight != null && Shaders.light == localLight) Shaders.light = previousLight;
        previousLight = null;
    }

    private void scheduleAmbient() {
        if (skyTint.a < .001f || !renderer.drawLight || !enableLight || localLight == null) return;
        if (state.rules.lighting) {
            // Preserve intentional blackouts, flashes and custom light renderers.
            if (renderer.lights.enabled()) {
                Draw.drawRange(Layer.light, .001f, this::beginLight, this::restoreLight);
            }
        } else {
            Draw.draw(Layer.darkness - .2f, this::shadeLandscape);
        }
    }

    // A battle map occupies one point on the planetary projection. Shade the
    // landscape once, below native darkness, artificial lights and overlays.
    private void shadeLandscape() {
        Blending previous = Draw.getBlend();
        Draw.flush();
        try {
            Draw.blend(multiply);
            Draw.color(daylight);
            Fill.rect((world.width() - 1) * tilesize / 2f, (world.height() - 1) * tilesize / 2f,
                world.width() * tilesize, world.height() * tilesize);
            // Sorted batches can defer this quad until after the normal blend is restored.
            Draw.flush();
        } finally {
            Draw.color();
            Draw.blend(previous);
            previous.apply();
        }
    }

    // Rotate the stock light by the star's apparent angular offset from the
    // barycentre. Weight each shadow by the light lost at this distance.
    private static float star(Vec2 ray, float orbit, float radius, float phase, float luminosity) {
        float along = orbit - radius * Mathf.cosDeg(phase), across = radius * Mathf.sinDeg(phase);
        float distance2 = along * along + across * across;
        ray.set(sx / sy * along + across, along - sx / sy * across).scl(1f / Mathf.sqrt(distance2));
        return luminosity / distance2;
    }

    void schedule(Team team, Boolf<Tile> replaced) {
        restoreLight();
        hasOcclusion = false;
        occlusionRecorded = false;
        this.replaced = replaced;
        viewer = team;
        units.clear();
        // Leave another renderer's custom darkness shader in control.
        enabled = shader != null && Core.settings.getBool(setting, true)
            && Shaders.darkness != null && Shaders.darkness.getClass() == Shaders.DarknessShader.class;
        lights();
        float z = Draw.z();
        scheduleAmbient();
        if (enabled) {
            project();
            // Record the offscreen sun occlusion map before drawUnits so both ground contact
            // shadows and airborne lift passes can composite without double-darkening.
            Draw.draw(Layer.debris - 1.3f, this::recordOcclusion);
            // SpriteBatch adds 16 before sorting. A single float step at z=29 rounds away.
            Draw.draw(Layer.debris - 1.2f, this::drawUnits);
            Draw.drawRange(stockLayer, 0.0001f, replacement::begin, replacement::restore);
            Draw.draw(stockLayer + 0.05f, this::draw);
            // DrawTurret, support turrets/drivers and point defence draw
            // their own sprite shadows independently of the map fringe.
            filterTurrets(Layer.turret - 0.5f);
            filterTurrets(Layer.turret);
            filterTurrets(Layer.block);
        }
        Draw.z(z);
    }

    private void filterTurrets(float layer) {
        // Leave any shader another mod installed for this layer untouched.
        Shader normal = Draw.getShader();
        Draw.drawRange(layer, 0.0001f, () -> {
            if (Draw.getShader() == normal) Draw.shader(turretFilter);
        }, () -> {
            if (Draw.getShader() == turretFilter) Draw.shader();
        });
    }

    // Material is read from the receiving tile. Never infer it from the caster's centre.
    // Each step adds 0.058 tiles to the maximum penumbra radius.
    private static int material(Floor floor) {
        if (floor == Blocks.grass || floor == Blocks.moss || floor == Blocks.sporeMoss ||
            floor == Blocks.snow || floor.name.equals("detuned-string-overgrown-plaza")) return 4;
        if (floor == Blocks.sand || floor == Blocks.darksand || floor.itemDrop == Items.sand) return 3;
        if (floor == Blocks.dirt || floor == Blocks.mud || floor == Blocks.iceSnow) return 2;
        if (floor.name.startsWith("metal-floor") || floor.name.startsWith("metal-tiles-") ||
            floor.name.startsWith("dark-panel-") || floor.name.equals("detuned-string-weathered-deck")) return 0;
        return 1;
    }

    private float reach(Unit unit) {
        return Mathf.clamp(0.13f + unit.hitSize * (unit.type.naval ? 0.009f : 0.014f), 0.18f, 0.70f)
            * scale * (1f - unit.drownTime);
    }

    // Surface units need a contact shadow. WaterReflection handles the
    // stock airborne silhouette in place, at its own layer and altitude.
    void unit(Unit unit) {
        var type = unit.type;
        if (enabled && !type.flying && !unit.isFlying() && type.shadowRegion != null && type.shadowRegion.found()) {
            units.add(unit);
        }
    }

    private void drawUnits() {
        if (units.isEmpty()) return;
        Draw.shader(shader);
        try {
            for (Unit unit : units) {
                var type = unit.type;
                float reach = reach(unit);
                float stock = type.shadowElevation * type.shadowElevationScl * (1f - unit.drownTime);
                float opacity = type.shadowElevation > 0f ? 0.17f * Mathf.clamp((reach - stock) / 0.08f) : 0.28f;
                if (opacity <= 0f) continue;
                if (sprite != type.shadowRegion) {
                    Draw.flush();
                    sprite = type.shadowRegion;
                }
                opacity *= 1f - unit.drownTime;
                float offset = UnitType.shadowTY * reach;
                float first = opacity * shares.x;
                if (first > 0f) silhouette(unit.x + castA.x * offset, unit.y + castA.y * offset,
                    unit.rotation - 90f, first, 0f);
                if (shares.y > 0f) {
                    // Source-over composition must retain the single-sun total
                    // opacity wherever both complete silhouettes coincide.
                    silhouette(unit.x + castB.x * offset, unit.y + castB.y * offset,
                        unit.rotation - 90f, opacity * shares.y / (1f - first), 1f);
                }
            }
        } finally {
            Draw.shader();
            sprite = null;
            units.clear();
        }
    }

    // The same silhouette can span grass and metal. Clip its bounding box to the tile grid,
    // keeping continuous sprite coordinates across each change of filter width.
    private void silhouette(float x, float y, float angle, float alpha, float sun) {
        float w = sprite.width * sprite.scl(), h = sprite.height * sprite.scl();
        if (w <= 0f || h <= 0f) return;
        float c = Mathf.cosDeg(angle), s = Mathf.sinDeg(angle);
        float rx = (Math.abs(c) * w + Math.abs(s) * h) / 2f + 2f;
        float ry = (Math.abs(s) * w + Math.abs(c) * h) / 2f + 2f;
        int left = World.toTile(x - rx), right = World.toTile(x + rx);
        int bottom = World.toTile(y - ry), top = World.toTile(y + ry);
        for (int j = bottom; j <= top; j++) for (int i = left; i <= right; i++) {
            Tile t = world.tile(i, j);
            if (t == null || !t.floor().canShadow || (state.rules.fog && !fogControl.isVisibleTile(viewer, i, j))) continue;
            // Keep a lighter, directional contact shadow under the vertical reflection.
            float opacity = replaced != null && replaced.get(t) ? alpha * 0.54f : alpha;
            float color = Color.toFloatBits(material(t.floor()) * 0.25f, sun, 0f, opacity);
            for (int k = 0; k < 4; k++) {
                float px = (i + (k < 2 ? -0.5f : 0.5f)) * tilesize;
                float py = (j + (k == 1 || k == 2 ? 0.5f : -0.5f)) * tilesize;
                int q = k * 6;
                quad[q] = px;
                quad[q + 1] = py;
                quad[q + 2] = color;
                quad[q + 3] = 0.5f + ((px - x) * c + (py - y) * s) / w;
                quad[q + 4] = 0.5f + ((px - x) * s - (py - y) * c) / h;
                quad[q + 5] = 0f;
            }
            Draw.vert(sprite.texture, quad, 0, quad.length);
        }
    }

    // A height byte is the vertical reach in 1/125 tiles. Use even bytes for Arc's packed alpha.
    static int height(Tile t, Team viewer) {
        if (t == null || (state.rules.fog && !fogControl.isVisibleTile(viewer, t.x, t.y))) return 0;
        if (state.rules.fog && t.build != null && (t.build.inFogTo(viewer) || !fogControl.isVisible(viewer, t.build.x, t.build.y))) return 0;
        return heightVisible(t);
    }

    // Also used by point lights after visibility has been resolved from the frame snapshot.
    static int heightVisible(Tile t) {
        if (t == null) return 0;
        // Mirrors and shoreline bounce use the same caster test. Terrain
        // walls and natural props have no Building and keep their shadows in either mode.
        if (t.build != null && !WaterVisibility.buildings()) return 0;
        var b = t.block();
        if (b == Blocks.air || b.privileged || b.customShadow || !b.displayShadow(t)) return 0;
        int custom = SurfaceEffects.shadowHeight(t);
        if (custom > 0) return Math.min(200, Math.max(2, custom & ~1));
        if (b instanceof StaticWall) return 124;
        if (t.build == null) return b.solid ? 76 : (b instanceof Prop ? 36 : 24);
        if (b instanceof Wall) return 84;
        if (!b.solid) return 22;
        // Include the longest distorted reflection within the two-tile sample margin.
        return Math.min(200, 48 + b.size * 32);
    }

    // Shadows and mirrors must follow the same fixed sprite, including when
    // a door changes shape, a conveyor/duct/conduit bends around a chamfered corner,
    // a boulder picks a variant, or a custom block overrides its silhouette.
    static TextureRegion profile(Tile tile) {
        if (tile == null) return null;
        TextureRegion custom = SurfaceEffects.shadowProfile(tile);
        if (custom != null && custom.found()) return custom;
        var block = tile.block();
        if (block instanceof Door door && tile.build instanceof Door.DoorBuild b) return b.open ? door.openRegion : door.region;
        if (block instanceof AutoDoor door && tile.build instanceof AutoDoor.AutoDoorBuild b) return b.open ? door.openRegion : door.region;
        if (block instanceof Conveyor conv && tile.build instanceof Conveyor.ConveyorBuild cb
            && conv.regions != null && cb.blendbits >= 0 && cb.blendbits < conv.regions.length
            && conv.regions[cb.blendbits] != null && conv.regions[cb.blendbits].length > 0) {
            TextureRegion r = conv.regions[cb.blendbits][0];
            if (r != null && r.found()) return r;
        }
        if (block instanceof Duct duct && tile.build instanceof Duct.DuctBuild db
            && duct.botRegions != null && db.blendbits >= 0 && db.blendbits < duct.botRegions.length) {
            TextureRegion r = duct.botRegions[db.blendbits];
            if (r != null && r.found()) return r;
        }
        if (block instanceof Conduit cond && tile.build instanceof Conduit.ConduitBuild lb
            && cond.botRegions != null && lb.blendbits >= 0 && lb.blendbits < cond.botRegions.length) {
            TextureRegion r = cond.botRegions[lb.blendbits];
            if (r != null && r.found()) return r;
        }
        TextureRegion region = block.fullIcon;
        if (block instanceof Turret turret && turret.drawer instanceof DrawTurret draw) region = draw.base;
        else if (block.variants > 0 && block.variantRegions != null && block.variantRegions.length > 0) {
            int seed = tile.build == null ? tile.pos() : tile.build.tile.pos();
            region = block.variantRegions[Mathf.randomSeed(seed, 0, block.variantRegions.length - 1)];
        }
        if (region != null && region.found()) return region;
        return block.region != null && block.region.found() ? block.region : null;
    }

    static boolean shaped(Tile tile) {
        if (tile == null) return false;
        var block = tile.block();
        if (block == null || block == Blocks.air) return false;
        if (SurfaceEffects.shadowProfile(tile) != null) return true;
        if (tile.build != null) {
            return !(block instanceof Wall) || block instanceof Door || block instanceof AutoDoor;
        }
        return !(block instanceof StaticWall);
    }

    static void drawProfile(Tile t, TextureRegion r, float color, float[] quad) {
        // Clip each tile separately so a hidden part of a multiblock
        // never writes height into a revealed neighbour.
        int size = t.block().size;
        int rot = t.build != null && t.block().rotate && t.block().rotateDraw ? t.build.rotation & 3 : 0;
        int sx = 1, sy = 1;
        if (t.build instanceof Conveyor.ConveyorBuild cb) {
            rot = cb.rotation & 3;
            sx = cb.blendsclx < 0 ? -1 : 1;
            sy = cb.blendscly < 0 ? -1 : 1;
        } else if (t.build instanceof Duct.DuctBuild db) {
            rot = db.rotation & 3;
            sx = db.xscl < 0 ? -1 : 1;
            sy = db.yscl < 0 ? -1 : 1;
        } else if (t.build instanceof Conduit.ConduitBuild lb) {
            rot = lb.rotation & 3;
            sx = lb.xscl < 0 ? -1 : 1;
            sy = lb.yscl < 0 ? -1 : 1;
        }
        float dx = t.build == null ? 0f : t.x - t.build.x / tilesize;
        float dy = t.build == null ? 0f : t.y - t.build.y / tilesize;
        for (int k = 0; k < 4; k++) {
            float a = k < 2 ? -0.5f : 0.5f, b = k == 1 || k == 2 ? 0.5f : -0.5f;
            float u = (dx + a) / size, v = (dy + b) / size;
            for (int n = 0; n < rot; n++) {
                float tmp = u;
                u = v;
                v = -tmp;
            }
            if (sx < 0) u = -u;
            if (sy < 0) v = -v;
            int q = k * 6;
            quad[q] = t.x + a;
            quad[q + 1] = t.y + b;
            quad[q + 2] = color;
            quad[q + 3] = Mathf.lerp(r.u, r.u2, u + 0.5f);
            quad[q + 4] = Mathf.lerp(r.v2, r.v, v + 0.5f);
            quad[q + 5] = Color.whiteFloatBits;
        }
        Draw.vert(r.texture, quad, 0, quad.length);
    }

    // Rasterise only visible building footprints. A sample stores the local
    // caster height in red and coverage in alpha. Cut-outs stay open.
    // Retain the analytic path for walls and as a fallback on small devices.
    private void profiles(int x0, int y0, int cols, int rows, int margin) {
        int max = Math.max(cols, rows);
        int res = Math.min(32, 2048 / max);
        if (noMask || res < 4) return;
        int w = Mathf.ceil(cols * res / 64f) * 64, h = Mathf.ceil(rows * res / 64f) * 64;
        if (footprint == null || w > footprint.getWidth() || h > footprint.getHeight()) {
            if (footprint != null) footprint.dispose();
            try {
                footprint = new FrameBuffer(w, h);
                footprint.getTexture().setFilter(TextureFilter.linear);
            } catch (RuntimeException ex) {
                footprint = null;
                noMask = true;
                Log.warn("[detuned-string] Using tile shadows: @", ex.getMessage());
                return;
            }
        }
        maskX = x0;
        maskY = y0;
        density = res;
        Draw.flush();
        saved.set(Draw.proj());
        Blending old = Draw.getBlend();
        footprint.begin(Color.clear);
        try {
            Draw.proj(x0 - 0.5f, y0 - 0.5f, footprint.getWidth() / (float)res, footprint.getHeight() / (float)res);
            Draw.blend(Blending.disabled);
            for (int j = 0, p = 0; j < rows; j++) for (int i = 0; i < cols; i++, p++) {
                int height = heights[p];
                if (height == 0) continue;
                Tile t = world.tile(x0 + i, y0 + j);
                if (!shaped(t)) continue;
                TextureRegion r = profile(t);
                if (r == null) continue;
                drawProfile(t, r, Color.toFloatBits(height, 0, 0, 254), quad);
                heights[p] = 0;
                int span = Math.min(margin, Mathf.ceil((height / 125f * scale + 0.34f) * extent));
                for (int y = 0; y <= Math.min(j, span); y++) for (int x = 0; x <= Math.min(i, span); x++) {
                    int receiver = p - y * cols - x;
                    reachMask[receiver] = Math.max(reachMask[receiver], height);
                }
            }
            Draw.flush();
        } finally {
            Draw.reset();
            Draw.blend(old);
            old.apply();
            Draw.proj(saved);
            footprint.end();
        }
    }

    private boolean ensureOcclusion() {
        if (noOcclusion || Core.graphics.getWidth() <= 0 || Core.graphics.getHeight() <= 0) return false;
        int w = Mathf.clamp(Core.graphics.getWidth(), 1, 2048);
        int h = Mathf.clamp(Core.graphics.getHeight(), 1, 2048);
        if (occlusion == null || occlusion.getWidth() != w || occlusion.getHeight() != h) {
            if (occlusion != null) occlusion.dispose();
            try {
                occlusion = new FrameBuffer(w, h);
                occlusion.getTexture().setFilter(TextureFilter.linear);
                occlusion.getTexture().setWrap(TextureWrap.clampToEdge, TextureWrap.clampToEdge);
            } catch (RuntimeException ex) {
                occlusion = null;
                noOcclusion = true;
                Log.warn("[detuned-string] Using direct sun shadows: @", ex.getMessage());
                return false;
            }
        }
        return true;
    }

    private boolean prepareCasters(int x0, int y0, int x1, int y1, int margin, int stride) {
        int size = stride * (y1 - y0 + margin);
        if (heights.length < size) {
            heights = new int[size];
            reachMask = new int[size];
        }
        boolean any = false, buildings = false;
        int i = 0;
        for (int y = y0; y < y1 + margin; y++) for (int x = x0; x < x1 + margin; x++) {
            Tile tile = world.tile(x, y);
            reachMask[i] = 0;
            int h = height(tile, viewer);
            heights[i++] = h;
            if (h > 0) {
                any = true;
                if (shaped(tile)) buildings = true;
            }
        }
        if (!any) return false;
        if (buildings) profiles(x0, y0, stride, y1 - y0 + margin, margin);
        return true;
    }

    private boolean emitReceivers(int x0, int y0, int x1, int y1, int stride, boolean extended) {
        boolean emitted = false;
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
            // The two vertex colours hold the first eight casters.
            int p = (y - y0) * stride + x - x0, n = p + stride, nn = n + stride;
            if (heights[p] > 0) continue;
            // Only five more tiles can intersect the ray. Pack their even
            // heights in seven bits each above the material and corner bits.
            int east = 0, north = 0;
            if (extended) {
                int row = nn + stride;
                east = (heights[n + 3] >> 1) | (heights[nn + 3] << 6);
                north = (heights[row + 1] >> 1) | (heights[row + 2] << 6) | (heights[row + 3] << 13);
            }
            if ((heights[p + 1] | heights[p + 2] | heights[n] | heights[n + 1] |
                heights[n + 2] | heights[nn] | heights[nn + 1] | heights[nn + 2] | east | north | reachMask[p]) == 0) continue;
            Tile t = world.tile(x, y);
            if (!t.floor().canShadow || (state.rules.fog && !fogControl.isVisibleTile(viewer, x, y))) continue;
            float surface = 2f * material(t.floor());
            float near = Color.toFloatBits(heights[p + 1], heights[n], heights[n + 1], heights[p + 2]);
            float far = Color.toFloatBits(heights[n + 2], heights[nn], heights[nn + 1], heights[nn + 2]);
            float tuckX = heights[p + 1] > 0 ? 0.04f : 0f;
            float tuckY = heights[n] > 0 ? 0.04f : 0f;
            for (int k = 0; k < 4; k++) {
                int a = k < 2 ? 0 : 1, b = k == 1 || k == 2 ? 1 : 0;
                int j = k * 6;
                quad[j] = (x + a - 0.5f + (a == 1 ? tuckX : 0f)) * tilesize;
                quad[j + 1] = (y + b - 0.5f + (b == 1 ? tuckY : 0f)) * tilesize;
                quad[j + 2] = near;
                float packed = east * 16f + surface + a;
                // The low five bits cap the search at the tallest nearby
                // sprite, rounded up to a multiple of eight height units.
                quad[j + 3] = reachMask[p] == 0 ? packed : -packed * 32f - ((reachMask[p] + 7) >> 3);
                quad[j + 4] = north * 2f + b;
                quad[j + 5] = far;
            }
            Draw.vert(Core.atlas.white().texture, quad, 0, quad.length);
            emitted = true;
        }
        return emitted;
    }

    private void recordOcclusion() {
        hasOcclusion = false;
        occlusionRecorded = false;
        if (!ensureOcclusion()) return;
        if (shares.x <= 0f && shares.y <= 0f) {
            occlusionRecorded = true;
            return;
        }
        Core.camera.bounds(bounds);
        int x0 = Math.max(0, World.toTile(bounds.x)), y0 = Math.max(0, World.toTile(bounds.y));
        int x1 = Math.min(world.width(), World.toTile(bounds.x + bounds.width) + 1);
        int y1 = Math.min(world.height(), World.toTile(bounds.y + bounds.height) + 1);
        if (x0 >= x1 || y0 >= y1) {
            occlusionRecorded = true;
            return;
        }
        // The longest caster spans 1.6 tiles before scaling. Include the soft
        // edge on grass and a third row only if the ray can reach it.
        boolean extended = (1.6f * scale + 0.34f) * extent > 2f;
        int margin = extended ? 3 : 2;
        int stride = x1 - x0 + margin;
        if (!prepareCasters(x0, y0, x1, y1, margin, stride)) {
            occlusionRecorded = true;
            return;
        }
        Blending old = Draw.getBlend();
        Draw.flush();
        mode = 1;
        Draw.shader(shader);
        occlusion.begin(Color.clear);
        try {
            Draw.blend(Blending.disabled);
            boolean any = emitReceivers(x0, y0, x1, y1, stride, extended);
            Draw.flush();
            hasOcclusion = any;
            occlusionRecorded = true;
        } finally {
            Draw.flush();
            occlusion.end();
            Draw.shader();
            mode = 0;
            Draw.blend(old);
            old.apply();
        }
    }

    private void blitOcclusion() {
        Blending old = Draw.getBlend();
        saved.set(Draw.proj());
        Draw.flush();
        mode = 2;
        Draw.shader(shader);
        try {
            Draw.proj(0f, 0f, 1f, 1f);
            Draw.blend(Blending.normal);
            for (int k = 0; k < 4; k++) {
                float u = k < 2 ? 0f : 1f, v = k == 1 || k == 2 ? 1f : 0f;
                int j = k * 6;
                quad[j] = u;
                quad[j + 1] = v;
                quad[j + 2] = Color.whiteFloatBits;
                quad[j + 3] = u;
                quad[j + 4] = v;
                quad[j + 5] = Color.clearFloatBits;
            }
            Draw.vert(occlusion.getTexture(), quad, 0, quad.length);
            Draw.flush();
        } finally {
            Draw.flush();
            Draw.shader();
            mode = 0;
            Draw.blend(old);
            old.apply();
            Draw.proj(saved);
        }
    }

    private void draw() {
        if (occlusionRecorded) {
            if (hasOcclusion && occlusion != null) blitOcclusion();
            return;
        }
        if (shares.x <= 0f && shares.y <= 0f) return;
        Core.camera.bounds(bounds);
        int x0 = Math.max(0, World.toTile(bounds.x)), y0 = Math.max(0, World.toTile(bounds.y));
        int x1 = Math.min(world.width(), World.toTile(bounds.x + bounds.width) + 1);
        int y1 = Math.min(world.height(), World.toTile(bounds.y + bounds.height) + 1);
        if (x0 >= x1 || y0 >= y1) return;
        // The longest caster spans 1.6 tiles before scaling. Include the soft
        // edge on grass and a third row only if the ray can reach it.
        boolean extended = (1.6f * scale + 0.34f) * extent > 2f;
        int margin = extended ? 3 : 2;
        int stride = x1 - x0 + margin;
        if (!prepareCasters(x0, y0, x1, y1, margin, stride)) return;

        mode = 0;
        Draw.shader(shader);
        try {
            emitReceivers(x0, y0, x1, y1, stride, extended);
            Draw.flush();
        } finally {
            Draw.shader();
        }
    }

    /**
     * v160.8 uses the same shader for the stock black fringe at z=29 and map darkness at z=80.
     * Collapse only the fringe quad. The native buffer continues to process tile changes.
     * Restore on first use, with a guard if the pass was skipped.
     */
    private static final class ShadowPass extends Shaders.DarknessShader {
        private final Mat noArea = new Mat().setToScaling(0f, 0f);
        private Shaders.DarknessShader previous;

        void begin() {
            if (Shaders.darkness == this) return;
            previous = Shaders.darkness;
            Shaders.darkness = this;
        }

        void restore() {
            if (Shaders.darkness == this) Shaders.darkness = previous;
            previous = null;
        }

        @Override public void apply() {
            restore();
            setUniformMatrix4("u_projTrans", noArea);
        }
    }
}
