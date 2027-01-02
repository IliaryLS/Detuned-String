package detunedstring.graphics;

import arc.Core;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.struct.ObjectMap;
import mindustry.gen.Crawlc;
import mindustry.gen.Unit;
import mindustry.type.UnitType;

/** One choice of sprite and offset for the mirror, its cutout and shadow correction. */
final class WaterUnderside {
    private final ObjectMap<UnitType, TextureRegion> bottoms = new ObjectMap<>();
    private boolean compatible;

    void begin() {
        compatible = Core.settings.getBool(WaterSettings.airCompat, true);
    }

    void clear() {
        bottoms.clear();
    }

    static boolean aircraft(UnitType type) {
        return type.flying && !type.naval;
    }

    static float drop(Unit u) {
        // Orthographic view: only the edge at the point of contact peeks out.
        // Support mechs retain the lift from their boost, never aircraft paint.
        float edge = Mathf.clamp(u.hitSize * 0.12f, 0.75f, 1.25f);
        float height = aircraft(u.type) ? 0.47f * u.hitSize + 9f * u.elevation
            : edge + (u.type.canBoost ? 9f * u.elevation : 0f);
        return height * (1f - u.drownTime);
    }

    private TextureRegion bottom(UnitType type) {
        TextureRegion region = bottoms.get(type);
        if (region == null) {
            // Cache the atlas error region for absent artwork, too.
            region = Core.atlas.find(type.name + "-underside");
            bottoms.put(type, region);
        }
        return region.found() ? region : null;
    }

    TextureRegion body(UnitType type) {
        if (!aircraft(type)) return type.region;
        TextureRegion region = bottom(type);
        return region == null && compatible ? type.region : region;
    }

    boolean layered(UnitType type) {
        return !aircraft(type) || (compatible && bottom(type) == null);
    }

    TextureRegion cell(Unit u) {
        var type = u.type;
        if (!aircraft(type) || !type.drawCell || u instanceof Crawlc || !layered(type)) return null;
        var r = type.cellRegion;
        return r != null && r.found() && r.width > 0 && r.height > 0 && r.scl() > 0f ? r : null;
    }
}
