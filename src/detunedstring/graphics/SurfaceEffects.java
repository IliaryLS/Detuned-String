package detunedstring.graphics;

import arc.Core;
import arc.func.Func;
import arc.graphics.Color;
import arc.graphics.g2d.TextureAtlas;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.g3d.Camera3D;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.gen.Unit;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.type.Planet;
import mindustry.type.Sector;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;

/** Native terrain, extensible ice reflection, shadow-profile and skybox registries, and impact rules shared by both mods. */
public final class SurfaceEffects {
    public static final float defaultIceGloss = 0.86f;
    public static final float defaultFrostGloss = 0.54f;
    public static final float defaultBandCut = 0.36f;

    /** Reflectivity profile for a solid ice-like floor. */
    public static final class IceSurface {
        /** Base reflection clarity on non-highlight pixels (0..1). */
        public final float gloss;
        /** Whether to sample 45-degree specular highlight bands from floor variants. */
        public final boolean highlightBands;
        /** Opacity multiplier where a highlight band cuts over diffuse reflections (0..1). */
        public final float bandCut;

        public IceSurface(float gloss, boolean highlightBands, float bandCut) {
            this.gloss = Mathf.clamp(gloss);
            this.highlightBands = highlightBands;
            this.bandCut = Mathf.clamp(bandCut);
        }
    }

    /** Optional interface custom Floor subclasses can implement to opt into ice reflections automatically. */
    public interface IceFloor {
        float iceGloss();

        default boolean iceHighlightBands() {
            return true;
        }

        default float iceBandCut() {
            return defaultBandCut;
        }
    }

    /** Optional interface custom Block subclasses can implement to supply custom directional shadow profiles. */
    public interface ShadowBlock {
        TextureRegion shadowProfile(Tile tile);

        default int shadowHeight(Tile tile) {
            return -1;
        }
    }

    /** Immutable shadow profile override for an irregular block or prop. */
    public static final class BlockShadow {
        public final TextureRegion region;
        public final Func<Tile, TextureRegion> resolver;
        public final int height;

        public BlockShadow(TextureRegion region, Func<Tile, TextureRegion> resolver, int height) {
            this.region = region;
            this.resolver = resolver;
            this.height = height;
        }

        TextureRegion resolve(Tile tile) {
            TextureRegion resolved = resolver != null ? resolver.get(tile) : region;
            return resolved != null && resolved.found() ? resolved : null;
        }
    }

    /** Single celestial body (star or moon) in local dome tangent space (x=east, y=north, z=up). */
    public static final class CelestialLight {
        public final Vec3 dir = new Vec3(0f, 0f, 1f); // dome tangent space: x=east, y=north, z=up
        public final Color color = new Color(Color.white);
        public float luminosity = 1f;
        public float transmission = 1f;
        public float discRadius = 0.055f;
        public float glareScale = 1f;
        public float elevation = 1f;
        public float phase = 1f;
        public boolean active;

        public void reset() {
            dir.set(0f, 0f, 1f);
            color.set(Color.white);
            luminosity = 1f;
            transmission = 1f;
            discRadius = 0.055f;
            glareScale = 1f;
            elevation = 1f;
            phase = 1f;
            active = false;
        }

        public void set(float east, float north, float up, Color col, float lum, float trans, float disc, float glare) {
            dir.set(east, north, up);
            float len = dir.len();
            if (len > 1e-5f) dir.scl(1f / len);
            else dir.set(0f, 0f, 1f);
            if (col != null) color.set(col);
            else color.set(Color.white);
            luminosity = Math.max(0f, lum);
            transmission = Mathf.clamp(trans);
            discRadius = Mathf.clamp(disc, 0.01f, 0.35f);
            glareScale = Math.max(0f, glare);
            elevation = dir.z;
            phase = 1f;
            active = true;
        }
    }

    /** Sampled sky dome, celestial bodies, atmosphere palette, and orbital basis for water/ice sky reflection. */
    public static final class SkyState {
        public static final int maxStars = 4;
        public static final int maxMoons = 2;
        public final CelestialLight[] stars = new CelestialLight[maxStars];
        public final CelestialLight[] moons = new CelestialLight[maxMoons];
        public int starCount;
        public int moonCount;
        public final Color atmosphereZenith = new Color(0.16f, 0.38f, 0.68f, 1f);
        public final Color atmosphereHorizon = new Color(0.46f, 0.72f, 0.92f, 1f);
        public final Color twilightColor = new Color(0.92f, 0.48f, 0.24f, 1f);
        public float atmosphereDensity = 1f;
        public float starGlareScale = 1f;
        public float starVisibility = 1f;
        public float reflectionStrength = 1f;
        public float iceReflectionStrength = 1f;
        public float daylight = 1f;
        public float eclipseLoss = 0f;
        public float nightFactor = 0f;
        public float orbitalParallax = 0.035f;
        public float orbitalRefreshSeconds = 0.25f;
        public boolean hideSelfSurface = true;
        public boolean orbitalMode = false;
        public final Vec3 surfaceNormal = new Vec3(0f, 1f, 0f);
        public final Vec3 surfaceEast = new Vec3(1f, 0f, 0f);
        public final Vec3 surfaceNorth = new Vec3(0f, 0f, 1f);
        public String skyboxCubemap;

        public SkyState() {
            for (int i = 0; i < maxStars; i++) stars[i] = new CelestialLight();
            for (int i = 0; i < maxMoons; i++) moons[i] = new CelestialLight();
        }

        public void reset() {
            starCount = 0;
            moonCount = 0;
            for (int i = 0; i < maxStars; i++) stars[i].reset();
            for (int i = 0; i < maxMoons; i++) moons[i].reset();
            atmosphereZenith.set(0.16f, 0.38f, 0.68f, 1f);
            atmosphereHorizon.set(0.46f, 0.72f, 0.92f, 1f);
            twilightColor.set(0.92f, 0.48f, 0.24f, 1f);
            atmosphereDensity = 1f;
            starGlareScale = 1f;
            starVisibility = 1f;
            reflectionStrength = 1f;
            iceReflectionStrength = 1f;
            daylight = 1f;
            eclipseLoss = 0f;
            nightFactor = 0f;
            orbitalParallax = 0.035f;
            orbitalRefreshSeconds = 0.25f;
            hideSelfSurface = true;
            orbitalMode = false;
            surfaceNormal.set(0f, 1f, 0f);
            surfaceEast.set(1f, 0f, 0f);
            surfaceNorth.set(0f, 0f, 1f);
            skyboxCubemap = null;
        }

        public CelestialLight addStar() {
            if (starCount >= maxStars) return null;
            CelestialLight light = stars[starCount++];
            light.reset();
            light.active = true;
            return light;
        }

        public CelestialLight addMoon() {
            if (moonCount >= maxMoons) return null;
            CelestialLight light = moons[moonCount++];
            light.reset();
            light.active = true;
            return light;
        }

        public void setBasis(Vec3 normal, Vec3 east, Vec3 north) {
            if (normal != null) surfaceNormal.set(normal).nor();
            if (east != null) surfaceEast.set(east).nor();
            if (north != null) surfaceNorth.set(north).nor();
        }
    }

    /** Optional custom sky provider mods can register for a planet to override sky dome state and 3D orbital capture. */
    public interface SkyProvider {
        void sampleSky(Planet planet, Sector sector, SkyState out);

        default boolean renderSkyDome(Planet planet, Sector sector, Camera3D cam, PlanetParams params) {
            return false;
        }

        default boolean configureSpaceBackdrop(Planet planet, Sector sector, Camera3D cam, PlanetParams params, Vec2 parallax) {
            return false;
        }
    }

    /** Optional interface custom Planet subclasses can implement to supply a SkyProvider automatically. */
    public interface SkyPlanet {
        SkyProvider skyProvider();
    }

    private static final class AtlasShadow {
        static final AtlasShadow none = new AtlasShadow(null, null);
        final TextureRegion shared;
        final TextureRegion[] variants;
        final boolean any;

        AtlasShadow(TextureRegion shared, TextureRegion[] variants) {
            this.shared = shared;
            this.variants = variants;
            this.any = shared != null || variants != null;
        }
    }

    private static final ObjectMap<Floor, IceSurface> iceRegistry = new ObjectMap<>();
    private static final Seq<Floor> iceOrder = new Seq<>();
    private static final ObjectMap<Block, BlockShadow> shadowRegistry = new ObjectMap<>();
    private static final ObjectMap<Block, AtlasShadow> atlasShadowCache = new ObjectMap<>();
    private static final ObjectMap<Planet, SkyProvider> skyRegistry = new ObjectMap<>();
    private static TextureAtlas cachedAtlas;
    private static int cachedAtlasSize = -1;
    private static boolean defaultsRegistered;
    private static int iceRev;
    private static int skyRev;

    private SurfaceEffects() {}

    private static void ensureDefaults() {
        if (defaultsRegistered || Blocks.ice == null) return;
        defaultsRegistered = true;
        putDefault(Blocks.ice, defaultIceGloss, true, defaultBandCut);
        putDefault(Blocks.redIce, defaultIceGloss, true, defaultBandCut);
        putDefault(Blocks.iceSnow, defaultFrostGloss, false, 1f);
    }

    private static void putDefault(mindustry.world.Block block, float gloss, boolean bands, float cut) {
        if (block instanceof Floor floor && !iceRegistry.containsKey(floor)) {
            iceRegistry.put(floor, new IceSurface(gloss, bands, cut));
            iceOrder.add(floor);
            iceRev++;
        }
    }

    /** Registers or updates a floor as a reflective ice surface. */
    public static void registerIce(Floor floor, float gloss, boolean highlightBands) {
        registerIce(floor, gloss, highlightBands, highlightBands ? defaultBandCut : 1f);
    }

    /** Registers or updates a floor as a reflective ice surface with custom highlight-band attenuation. */
    public static void registerIce(Floor floor, float gloss, boolean highlightBands, float bandCut) {
        if (floor == null) return;
        ensureDefaults();
        if (!iceRegistry.containsKey(floor)) iceOrder.add(floor);
        iceRegistry.put(floor, new IceSurface(gloss, highlightBands, bandCut));
        iceRev++;
    }

    /** Removes a floor from ice reflection handling. */
    public static void unregisterIce(Floor floor) {
        if (floor == null) return;
        ensureDefaults();
        if (iceRegistry.remove(floor) != null) {
            iceOrder.remove(floor);
            iceRev++;
        }
    }

    /** Returns the ice reflection profile for a floor, or null if it is not an ice reflector. */
    public static IceSurface iceSurface(Floor floor) {
        if (floor == null) return null;
        ensureDefaults();
        IceSurface surface = iceRegistry.get(floor);
        if (surface == null && floor instanceof IceFloor custom) {
            surface = new IceSurface(custom.iceGloss(), custom.iceHighlightBands(), custom.iceBandCut());
            iceRegistry.put(floor, surface);
            iceOrder.add(floor);
            iceRev++;
        }
        return surface;
    }

    public static IceSurface iceSurface(Tile tile) {
        return tile == null ? null : iceSurface(tile.floor());
    }

    static Seq<Floor> iceFloors() {
        ensureDefaults();
        return iceOrder;
    }

    static int iceRevision() {
        ensureDefaults();
        return iceRev;
    }

    /** Registers or updates a custom sky provider for a planet. Passing null unregisters it. */
    public static void registerSkyProvider(Planet planet, SkyProvider provider) {
        if (planet == null) return;
        if (provider == null) {
            unregisterSkyProvider(planet);
            return;
        }
        skyRegistry.put(planet, provider);
        skyRev++;
    }

    /** Removes a previously registered custom sky provider for a planet. */
    public static void unregisterSkyProvider(Planet planet) {
        if (planet == null) return;
        if (skyRegistry.remove(planet) != null) {
            skyRev++;
        }
    }

    /** Returns the custom sky provider for a planet, or null to use default/JSON sky sampling. */
    public static SkyProvider skyProvider(Planet planet) {
        if (planet == null) return null;
        SkyProvider provider = skyRegistry.get(planet);
        if (provider == null && planet instanceof SkyPlanet custom) {
            return custom.skyProvider();
        }
        return provider;
    }

    static int skyRevision() {
        return skyRev;
    }

    /** Registers a fixed directional shadow silhouette for an irregular block or prop. */
    public static void registerShadowProfile(Block block, TextureRegion region) {
        registerShadowProfile(block, region, 0);
    }

    /** Registers a fixed directional shadow silhouette and optional height (1/125 tiles, <= 0 for default). */
    public static void registerShadowProfile(Block block, TextureRegion region, int height) {
        if (block == null || (region == null && height <= 0)) return;
        shadowRegistry.put(block, new BlockShadow(region, null, height));
    }

    /** Registers a per-tile directional shadow silhouette resolver and optional height (1/125 tiles, <= 0 for default). */
    public static void registerShadowProfile(Block block, Func<Tile, TextureRegion> resolver, int height) {
        if (block == null || (resolver == null && height <= 0)) return;
        shadowRegistry.put(block, new BlockShadow(null, resolver, height));
    }

    /** Removes a previously registered directional shadow profile override. */
    public static void unregisterShadowProfile(Block block) {
        if (block == null) return;
        shadowRegistry.remove(block);
    }

    /** Returns true if a block has an explicit registered, interface, or atlas shadow-profile override. */
    public static boolean hasShadowProfile(Block block) {
        if (block == null) return false;
        return shadowRegistry.containsKey(block) || block instanceof ShadowBlock || atlasShadow(block).any;
    }

    /** Resolves an explicit custom shadow profile for a tile, or null to fall back to default sprite contours. */
    public static TextureRegion shadowProfile(Tile tile) {
        if (tile == null) return null;
        Block block = tile.block();
        if (block == null || block == Blocks.air) return null;
        BlockShadow registered = shadowRegistry.get(block);
        if (registered != null) {
            TextureRegion r = registered.resolve(tile);
            if (r != null) return r;
        }
        if (block instanceof ShadowBlock custom) {
            TextureRegion r = custom.shadowProfile(tile);
            if (r != null && r.found()) return r;
        }
        AtlasShadow authored = atlasShadow(block);
        if (authored.any) {
            if (authored.variants != null && authored.variants.length > 0) {
                int seed = tile.build == null ? tile.pos() : tile.build.tile.pos();
                TextureRegion r = authored.variants[Mathf.randomSeed(seed, 0, authored.variants.length - 1)];
                if (r != null && r.found()) return r;
            }
            if (authored.shared != null && authored.shared.found()) return authored.shared;
        }
        return null;
    }

    /** Returns a custom directional shadow height in 1/125-tile units (> 0), or 0 to use the default height. */
    public static int shadowHeight(Tile tile) {
        if (tile == null) return 0;
        Block block = tile.block();
        if (block == null || block == Blocks.air) return 0;
        BlockShadow registered = shadowRegistry.get(block);
        if (registered != null && registered.height > 0) return registered.height;
        if (block instanceof ShadowBlock custom) {
            int h = custom.shadowHeight(tile);
            if (h > 0) return h;
        }
        return 0;
    }

    private static TextureRegion findAtlasShadow(String name) {
        TextureRegion r = Core.atlas.find(name);
        return r != null && r.found() && r.width > 0 && r.height > 0 ? r : null;
    }

    private static AtlasShadow atlasShadow(Block block) {
        if (block == null || Core.atlas == null) return AtlasShadow.none;
        int atlasSize = Core.atlas.getRegions().size;
        if (Core.atlas != cachedAtlas || atlasSize != cachedAtlasSize) {
            atlasShadowCache.clear();
            cachedAtlas = Core.atlas;
            cachedAtlasSize = atlasSize;
        }
        AtlasShadow entry = atlasShadowCache.get(block);
        if (entry != null) return entry;

        TextureRegion shared = findAtlasShadow(block.name + "-shadow-profile");
        TextureRegion[] variants = null;
        int count = block.variants > 0
            ? (block.variantRegions != null && block.variantRegions.length > 0 ? block.variantRegions.length : block.variants)
            : 0;
        if (count > 0) {
            boolean foundVariant = false;
            TextureRegion[] found = new TextureRegion[count];
            for (int i = 0; i < count; i++) {
                TextureRegion specific = findAtlasShadow(block.name + (i + 1) + "-shadow-profile");
                if (specific != null) foundVariant = true;
                found[i] = specific != null ? specific : shared;
            }
            if (foundVariant) variants = found;
        }
        entry = (shared == null && variants == null) ? AtlasShadow.none : new AtlasShadow(shared, variants);
        atlasShadowCache.put(block, entry);
        return entry;
    }

    public static boolean water(Tile tile) {
        return tile != null && tile.floor().isLiquid && tile.floor().liquidDrop == Liquids.water;
    }

    public static boolean ice(Tile tile) {
        return iceSurface(tile) != null;
    }

    public static boolean impact(Unit unit) {
        // Match UnitComp.killed/update. A ship is destroyed immediately, so apply
        // the same overkill threshold to its hull without delaying its death.
        if (!unit.type.createWreck || unit.health <= -unit.maxHealth * unit.type.wreckHealthMultiplier) return false;
        if (!unit.type.naval && !(unit.type.flying && unit.dead && unit.isGrounded())) return false;
        Tile tile = unit.tileOn();
        return !unit.isMissile() && (unit.type.drawBody || unit.type.drawCell)
            && water(tile) && tile.block() == Blocks.air;
    }
}
