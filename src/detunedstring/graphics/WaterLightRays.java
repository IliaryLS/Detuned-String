package detunedstring.graphics;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.FrameBuffer;
import arc.graphics.gl.Shader;
import arc.math.Mat;
import arc.math.geom.Rect;
import arc.struct.IntSeq;
import arc.struct.Seq;
import arc.util.Log;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.world.Tile;

import static mindustry.Vars.*;

/** Trace the native circular light sprites before the stock light map combines them. */
final class WaterLightRays {
    static final String setting = "detuned-string-light-rays";
    // A fully boosted stock illuminator reaches 87.5 tiles. Snap the padded
    // view to chunks so a small camera pan can reuse the same texture.
    private static final int margin = 88, chunk = 16, limit = 1024;
    private static final Color unseen = new Color(0f, 0f, 1f, 0f);
    private final WaterFlightLights flights = new WaterFlightLights();
    private boolean collect;
    private final Seq<Building> dynamic = new Seq<>();
    private final IntSeq states = new IntSeq();
    private final Mat saved = new Mat();
    private final Rect bounds = new Rect();
    private final float[] quad = new float[24];
    private final Runnable circles = this::beginCircles;
    private FrameBuffer mask;
    private TextureRegion disc;
    private Shader trace, normal;
    private Team viewer;
    private int x0, y0, x1, y1, density, revision;
    private boolean failed, cached, occupied;

    void unit(Unit unit) {
        if (collect) flights.add(unit);
    }

    void schedule(Team team) {
        collect = false;
        flights.clear();
        if (failed) return;
        if (!Core.settings.getBool(setting, false)) {
            if (mask != null) dispose();
            return;
        }
        if (!enableLight || !renderer.lights.enabled()) return;
        if (legacyES() && !Core.graphics.supportsExtension("GL_OES_standard_derivatives")) return;
        collect = true;
        viewer = team;
        normal = Draw.getShader();
        float z = Draw.z();
        Draw.drawRange(Layer.light, .0001f, this::prepare, this::restore);
        Draw.z(z);
    }

    private static boolean legacyES() {
        return Core.app.isMobile() && Core.gl30 == null;
    }

    // A door can toggle or a building rotate without changing world.tileChanges.
    // Never retain the visible geometry across fog updates.
    private int shape(Building b) {
        return (b.rotation & 3) | (b.checkSolid() ? 4 : 0);
    }

    private boolean valid() {
        if (!cached || revision != world.tileChanges || state.rules.fog) return false;
        for (int i = 0; i < dynamic.size; i++) {
            if (shape(dynamic.get(i)) != states.get(i)) return false;
        }
        return true;
    }

    private void prepare() {
        if (Draw.getShader() != normal || !renderer.lights.enabled()) return;
        Core.camera.bounds(bounds);
        int left = Math.max(0, (World.toTile(bounds.x) - margin) / chunk * chunk);
        int bottom = Math.max(0, (World.toTile(bounds.y) - margin) / chunk * chunk);
        int right = Math.min(world.width(), ((World.toTile(bounds.x + bounds.width) + margin) / chunk + 1) * chunk);
        int top = Math.min(world.height(), ((World.toTile(bounds.y + bounds.height) + margin) / chunk + 1) * chunk);
        if (left >= right || bottom >= top || Math.max(right - left, top - bottom) > limit / 2) return;
        boolean reuse = left == x0 && bottom == y0 && right == x1 && top == y1 && valid();
        x0 = left;
        y0 = bottom;
        x1 = right;
        y1 = top;
        density = Math.min(3, limit / Math.max(x1 - x0, y1 - y0));

        try {
            if (trace == null) {
                disc = Core.atlas.find("circle-shadow");
                trace = new Shader(tree.get("shaders/detuned-string-rays.vert"), tree.get("shaders/detuned-string-rays.frag")) {
                    @Override protected String preprocess(String code, boolean fragment) {
                        String glsl = super.preprocess(code, fragment);
                        return fragment && legacyES() ? "#extension GL_OES_standard_derivatives : require\n" + glsl : glsl;
                    }

                    @Override public void apply() {
                        flights.uniforms(this);
                        mask.getTexture().bind(1);
                        Gl.activeTexture(Gl.texture0);
                        setUniformi("u_mask", 1);
                        setUniformf("u_grid", x0 - .5f, y0 - .5f, 1f / tilesize, (float)density / limit);
                        setUniformf("u_disc", disc.u, disc.v2, 1f / (disc.u2 - disc.u), 1f / (disc.v - disc.v2));
                    }
                };
                mask = new FrameBuffer(limit, limit);
                mask.getTexture().setFilter(TextureFilter.linear);
            }
            if (!reuse) {
                occupied = renderMask();
                revision = world.tileChanges;
                cached = !state.rules.fog;
            }
            // Aircraft move independently of the cached building silhouettes.
            if (occupied) {
                flights.receivers();
                renderer.lights.add(circles);
            }
        } catch (RuntimeException ex) {
            failed = true;
            dispose();
            Log.warn("[detuned-string] Using native point lights: @", ex.getMessage());
        }
    }

    private boolean renderMask() {
        dynamic.clear();
        states.clear();
        Draw.flush();
        saved.set(Draw.proj());
        Blending old = Draw.getBlend();
        boolean fog = state.rules.fog;
        mask.begin(fog ? unseen : Color.clear);
        boolean any = false;
        try {
            Draw.proj(x0 - .5f, y0 - .5f, (float)limit / density, (float)limit / density);
            Draw.blend(Blending.disabled);
            Draw.mixcol();
            for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
                Tile t = world.tile(x, y);
                if (t == null || (fog && !fogControl.isVisibleTile(viewer, x, y))) continue;
                var block = t.block();
                if (!fog && t.build != null && t.isCenter() && (block.solidifes || (block.rotate && block.rotateDraw))) {
                    dynamic.add(t.build);
                    states.add(shape(t.build));
                }
                if (!block.obstructsLight || block.privileged || (!block.solid && (t.build == null || !t.build.checkSolid()))) {
                    if (fog) {
                        Draw.color(Color.clear);
                        Draw.rect(Core.atlas.white(), x, y, 1f, 1f);
                    }
                    continue;
                }
                if (fog && t.build != null && (t.build.inFogTo(viewer) || !fogControl.isVisible(viewer, t.build.x, t.build.y))) continue;
                // R packs the local X and caster height in two nibbles.
                // Very large mod buildings use the full byte and maximum height.
                // G/B store local Y and size. A retains unmodified sprite coverage.
                int size = t.build == null ? 1 : block.size, offset = (size - 1) / 2;
                Tile origin = t.build == null ? t : t.build.tile;
                int height = Math.max(80, Sunlight.height(t, viewer));
                int packedX = x - origin.x + offset + (size <= 16 ? ((height + 8) & 0xf0) : 0);
                float key = Color.toFloatBits(packedX, y - origin.y + offset, size, 254);
                TextureRegion r = Sunlight.shaped(t) ? Sunlight.profile(t) : null;
                if (r != null) {
                    Sunlight.drawProfile(t, r, key, quad);
                } else {
                    Draw.color(key);
                    Draw.rect(Core.atlas.white(), x, y, 1f, 1f);
                }
                any = true;
            }
            Draw.flush();
        } finally {
            Draw.reset();
            Draw.blend(old);
            old.apply();
            Draw.proj(saved);
            mask.end();
        }
        return any;
    }

    // v160.8 draws queued lines and textured lights first, then batches the
    // discs. Switching here flushes all earlier lights with their own shader.
    private void beginCircles() {
        if (viewer != null && Draw.getShader() == normal) {
            Draw.shader(trace);
            flights.begin(disc);
        }
    }

    void restore() {
        flights.restore();
        if (trace != null && Draw.getShader() == trace) Draw.shader();
    }

    void dispose() {
        restore();
        flights.dispose();
        collect = false;
        cached = false;
        dynamic.clear();
        states.clear();
        viewer = null;
        normal = null;
        if (trace != null) trace.dispose();
        if (mask != null) mask.dispose();
        trace = null;
        mask = null;
    }
}
