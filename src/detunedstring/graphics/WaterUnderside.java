package detunedstring.graphics;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.Gl;
import arc.graphics.Pixmap;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.PixmapPacker;
import arc.graphics.g2d.PixmapRegion;
import arc.graphics.g2d.TextureAtlas;
import arc.graphics.g2d.TextureAtlas.AtlasRegion;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.FrameBuffer;
import arc.math.Mat;
import arc.math.Mathf;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.ScreenUtils;
import mindustry.Vars;
import mindustry.gen.Crawlc;
import mindustry.gen.Unit;
import mindustry.type.UnitType;

/**
 * Resolves unit underside sprites (<unit>-underside), optional shadow overrides
 * (<unit>-underside-shadow), and runtime auto-generated flat undersides for
 * air, ground and naval units when underside fallback is enabled.
 */
final class WaterUnderside {
    private static final TextureRegion none = new TextureRegion();
    private final ObjectMap<UnitType, TextureRegion> bottoms = new ObjectMap<>();
    private final ObjectMap<UnitType, TextureRegion> shadows = new ObjectMap<>();
    private final ObjectMap<UnitType, TextureRegion> generated = new ObjectMap<>();
    private final ObjectMap<UnitType, TextureRegion> legBottoms = new ObjectMap<>();
    private final ObjectMap<UnitType, TextureRegion> legGenerated = new ObjectMap<>();
    private final ObjectMap<UnitType, TextureRegion> baseBottoms = new ObjectMap<>();
    private final ObjectMap<UnitType, TextureRegion> baseGenerated = new ObjectMap<>();
    private TextureAtlas generatedAtlas;
    private boolean generatedReady;
    private boolean compatible;

    void begin() {
        compatible = Core.settings.getBool(WaterSettings.airCompat, true);
        if (compatible && !generatedReady) generateMissing();
    }

    void clear() {
        bottoms.clear();
        shadows.clear();
        legBottoms.clear();
        baseBottoms.clear();
    }

    void dispose() {
        clear();
        generated.clear();
        legGenerated.clear();
        baseGenerated.clear();
        generatedReady = false;
        if (generatedAtlas != null) {
            generatedAtlas.dispose();
            generatedAtlas = null;
        }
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

    private static boolean valid(TextureRegion r) {
        return r != null && r.found() && r.width > 0 && r.height > 0 && r.scl() > 0f;
    }

    private static TextureRegion lookup(UnitType type, String suffix) {
        TextureRegion region = Core.atlas.find(type.name + suffix);
        if (!valid(region) && type.isVanilla()) {
            region = Core.atlas.find("detuned-string-lighting-" + type.name + suffix);
            if (!valid(region)) {
                region = Core.atlas.find("detuned-string-" + type.name + suffix);
            }
        }
        return valid(region) ? region : null;
    }

    private TextureRegion authored(UnitType type) {
        TextureRegion region = bottoms.get(type);
        if (region == null) {
            region = lookup(type, "-underside");
            bottoms.put(type, region == null ? none : region);
        }
        return region == none ? null : region;
    }

    private TextureRegion authoredLeg(UnitType type) {
        TextureRegion region = legBottoms.get(type);
        if (region == null) {
            region = lookup(type, "-leg-underside");
            legBottoms.put(type, region == null ? none : region);
        }
        return region == none ? null : region;
    }

    private TextureRegion authoredBase(UnitType type) {
        TextureRegion region = baseBottoms.get(type);
        if (region == null) {
            region = lookup(type, "-base-underside");
            baseBottoms.put(type, region == null ? none : region);
        }
        return region == none ? null : region;
    }

    /** Packs flat underside fallbacks for every unit (and boost-mech legs/bases) lacking authored underside sprites. */
    private void generateMissing() {
        generatedReady = true;
        if (Vars.content == null || Core.atlas == null) return;
        Seq<UnitType> pending = new Seq<>();
        Seq<UnitType> pendingLegs = new Seq<>();
        Seq<UnitType> pendingBases = new Seq<>();
        int maxW = 0, maxH = 0;
        for (UnitType type : Vars.content.units()) {
            if (authored(type) == null && type.region instanceof AtlasRegion ar && valid(ar)
                && ar.width <= 512 && ar.height <= 512) {
                pending.add(type);
                if (ar.width > maxW) maxW = ar.width;
                if (ar.height > maxH) maxH = ar.height;
            }
            if (type.canBoost) {
                if (authoredLeg(type) == null && type.legRegion instanceof AtlasRegion lr && valid(lr)
                    && lr.width <= 512 && lr.height <= 512) {
                    pendingLegs.add(type);
                    if (lr.width > maxW) maxW = lr.width;
                    if (lr.height > maxH) maxH = lr.height;
                }
                if (authoredBase(type) == null && type.baseRegion instanceof AtlasRegion br && valid(br)
                    && br.width <= 512 && br.height <= 512) {
                    pendingBases.add(type);
                    if (br.width > maxW) maxW = br.width;
                    if (br.height > maxH) maxH = br.height;
                }
            }
        }
        if (pending.isEmpty() && pendingLegs.isEmpty() && pendingBases.isEmpty()) return;

        PixmapPacker packer = null;
        FrameBuffer fbo = null;
        ObjectMap<UnitType, Float> scales = new ObjectMap<>();
        ObjectMap<UnitType, Float> legScales = new ObjectMap<>();
        ObjectMap<UnitType, Float> baseScales = new ObjectMap<>();
        Mat savedProj = new Mat().set(Draw.proj());
        float savedZ = Draw.z(), xs = Draw.xscl, ys = Draw.yscl;
        Blending savedBlend = Draw.getBlend();
        Draw.flush();
        try {
            fbo = new FrameBuffer(Math.max(16, maxW), Math.max(16, maxH));
            packer = new PixmapPacker(2048, 2048, 2, true);
            fbo.begin();
            try {
                Draw.proj(0f, 0f, fbo.getWidth(), fbo.getHeight());
                for (UnitType type : pending) {
                    packGenerated((AtlasRegion)type.region, type.name + "-auto-underside", packer);
                    scales.put(type, ((AtlasRegion)type.region).scale);
                }
                for (UnitType type : pendingLegs) {
                    packGenerated((AtlasRegion)type.legRegion, type.name + "-leg-auto-underside", packer);
                    legScales.put(type, ((AtlasRegion)type.legRegion).scale);
                }
                for (UnitType type : pendingBases) {
                    packGenerated((AtlasRegion)type.baseRegion, type.name + "-base-auto-underside", packer);
                    baseScales.put(type, ((AtlasRegion)type.baseRegion).scale);
                }
            } finally {
                fbo.end();
            }
            if (scales.size > 0 || legScales.size > 0 || baseScales.size > 0) {
                TextureFilter filter = Core.settings.getBool("linear", false) ? TextureFilter.linear : TextureFilter.nearest;
                generatedAtlas = packer.generateTextureAtlas(filter, filter, false);
                for (var entry : scales.entries()) {
                    AtlasRegion region = generatedAtlas.find(entry.key.name + "-auto-underside");
                    if (valid(region)) {
                        region.scale = entry.value;
                        generated.put(entry.key, region);
                    }
                }
                for (var entry : legScales.entries()) {
                    AtlasRegion region = generatedAtlas.find(entry.key.name + "-leg-auto-underside");
                    if (valid(region)) {
                        region.scale = entry.value;
                        legGenerated.put(entry.key, region);
                    }
                }
                for (var entry : baseScales.entries()) {
                    AtlasRegion region = generatedAtlas.find(entry.key.name + "-base-auto-underside");
                    if (valid(region)) {
                        region.scale = entry.value;
                        baseGenerated.put(entry.key, region);
                    }
                }
                Log.info("[detuned-string] Auto-generated @ unit underside sprite(s).", generated.size);
            }
        } catch (Throwable ex) {
            Log.warn("[detuned-string] Underside auto-generation skipped: @", ex.getMessage());
        } finally {
            Draw.reset();
            Draw.scl(xs, ys);
            Draw.z(savedZ);
            Draw.blend(savedBlend);
            savedBlend.apply();
            Draw.proj(savedProj);
            if (fbo != null) fbo.dispose();
            if (packer != null) packer.dispose();
        }
    }

    private static void packGenerated(AtlasRegion ar, String name, PixmapPacker packer) {
        Gl.clearColor(0f, 0f, 0f, 0f);
        Gl.clear(Gl.colorBufferBit);
        Draw.reset();
        Draw.blend(Blending.disabled);
        Draw.rect(ar, ar.width * 0.5f, ar.height * 0.5f, ar.width, ar.height);
        Draw.flush();
        Pixmap captured = ScreenUtils.getFrameBufferPixmap(0, 0, ar.width, ar.height, true);
        Pixmap pm = null;
        try {
            pm = WaterUndersideGenerator.generate(new PixmapRegion(captured));
            packer.pack(name, pm);
        } finally {
            if (pm != null) pm.dispose();
            captured.dispose();
        }
    }

    private TextureRegion autoGenerated(UnitType type) {
        if (!compatible || !(type.region instanceof AtlasRegion)) return null;
        return generated.get(type);
    }

    private TextureRegion autoGeneratedLeg(UnitType type) {
        if (!compatible || !(type.legRegion instanceof AtlasRegion)) return null;
        return legGenerated.get(type);
    }

    private TextureRegion autoGeneratedBase(UnitType type) {
        if (!compatible || !(type.baseRegion instanceof AtlasRegion)) return null;
        return baseGenerated.get(type);
    }

    TextureRegion leg(UnitType type) {
        TextureRegion region = authoredLeg(type);
        if (region != null) return region;
        region = autoGeneratedLeg(type);
        if (region != null) return region;
        return valid(type.legRegion) ? type.legRegion : null;
    }

    boolean legDedicated(UnitType type) {
        return authoredLeg(type) != null || autoGeneratedLeg(type) != null;
    }

    TextureRegion base(UnitType type) {
        TextureRegion region = authoredBase(type);
        if (region != null) return region;
        region = autoGeneratedBase(type);
        if (region != null) return region;
        return valid(type.baseRegion) ? type.baseRegion : null;
    }

    boolean baseDedicated(UnitType type) {
        return authoredBase(type) != null || autoGeneratedBase(type) != null;
    }

    /** Optional soft-shadow mask override (<unit>-underside-shadow); null falls back to shader softening. */
    TextureRegion shadow(UnitType type) {
        TextureRegion region = shadows.get(type);
        if (region == null) {
            region = lookup(type, "-underside-shadow");
            shadows.put(type, region == null ? none : region);
        }
        return region == none ? null : region;
    }

    TextureRegion body(UnitType type) {
        TextureRegion region = authored(type);
        if (region != null) return region;
        region = autoGenerated(type);
        if (region != null) return region;
        if (!aircraft(type)) return type.region;
        return compatible ? type.region : null;
    }

    /** True when using a dedicated (authored or auto-generated) underside sprite rather than stock top art. */
    boolean dedicated(UnitType type) {
        return authored(type) != null || autoGenerated(type) != null;
    }

    boolean layered(UnitType type) {
        return !dedicated(type) && (!aircraft(type) || compatible);
    }

    TextureRegion cell(Unit u) {
        var type = u.type;
        if (!aircraft(type) || !type.drawCell || u instanceof Crawlc || body(type) == null) return null;
        var r = type.cellRegion;
        return valid(r) ? r : null;
    }
}
