package detunedstring.graphics;

import arc.Core;
import arc.func.Func;
import arc.graphics.g2d.TextureAtlas;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.gen.Unit;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;

/** Native terrain, extensible ice reflection and shadow-profile registries, and impact rules shared by both mods. */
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
    private static TextureAtlas cachedAtlas;
    private static int cachedAtlasSize = -1;
    private static boolean defaultsRegistered;
    private static int iceRev;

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
