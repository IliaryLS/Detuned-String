package detunedstring.graphics;

import arc.math.Mathf;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.gen.Unit;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;

/** Native terrain, extensible ice reflection registry, and impact rules shared by both mods. */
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

    private static final ObjectMap<Floor, IceSurface> iceRegistry = new ObjectMap<>();
    private static final Seq<Floor> iceOrder = new Seq<>();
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
