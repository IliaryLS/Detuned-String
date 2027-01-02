package detunedstring.graphics;

import arc.Core;
import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.Cubemap;
import arc.graphics.Texture.TextureFilter;
import arc.math.Mathf;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec3;
import arc.struct.ObjectMap;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.serialization.JsonReader;
import arc.util.serialization.JsonValue;
import mindustry.Vars;
import mindustry.content.Planets;
import mindustry.graphics.g3d.SunMesh;
import mindustry.type.Planet;
import mindustry.type.Sector;

/**
 * Tier-1 (zero-code solar system discovery) and Tier-2 (assets/sky/<planet>.json + optional cubemap)
 * sky dome configuration and default sampling shared by both DetunedString and DetunedStringLighting.
 */
final class WaterSkyConfig {
    static final class StarSpec {
        String planet;
        Color color;
        float luminosity = Float.NaN;
        float discScale = 1f;
        float glareScale = 1f;
    }

    private static final Color defaultSunColor = Color.valueOf("fff6e5");
    private static final Color binaryPrimaryColor = Color.valueOf("fff3d6");
    private static final Color binarySecondaryColor = Color.valueOf("d6f4ff");
    private static final Color defaultMoonColor = Color.valueOf("dce7f4");

    private static final WaterSkyConfig defaultConfig = new WaterSkyConfig();
    private static final ObjectMap<Planet, WaterSkyConfig> configCache = new ObjectMap<>();
    private static final ObjectMap<String, Cubemap> cubemapCache = new ObjectMap<>();
    private static final ObjectSet<String> missingCubemaps = new ObjectSet<>();

    // Scratch state for zero-allocation per-frame sampling on the main thread.
    private static final Mat3D tmpSpin = new Mat3D();
    private static final Vec3 tmpNormal = new Vec3();
    private static final Vec3 tmpEast = new Vec3();
    private static final Vec3 tmpNorth = new Vec3();
    private static final Vec3 tmpDir = new Vec3();
    private static final Color tmpColor = new Color();
    private static final Seq<Planet> foundStars = new Seq<>(4);
    private static final ObjectSet<Planet> visitedBodies = new ObjectSet<>();

    final Color atmosphereZenith = new Color(0.16f, 0.38f, 0.68f, 1f);
    final Color atmosphereHorizon = new Color(0.46f, 0.72f, 0.92f, 1f);
    final Color twilightColor = new Color(0.92f, 0.48f, 0.24f, 1f);
    float atmosphereDensity = 1f;
    float starGlareScale = 1f;
    float starVisibility = 1f;
    float reflectionStrength = 1f;
    float iceReflectionStrength = 1f;
    boolean hideSelfSurface = true;
    float orbitalParallax = 0.035f;
    float orbitalRefreshSeconds = 0.25f;
    String skyboxCubemap;
    final Seq<StarSpec> stars = new Seq<>(2);

    private WaterSkyConfig() {}

    static WaterSkyConfig get(Planet planet) {
        if (planet == null) return defaultConfig;
        WaterSkyConfig cached = configCache.get(planet);
        if (cached != null) return cached;

        WaterSkyConfig cfg = createDefaults(planet);
        Fi fi = resolveConfigFile(planet);
        if (fi != null) {
            try {
                JsonValue root = new JsonReader().parse(fi);
                applyJson(cfg, root, fi.path());
            } catch (Throwable t) {
                Log.warn("[detuned-string] Failed to parse sky config '@': @", fi.path(), t.getMessage());
            }
        }
        configCache.put(planet, cfg);
        return cfg;
    }

    static void clearCache() {
        configCache.clear();
    }

    static void disposeCubemaps() {
        for (Cubemap cubemap : cubemapCache.values()) {
            if (cubemap != null) {
                try {
                    cubemap.dispose();
                } catch (Throwable ignored) {
                }
            }
        }
        cubemapCache.clear();
        missingCubemaps.clear();
    }

    static Cubemap resolveCubemap(String prefix) {
        if (prefix == null) return null;
        String key = prefix.trim();
        if (key.isEmpty()) return null;

        Cubemap cached = cubemapCache.get(key);
        if (cached != null) return cached;
        if (missingCubemaps.contains(key)) return null;
        if (Vars.tree == null) return null;

        Fi px = treeFile(key + "-px.png");
        Fi nx = treeFile(key + "-nx.png");
        Fi py = treeFile(key + "-py.png");
        Fi ny = treeFile(key + "-ny.png");
        Fi pz = treeFile(key + "-pz.png");
        Fi nz = treeFile(key + "-nz.png");
        if (px == null || nx == null || py == null || ny == null || pz == null || nz == null) {
            missingCubemaps.add(key);
            return null;
        }
        if (Core.gl == null) return null;

        try {
            Cubemap map = new Cubemap(px, nx, py, ny, pz, nz);
            map.setFilter(TextureFilter.linear);
            cubemapCache.put(key, map);
            return map;
        } catch (Throwable t) {
            Log.warn("[detuned-string] Failed to load skybox cubemap '@': @", key, t.getMessage());
            missingCubemaps.add(key);
            return null;
        }
    }

    static void applyConfig(Planet planet, SurfaceEffects.SkyState out) {
        if (out == null) return;
        WaterSkyConfig cfg = get(planet);
        out.atmosphereZenith.set(cfg.atmosphereZenith);
        out.atmosphereHorizon.set(cfg.atmosphereHorizon);
        out.twilightColor.set(cfg.twilightColor);
        out.atmosphereDensity = cfg.atmosphereDensity;
        out.starGlareScale = cfg.starGlareScale;
        out.starVisibility = cfg.starVisibility;
        out.reflectionStrength = cfg.reflectionStrength;
        out.iceReflectionStrength = cfg.iceReflectionStrength;
        out.hideSelfSurface = cfg.hideSelfSurface;
        out.orbitalParallax = cfg.orbitalParallax;
        out.orbitalRefreshSeconds = cfg.orbitalRefreshSeconds;
        out.skyboxCubemap = cfg.skyboxCubemap;
    }

    static void sampleDefault(Planet planet, Sector sector, boolean binarySim, SurfaceEffects.SkyState out) {
        if (out == null) return;
        out.reset();
        applyConfig(planet, out);
        WaterSkyConfig cfg = get(planet);

        // 1. Local surface tangent basis (surfaceNormal, surfaceEast, surfaceNorth).
        boolean hasSectorBasis = planet != null && sector != null && sector.tile != null && sector.tile.v != null;
        if (hasSectorBasis) {
            tmpSpin.setToRotation(Vec3.Y, planet.getRotation());
            tmpNormal.set(sector.tile.v);
            if (tmpNormal.len2() < 1e-6f) {
                tmpNormal.set(0f, 1f, 0f);
            } else {
                tmpNormal.nor();
            }
            Mat3D.rot(tmpNormal, tmpSpin);
            tmpNormal.nor();

            // Match SkyRingLayout's tangent east convention: sector.tile.v x Vec3.Y, rotated by spin.
            tmpEast.set(sector.tile.v).crs(Vec3.Y);
            if (tmpEast.len2() < 1e-4f) {
                tmpEast.set(Vec3.X);
            } else {
                tmpEast.nor();
            }
            Mat3D.rot(tmpEast, tmpSpin);
            // Re-orthogonalize against normal (guards pole fallback) so (east, north, normal) is orthonormal right-handed.
            tmpEast.add(tmpNormal, -tmpEast.dot(tmpNormal));
            if (tmpEast.len2() < 1e-6f) {
                tmpEast.set(Vec3.Z).add(tmpNormal, -tmpNormal.z);
            }
            tmpEast.nor();
            tmpNorth.set(tmpNormal).crs(tmpEast).nor();
            out.setBasis(tmpNormal, tmpEast, tmpNorth);
        } else {
            out.surfaceNormal.set(0f, 1f, 0f);
            out.surfaceEast.set(1f, 0f, 0f);
            out.surfaceNorth.set(0f, 0f, 1f);
        }

        // 2. Discover stars and optional moons.
        foundStars.clear();
        visitedBodies.clear();
        if (planet != null && planet.solarSystem != null) {
            // Respect explicit JSON star references first, then recursively discover stars in the solar system.
            if (Vars.content != null) {
                for (int i = 0; i < cfg.stars.size; i++) {
                    StarSpec spec = cfg.stars.get(i);
                    if (spec.planet == null || spec.planet.isEmpty()) continue;
                    Planet named = Vars.content.planet(spec.planet);
                    if (named != null && named != planet && !foundStars.contains(named, true)) {
                        foundStars.add(named);
                    }
                }
            }
            collectStars(planet.solarSystem, planet);
            if (foundStars.isEmpty() && planet.solarSystem != planet) {
                foundStars.add(planet.solarSystem);
            }

            if (foundStars.isEmpty()) {
                populateFallbackStars(binarySim, out);
            } else if (binarySim && foundStars.size == 1) {
                Planet single = foundStars.first();
                boolean has3d = hasSectorBasis && single.position != null && planet.position != null
                    && !planet.position.epsilonEquals(single.position, 1e-4f);
                if (has3d) {
                    tmpDir.set(single.position).sub(planet.position).nor();
                    float pe = tmpDir.dot(out.surfaceEast);
                    float pn = tmpDir.dot(out.surfaceNorth);
                    float pu = tmpDir.dot(out.surfaceNormal);
                    addSplitBinaryStars(pe, pn, pu, out);
                } else {
                    addQuadratureBinaryStars(out);
                }
            } else {
                int count = Math.min(foundStars.size, SurfaceEffects.SkyState.maxStars);
                for (int i = 0; i < count; i++) {
                    Planet star = foundStars.get(i);
                    StarSpec spec = findStarSpec(cfg, star, i);
                    SurfaceEffects.CelestialLight light = out.addStar();
                    if (light == null) break;

                    Color col = resolveStarColor(star, spec);
                    float lum = spec != null && Float.isFinite(spec.luminosity) ? spec.luminosity : 1f;
                    float discScale = spec != null ? spec.discScale : 1f;
                    float radFactor = star.radius > 0f ? Mathf.clamp(0.85f + 0.15f * Mathf.sqrt(star.radius), 0.8f, 1.35f) : 1f;
                    float disc = 0.055f * discScale * radFactor;
                    float glare = spec != null ? spec.glareScale : 1f;

                    boolean has3d = hasSectorBasis && star.position != null && planet.position != null
                        && !planet.position.epsilonEquals(star.position, 1e-4f);
                    if (has3d) {
                        tmpDir.set(star.position).sub(planet.position).nor();
                        float se = tmpDir.dot(out.surfaceEast);
                        float sn = tmpDir.dot(out.surfaceNorth);
                        float su = tmpDir.dot(out.surfaceNormal);
                        light.set(se, sn, su, col, lum, 1f, disc, glare);
                    } else {
                        setSandboxStarDirection(light, i, count, col, lum, disc, glare);
                    }
                }
            }

            // Discover moons orbiting the planet when we have a 3D sector position.
            if (hasSectorBasis && planet.children != null && planet.position != null) {
                for (int i = 0; i < planet.children.size && out.moonCount < SurfaceEffects.SkyState.maxMoons; i++) {
                    Planet child = planet.children.get(i);
                    if (child == null || child == planet || !child.visible || isStar(child)) continue;
                    if (child.position == null || planet.position.epsilonEquals(child.position, 1e-4f)) continue;

                    tmpDir.set(child.position).sub(planet.position);
                    float dist = tmpDir.len();
                    if (dist <= 1e-4f) continue;
                    tmpDir.scl(1f / dist);

                    float me = tmpDir.dot(out.surfaceEast);
                    float mn = tmpDir.dot(out.surfaceNorth);
                    float mu = tmpDir.dot(out.surfaceNormal);

                    SurfaceEffects.CelestialLight moon = out.addMoon();
                    if (moon == null) break;
                    Color moonCol = resolveMoonColor(child);
                    float disc = Mathf.clamp(child.radius / Math.max(dist, 0.5f) * 0.55f, 0.022f, 0.14f);
                    moon.set(me, mn, mu, moonCol, 0.28f, 1f, disc, 0.35f);

                    float phase = 0.65f;
                    if (out.starCount > 0 && out.stars[0].active) {
                        phase = Mathf.clamp(0.5f - 0.5f * moon.dir.dot(out.stars[0].dir));
                    }
                    moon.phase = phase;
                }
            }
        } else {
            populateFallbackStars(binarySim, out);
        }
        foundStars.clear();
        visitedBodies.clear();

        // 3. Compute weighted solar daylight, eclipseLoss, and nightFactor.
        float totalLum = 0f;
        float litDay = 0f;
        float unoccludedDay = 0f;
        for (int i = 0; i < out.starCount; i++) {
            SurfaceEffects.CelestialLight star = out.stars[i];
            if (!star.active || star.luminosity <= 0f) continue;
            float dayContrib = smooth((star.elevation + 0.18f) / 0.55f);
            totalLum += star.luminosity;
            unoccludedDay += dayContrib * star.luminosity;
            litDay += dayContrib * star.luminosity * star.transmission;
        }

        float daylight = totalLum > 1e-5f ? Mathf.clamp(litDay / totalLum) : 0f;
        float eclipseLoss = totalLum > 1e-5f ? Mathf.clamp((unoccludedDay - litDay) / totalLum) : 0f;
        float nightFactor = 1f - daylight;

        if (sector == null && Vars.enableLight
            && Vars.renderer != null && Vars.renderer.lights != null && Vars.renderer.lights.enabled()
            && Vars.state != null && Vars.state.rules != null
            && Vars.state.rules.lighting && Vars.state.rules.ambientLight != null) {
            float ambientNight = smooth(Mathf.clamp(Vars.state.rules.ambientLight.a) / 0.78f);
            nightFactor = Math.max(nightFactor, ambientNight);
            daylight = Mathf.clamp(1f - nightFactor);
        }

        out.daylight = Mathf.clamp(daylight);
        out.nightFactor = Mathf.clamp(1f - out.daylight);
        out.eclipseLoss = Mathf.clamp(eclipseLoss);
    }

    private static void collectStars(Planet node, Planet self) {
        if (node == null || !visitedBodies.add(node)) return;
        if (self != null && node.solarSystem != self.solarSystem) return;
        if (node != self && isStar(node) && !foundStars.contains(node, true)) {
            foundStars.add(node);
        }
        if (node.children != null) {
            for (int i = 0; i < node.children.size; i++) {
                collectStars(node.children.get(i), self);
            }
        }
    }

    private static boolean isStar(Planet p) {
        return p != null && (p.bloom || p.mesh instanceof SunMesh);
    }

    private static void populateFallbackStars(boolean binarySim, SurfaceEffects.SkyState out) {
        if (binarySim) {
            addQuadratureBinaryStars(out);
            return;
        }
        SurfaceEffects.CelestialLight sun = out.addStar();
        if (sun != null) {
            setSandboxStarDirection(sun, 0, 1, defaultSunColor, 1f, 0.055f, 1f);
        }
    }

    private static void addQuadratureBinaryStars(SurfaceEffects.SkyState out) {
        SurfaceEffects.CelestialLight primary = out.addStar();
        if (primary != null) {
            primary.set(-0.46f, 0.34f, 0.78f, binaryPrimaryColor, 1.70f, 1f, 0.058f, 1.0f);
        }
        SurfaceEffects.CelestialLight secondary = out.addStar();
        if (secondary != null) {
            secondary.set(0.44f, 0.24f, 0.82f, binarySecondaryColor, 0.75f, 1f, 0.048f, 0.92f);
        }
    }

    private static void addSplitBinaryStars(float east, float north, float up, SurfaceEffects.SkyState out) {
        float e1, n1, e2, n2;
        if (east * east + north * north < 0.04f) {
            e1 = east - 0.14f;
            n1 = north + 0.08f;
            e2 = east + 0.14f;
            n2 = north - 0.06f;
        } else {
            float c1 = Mathf.cosDeg(-12f), s1 = Mathf.sinDeg(-12f);
            float c2 = Mathf.cosDeg(15f), s2 = Mathf.sinDeg(15f);
            e1 = east * c1 - north * s1;
            n1 = east * s1 + north * c1;
            e2 = east * c2 - north * s2;
            n2 = east * s2 + north * c2;
        }
        SurfaceEffects.CelestialLight primary = out.addStar();
        if (primary != null) {
            primary.set(e1, n1, up, binaryPrimaryColor, 1.70f, 1f, 0.058f, 1.0f);
        }
        SurfaceEffects.CelestialLight secondary = out.addStar();
        if (secondary != null) {
            secondary.set(e2, n2, up, binarySecondaryColor, 0.75f, 1f, 0.048f, 0.92f);
        }
    }

    private static void setSandboxStarDirection(SurfaceEffects.CelestialLight light, int index, int total,
                                                Color col, float lum, float disc, float glare) {
        float elev = 0.68f;
        if (total > 1) {
            elev = Mathf.clamp(0.68f + ((index & 1) == 0 ? 0.04f : -0.04f), 0.45f, 0.88f);
        }
        float horiz = Mathf.sqrt(Math.max(0f, 1f - elev * elev));
        float bx = -Sunlight.sx;
        float by = -Sunlight.sy;
        if (total > 1) {
            float spread = (index - 0.5f * (total - 1)) * 38f;
            float c = Mathf.cosDeg(spread), s = Mathf.sinDeg(spread);
            float rx = bx * c - by * s;
            float ry = bx * s + by * c;
            bx = rx;
            by = ry;
        }
        light.set(bx * horiz, by * horiz, elev, col, lum, 1f, disc, glare);
    }

    private static StarSpec findStarSpec(WaterSkyConfig cfg, Planet star, int index) {
        if (cfg.stars.isEmpty()) return null;
        if (star != null && star.name != null) {
            String shortName = unprefixedName(star);
            for (int i = 0; i < cfg.stars.size; i++) {
                StarSpec spec = cfg.stars.get(i);
                if (spec.planet == null) continue;
                if (spec.planet.equals(star.name) || (shortName != null && spec.planet.equals(shortName))) {
                    return spec;
                }
            }
        }
        if (index >= 0 && index < cfg.stars.size) {
            StarSpec positional = cfg.stars.get(index);
            if (positional.planet == null || positional.planet.isEmpty()) {
                return positional;
            }
        }
        return null;
    }

    private static Color resolveStarColor(Planet star, StarSpec spec) {
        if (spec != null && spec.color != null) {
            return tmpColor.set(spec.color).a(1f);
        }
        if (star != null && star.lightColor != null) {
            tmpColor.set(star.lightColor).a(1f);
            if (isPureWhite(tmpColor)) {
                tmpColor.set(defaultSunColor);
            }
            return tmpColor;
        }
        return tmpColor.set(defaultSunColor);
    }

    private static Color resolveMoonColor(Planet moon) {
        if (moon != null && moon.iconColor != null && !isPureWhite(moon.iconColor)) {
            return tmpColor.set(moon.iconColor).lerp(defaultMoonColor, 0.45f).a(1f);
        }
        return tmpColor.set(defaultMoonColor);
    }

    private static boolean isPureWhite(Color c) {
        return c.r >= 0.99f && c.g >= 0.99f && c.b >= 0.99f;
    }

    private static WaterSkyConfig createDefaults(Planet planet) {
        WaterSkyConfig cfg = new WaterSkyConfig();
        String name = planet.name;
        if (planet == Planets.serpulo || "serpulo".equals(name)) {
            cfg.atmosphereZenith.set(Color.valueOf("1d2b68"));
            cfg.atmosphereHorizon.set(Color.valueOf("5e82c4"));
            cfg.twilightColor.set(Color.valueOf("e87d4a"));
            cfg.atmosphereDensity = 1.0f;
            cfg.starGlareScale = 1.0f;
            cfg.starVisibility = 1.0f;
            cfg.reflectionStrength = 1.0f;
            cfg.iceReflectionStrength = 1.0f;
            return cfg;
        }
        if (planet == Planets.erekir || "erekir".equals(name)) {
            cfg.atmosphereZenith.set(Color.valueOf("522116"));
            cfg.atmosphereHorizon.set(Color.valueOf("d4743b"));
            cfg.twilightColor.set(Color.valueOf("ff6e2e"));
            cfg.atmosphereDensity = 1.15f;
            cfg.starGlareScale = 0.90f;
            cfg.starVisibility = 0.70f;
            cfg.reflectionStrength = 0.95f;
            cfg.iceReflectionStrength = 0.95f;
            return cfg;
        }
        if (!planet.hasAtmosphere) {
            cfg.atmosphereZenith.set(Color.valueOf("04070f"));
            cfg.atmosphereHorizon.set(Color.valueOf("0b1220"));
            cfg.twilightColor.set(Color.valueOf("1a2438"));
            cfg.atmosphereDensity = 0f;
            cfg.starGlareScale = 1.15f;
            cfg.starVisibility = 1.35f;
            cfg.reflectionStrength = 1.0f;
            cfg.iceReflectionStrength = 1.0f;
            return cfg;
        }
        if (planet.atmosphereColor != null) {
            Color base = planet.atmosphereColor;
            cfg.atmosphereZenith.set(base).mul(0.55f, 0.55f, 0.55f, 1f).lerp(0.06f, 0.11f, 0.22f, 1f, 0.25f).a(1f);
            cfg.atmosphereHorizon.set(base).lerp(0.84f, 0.90f, 0.96f, 1f, 0.42f).a(1f);
            cfg.twilightColor.set(base).lerp(0.95f, 0.50f, 0.24f, 1f, 0.68f).a(1f);
        }
        if (planet.atmosphereRadOut > 0f) {
            cfg.atmosphereDensity = Mathf.clamp(planet.atmosphereRadOut / 0.26f, 0.45f, 1.35f);
        }
        return cfg;
    }

    private static Fi resolveConfigFile(Planet planet) {
        if (planet == null || planet.name == null || planet.name.isEmpty()) return null;
        Fi exact = treeFile("sky/" + planet.name + ".json");
        if (exact != null) return exact;

        String shortName = unprefixedName(planet);
        if (shortName != null && (Vars.content == null || Vars.content.planet(shortName) == null)) {
            return treeFile("sky/" + shortName + ".json");
        }
        return null;
    }

    private static String unprefixedName(Planet planet) {
        if (planet == null || planet.name == null || planet.minfo == null || planet.minfo.mod == null) return null;
        String modName = planet.minfo.mod.name;
        if (modName == null || modName.isEmpty()) return null;
        String prefix = modName + "-";
        if (planet.name.startsWith(prefix) && planet.name.length() > prefix.length()) {
            return planet.name.substring(prefix.length());
        }
        return null;
    }

    private static Fi treeFile(String path) {
        if (Vars.tree == null || path == null || path.isEmpty()) return null;
        try {
            Fi fi = Vars.tree.get(path);
            return fi != null && fi.exists() && !fi.isDirectory() ? fi : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void applyJson(WaterSkyConfig cfg, JsonValue root, String sourcePath) {
        if (root == null || !root.isObject()) return;

        parseColor(root, "atmosphereZenith", cfg.atmosphereZenith, sourcePath);
        parseColor(root, "atmosphereHorizon", cfg.atmosphereHorizon, sourcePath);
        parseColor(root, "twilightColor", cfg.twilightColor, sourcePath);

        cfg.atmosphereDensity = parseFloat(root, "atmosphereDensity", cfg.atmosphereDensity, 0f, 3f);
        cfg.starGlareScale = parseFloat(root, "starGlareScale", cfg.starGlareScale, 0f, 5f);
        cfg.starVisibility = parseFloat(root, "starVisibility", cfg.starVisibility, 0f, 3f);
        cfg.reflectionStrength = parseFloat(root, "reflectionStrength", cfg.reflectionStrength, 0f, 3f);
        cfg.iceReflectionStrength = parseFloat(root, "iceReflectionStrength", cfg.iceReflectionStrength, 0f, 3f);
        cfg.hideSelfSurface = parseBool(root, "hideSelfSurface", cfg.hideSelfSurface);
        cfg.orbitalParallax = parseFloat(root, "orbitalParallax", cfg.orbitalParallax, 0f, 0.5f);
        cfg.orbitalRefreshSeconds = parseFloat(root, "orbitalRefreshSeconds", cfg.orbitalRefreshSeconds, 0.01f, 60f);

        JsonValue cubemapVal = root.get("skyboxCubemap");
        if (cubemapVal != null) {
            if (cubemapVal.isString()) {
                String trimmed = cubemapVal.asString().trim();
                cfg.skyboxCubemap = trimmed.isEmpty() ? null : trimmed;
            } else if (cubemapVal.isNull()) {
                cfg.skyboxCubemap = null;
            }
        }

        JsonValue starsVal = root.get("stars");
        if (starsVal != null && starsVal.isArray()) {
            cfg.stars.clear();
            for (JsonValue entry = starsVal.child; entry != null; entry = entry.next) {
                if (!entry.isObject()) continue;
                StarSpec spec = new StarSpec();
                JsonValue planetVal = entry.get("planet");
                if (planetVal != null && planetVal.isString()) {
                    String name = planetVal.asString().trim();
                    if (!name.isEmpty()) spec.planet = name;
                }
                if (entry.has("color")) {
                    Color parsed = new Color(Color.white);
                    if (parseColor(entry, "color", parsed, sourcePath)) {
                        spec.color = parsed;
                    }
                }
                JsonValue lumVal = entry.get("luminosity");
                if (lumVal != null && lumVal.isNumber()) {
                    float lum = lumVal.asFloat();
                    if (Float.isFinite(lum)) {
                        spec.luminosity = Mathf.clamp(lum, 0f, 100f);
                    }
                }
                spec.discScale = parseFloat(entry, "discScale", spec.discScale, 0.15f, 6f);
                spec.glareScale = parseFloat(entry, "glareScale", spec.glareScale, 0f, 5f);
                cfg.stars.add(spec);
            }
        }
    }

    private static boolean parseColor(JsonValue obj, String key, Color target, String sourcePath) {
        JsonValue val = obj.get(key);
        if (val == null || !val.isString()) return false;
        String raw = val.asString().trim();
        if (raw.startsWith("#")) raw = raw.substring(1);
        if (raw.length() != 6 && raw.length() != 8) {
            Log.warn("[detuned-string] Ignoring invalid color '@' for '@' in '@'.", val.asString(), key, sourcePath);
            return false;
        }
        try {
            Color.valueOf(tmpColor, raw);
            target.set(tmpColor).a(1f);
            return true;
        } catch (Throwable t) {
            Log.warn("[detuned-string] Ignoring invalid color '@' for '@' in '@'.", val.asString(), key, sourcePath);
            return false;
        }
    }

    private static float parseFloat(JsonValue obj, String key, float fallback, float min, float max) {
        JsonValue val = obj.get(key);
        if (val == null || !val.isNumber()) return fallback;
        float parsed = val.asFloat();
        return Float.isFinite(parsed) ? Mathf.clamp(parsed, min, max) : fallback;
    }

    private static boolean parseBool(JsonValue obj, String key, boolean fallback) {
        JsonValue val = obj.get(key);
        return val != null && val.isBoolean() ? val.asBoolean() : fallback;
    }

    private static float smooth(float value) {
        float t = Mathf.clamp(value);
        return t * t * (3f - 2f * t);
    }
}
