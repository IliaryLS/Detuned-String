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
import arc.math.geom.Point2;
import arc.math.geom.Rect;
import arc.struct.IntSeq;
import arc.struct.IntSet;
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
    private final WaterLampCache lamps = new WaterLampCache(this);
    private final WaterFlightLights flights = new WaterFlightLights();
    final WaterTerrainSdf terrain = new WaterTerrainSdf();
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
    private boolean failed, cached, occupied, masked, staticFog, buildings;
    private Team maskTeam;
    private static final byte hidden = 0, empty = 1, solid = 2, changed = 3;
    private final WaterRayFog fog = new WaterRayFog();
    private final IntSet concealed = new IntSet();
    private final IntSeq dirty = new IntSeq();
    private byte[] cells = new byte[0];
    private int casterCount, buildingCount;
    private long[] profiles = new long[0];
    // An empty list with a new revision means the grid was rebuilt.
    private final IntSeq changedCasters = new IntSeq();
    private int geometryRevision, fullMaskUpdates, partialMaskUpdates;

    void onWorldLoad() {
        terrain.onWorldLoad();
    }

    void onTilePreChange(Tile t) {
        terrain.onTilePreChange(t);
    }

    void onTileChange(Tile t) {
        terrain.onTileChange(t);
    }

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

    // Doors and rotating buildings can change without updating world.tileChanges.
    private int shape(Building b) {
        int result = (b.rotation & 3) | (b.checkSolid() ? 4 : 0);
        // Evaluate discovery and per-building visibility once. All tiles in
        // the footprint must see the same result, even during a fog swap.
        if (masked && (!fog.visible(viewer, World.toTile(b.x), World.toTile(b.y)) || b.inFogTo(viewer))) {
            concealed.add(b.pos());
            return result | 8;
        }
        if (masked) concealed.remove(b.pos());
        return result;
    }

    // Hidden buildings cannot claim a cache slot or reuse a previous bake.
    boolean visibleLamp(int x, int y) {
        return buildings && x >= x0 && y >= y0 && x < x1 && y < y1 && cells[index(x, y)] != hidden;
    }

    Shader shader(boolean bake) {
        String prefix = bake ? "#define BAKE\n" : "";
        return new Shader(prefix + tree.get("shaders/detuned-string-rays.vert").readString(),
            prefix + tree.get("shaders/detuned-string-rays.frag").readString()) {
            @Override protected String preprocess(String code, boolean fragment) {
                String glsl = super.preprocess(code, fragment);
                return fragment && legacyES() ? "#extension GL_OES_standard_derivatives : require\n" + glsl : glsl;
            }

            @Override public void apply() {
                if (!bake) flights.uniforms(this);
                lamps.uniforms(this);
                terrain.uniforms(this, 4, x0, y0, buildingCount != 0);
                mask.getTexture().bind(1);
                Gl.activeTexture(Gl.texture0);
                setUniformi("u_mask", 1);
                setUniformf("u_grid", x0 - .5f, y0 - .5f, 1f / tilesize, (float)density / limit);
                setUniformf("u_disc", disc.u, disc.v2, 1f / (disc.u2 - disc.u), 1f / (disc.v - disc.v2));
            }
        };
    }

    private void prepare() {
        if (Draw.getShader() != normal || !renderer.lights.enabled()) return;
        Core.camera.bounds(bounds);
        int left = Math.max(0, (World.toTile(bounds.x) - margin) / chunk * chunk);
        int bottom = Math.max(0, (World.toTile(bounds.y) - margin) / chunk * chunk);
        int right = Math.min(world.width(), ((World.toTile(bounds.x + bounds.width) + margin) / chunk + 1) * chunk);
        int top = Math.min(world.height(), ((World.toTile(bounds.y + bounds.height) + margin) / chunk + 1) * chunk);
        if (left >= right || bottom >= top || Math.max(right - left, top - bottom) > limit / 2) return;
        boolean showBuildings = WaterVisibility.buildings();
        boolean reuse = left == x0 && bottom == y0 && right == x1 && top == y1 && cached
            && maskTeam == viewer && state.rules.fog == masked && state.rules.staticFog == staticFog
            && buildings == showBuildings;
        buildings = showBuildings;
        x0 = left;
        y0 = bottom;
        x1 = right;
        y1 = top;
        density = Math.min(3, limit / Math.max(x1 - x0, y1 - y0));

        try {
            if (trace == null) {
                disc = Core.atlas.find("circle-shadow");
                trace = shader(false);
                mask = new FrameBuffer(limit, limit);
                mask.getTexture().setFilter(TextureFilter.linear);
            }
            updateMask(!reuse);
            revision = world.tileChanges;
            cached = true;
            lamps.prepare(disc, geometryRevision, changedCasters);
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

    private int index(int x, int y) {
        return (y - y0) * (x1 - x0) + x - x0;
    }

    private byte stateAt(Tile t) {
        if (t == null || (masked && !fog.visible(viewer, t.x, t.y))) return hidden;
        if (!buildings && t.build != null) return empty;
        var b = t.block();
        if (!b.obstructsLight || b.privileged || (!b.solid && (t.build == null || !t.build.checkSolid()))) return empty;
        return masked && t.build != null && concealed.contains(t.build.pos()) ? hidden : solid;
    }

    private void changes() {
        for (int i = 0; i < dynamic.size; i++) {
            Building b = dynamic.get(i);
            int now = shape(b);
            if (states.get(i) == now) continue;
            states.set(i, now);
            // If a building's centre leaves vision, even the still-visible
            // fringe must disappear. Clip the footprint to this mask.
            int left = b.tile.x + b.block.sizeOffset, bottom = b.tile.y + b.block.sizeOffset;
            for (int y = Math.max(y0, bottom); y < Math.min(y1, bottom + b.block.size); y++) {
                for (int x = Math.max(x0, left); x < Math.min(x1, left + b.block.size); x++) {
                    int p = index(x, y);
                    if (cells[p] == solid) cells[p] = changed;
                    dirty.add(Point2.pack(x, y));
                }
            }
        }
    }

    // Construction anywhere increments world.tileChanges. Compare the local
    // caster profiles on that scan so unrelated lamps keep their cached rays.
    private long profile(Tile t, byte kind) {
        if (kind != solid) return 0;
        long id = (long)(t.block().id + 1) << 40;
        if (t.build == null) return id;
        return id | ((long)(t.build.rotation & 3) << 32) | (t.build.pos() & 0xffffffffL);
    }

    private void updateMask(boolean reset) {
        boolean full = reset || revision != world.tileChanges;
        changedCasters.clear();
        dirty.clear();
        masked = state.rules.fog;
        maskTeam = viewer;
        staticFog = state.rules.staticFog;
        if (masked) fog.capture(viewer, x0, y0, x1, y1, full, dirty);
        if (full) {
            dynamic.clear();
            states.clear();
            concealed.clear();
            int size = (x1 - x0) * (y1 - y0);
            if (cells.length < size) cells = new byte[size];
            if (profiles.length < size) profiles = new long[size];
            casterCount = 0;
            buildingCount = 0;
            fullMaskUpdates++;
        } else {
            changes();
            // Compact in place. A cell can be marked by both the bitmap
            // diff and a door or a multiblock changing state.
            int n = 0;
            for (int i = 0; i < dirty.size; i++) {
                int pos = dirty.get(i), x = Point2.x(pos), y = Point2.y(pos);
                int p = index(x, y);
                Tile tile = world.tile(x, y);
                byte old = cells[p], now = stateAt(tile);
                if (old == now) continue;
                cells[p] = now;
                profiles[p] = profile(tile, now);
                dirty.items[n++] = pos;
                if (old >= solid || now == solid) {
                    if (old < solid) casterCount++;
                    if (now < solid) casterCount--;
                    if (tile != null && tile.build != null) {
                        if (old < solid) buildingCount++;
                        if (now < solid) buildingCount--;
                    } else {
                        terrain.onFogTile(tile);
                    }
                    changedCasters.add(pos);
                }
            }
            dirty.size = n;
            if (n == 0) {
                terrain.ensure(viewer, fog, x0, y0, x1, y1);
                occupied = buildingCount != 0 || terrain.hasTerrain();
                return;
            }
            partialMaskUpdates++;
        }

        Draw.flush();
        saved.set(Draw.proj());
        Blending old = Draw.getBlend();
        if (full) mask.begin(masked ? unseen : Color.clear);
        else mask.begin();
        try {
            Draw.proj(x0 - .5f, y0 - .5f, (float)limit / density, (float)limit / density);
            Draw.blend(Blending.disabled);
            Draw.mixcol();
            if (full) {
                for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
                    Tile t = world.tile(x, y);
                    if (buildings && t != null && t.build != null) {
                        var b = t.block();
                        if ((b.solidifes || (b.rotate && b.rotateDraw) || (masked && (b.size > 1 || t.build.team != viewer)))
                            && x == Math.max(x0, t.build.tile.x + b.sizeOffset)
                            && y == Math.max(y0, t.build.tile.y + b.sizeOffset)) {
                            dynamic.add(t.build);
                            states.add(shape(t.build));
                        }
                    }
                    int p = index(x, y);
                    byte now = cells[p] = stateAt(t);
                    long key = profile(t, now);
                    if (!reset && profiles[p] != key) changedCasters.add(Point2.pack(x, y));
                    profiles[p] = key;
                    if (now == solid) {
                        casterCount++;
                        if (t.build != null) buildingCount++;
                    }
                    if (now != (masked ? hidden : empty)) drawCell(t, now);
                }
            } else {
                for (int i = 0; i < dirty.size; i++) {
                    int pos = dirty.get(i), x = Point2.x(pos), y = Point2.y(pos);
                    drawCell(world.tile(x, y), cells[index(x, y)]);
                }
            }
            Draw.flush();
        } finally {
            Draw.reset();
            Draw.blend(old);
            old.apply();
            Draw.proj(saved);
            mask.end();
        }
        boolean terrainUpdated = terrain.ensure(viewer, fog, x0, y0, x1, y1);
        if (reset || terrainUpdated || !changedCasters.isEmpty()) geometryRevision++;
        occupied = buildingCount != 0 || terrain.hasTerrain();
    }

    private void drawCell(Tile t, byte kind) {
        // Static natural terrain walls are traced analytically via WaterTerrainSdf;
        // keep u_mask strictly for dynamic buildings and fog unseen cells.
        if (kind != solid || t.build == null) {
            Draw.color(kind == hidden ? unseen : Color.clear);
            Draw.rect(Core.atlas.white(), t.x, t.y, 1f, 1f);
            return;
        }
        // R packs local X and height into two nibbles. Large buildings
        // use the full byte for X and assume maximum height.
        int size = t.build == null ? 1 : t.block().size, offset = (size - 1) / 2;
        Tile origin = t.build == null ? t : t.build.tile;
        int height = Math.max(80, Sunlight.heightVisible(t));
        int packedX = t.x - origin.x + offset + (size <= 16 ? ((height + 8) & 0xf0) : 0);
        float key = Color.toFloatBits(packedX, t.y - origin.y + offset, size, 254);
        TextureRegion r = Sunlight.shaped(t) ? Sunlight.profile(t) : null;
        if (r != null) {
            Sunlight.drawProfile(t, r, key, quad);
        } else {
            Draw.color(key);
            Draw.rect(Core.atlas.white(), t.x, t.y, 1f, 1f);
        }
    }

    // v160.8 draws queued lines and textured lights first, then batches the
    // discs. Switching here flushes all earlier lights with their own shader.
    private void beginCircles() {
        if (viewer != null && Draw.getShader() == normal) {
            Draw.shader(trace);
            flights.begin(disc, lamps);
        }
    }

    void restore() {
        flights.restore();
        if (trace != null && Draw.getShader() == trace) Draw.shader();
    }

    void dispose() {
        restore();
        flights.dispose();
        lamps.dispose();
        terrain.dispose();
        collect = false;
        cached = false;
        fog.clear();
        cells = new byte[0];
        profiles = new long[0];
        maskTeam = null;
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
