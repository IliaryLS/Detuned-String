package detunedstring.graphics;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.struct.Seq;
import arc.util.Time;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.type.UnitType;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.environment.StaticWall;
import mindustry.world.draw.DrawTurret;

import static mindustry.Vars.*;

/** Stretch just the wet edge of a sprite. Both types of receiver use the same world-space wave. */
final class WaterReflection extends Shader {
    private static final Blending unshadow = new Blending(Gl.dstColor, Gl.one, Gl.zero, Gl.one);
    private static final int bank = 0, lift = 1, silhouette = 2;
    private final Seq<ShadowLayer> layers = new Seq<>();
    private int pass;
    private final WaterProjection surface;
    private final Rect bounds = new Rect();
    private final float[] quad = new float[24];
    private Team viewer;
    private boolean sideShadows;

    WaterReflection(WaterProjection surface) {
        super(tree.get("shaders/detuned-string-reflection.vert"), tree.get("shaders/detuned-string-reflection.frag"));
        this.surface = surface;
    }

    void clear() {
        for (var layer : layers) layer.members.clear();
        viewer = null;
    }

    boolean replaces(Tile tile) {
        return surface.water(tile.x, tile.y);
    }

    void add(Unit u) {
        if (u.type.shadowRegion == null || !u.type.shadowRegion.found()) return;
        // Match UnitType.draw. Queue one correction per native layer after all of that
        // layer's stock shadows, but before its units, weapons and cell lights.
        float z = Math.min(Layer.darkness, (u.elevation > 0.5f ? u.type.flyingLayer : u.type.groundLayer) - 1f);
        ShadowLayer target = null;
        for (var layer : layers) if (layer.z == z) {
            target = layer;
            break;
        }
        if (target == null) {
            target = new ShadowLayer(z);
            layers.add(target);
        }
        if (target.members.isEmpty()) {
            float prev = Draw.z();
            Draw.draw(z + 0.015f, target);
            Draw.z(prev);
        }
        target.members.add(u);
    }

    void schedule(Team team, boolean sideShadows) {
        this.sideShadows = sideShadows;
        clear();
        viewer = team;
        float z = Draw.z();
        Draw.draw(Layer.block - 0.94f, this::drawBanks);
        Draw.z(z);
    }

    @Override public void apply() {
        setUniformf("u_phase", Time.time * 0.047f);
        setUniformf("u_slope", Sunlight.sx / Sunlight.sy);
        setUniformi("u_pass", pass);
        setUniformf("u_gray", Pal.darkestGray.r, Pal.darkestGray.g, Pal.darkestGray.b);
    }

    // Replace just the water pixels of the stock shadow. No global sprite or palette changes.
    private final class ShadowLayer implements Runnable {
        final float z;
        final Seq<Unit> members = new Seq<>();

        ShadowLayer(float z) {
            this.z = z;
        }

        @Override public void run() {
            Blending original = Draw.getBlend();
            Draw.shader(WaterReflection.this);
            try {
                pass = lift;
                Draw.blend(unshadow);
                for (Unit u : members) project(u);
                Draw.flush();
                pass = silhouette;
                Draw.blend(Blending.normal);
                for (Unit u : members) project(u);
                Draw.flush();
            } finally {
                Draw.shader();
                Draw.blend(original);
                original.apply();
                Draw.reset();
                members.clear();
            }
        }
    }

    private void project(Unit u) {
        var type = u.type;
        boolean stock = u.isFlying() || type.shadowElevation > 0f;
        if (pass == lift && !stock) return;
        float alpha = stock ? u.shadowAlpha : 1f;
        if (alpha <= 0f) return;
        float elevation = Mathf.clamp(u.elevation, type.shadowElevation, 1f) * type.shadowElevationScl * (1f - u.drownTime);
        if (pass == silhouette && !u.isFlying()) {
            elevation = Math.max(elevation, sideShadows ? Sunlight.reach(u) : 0.11f * (1f - u.drownTime));
        }
        float x = u.x + UnitType.shadowTX * elevation, y = u.y + UnitType.shadowTY * elevation;
        // Use the native full silhouette, including weapon outlines. No sprite RGB or cell tint.
        TextureRegion r = type.shadowRegion;
        Draw.color(Color.white, (pass == lift ? Pal.shadow.a : 0.40f) * alpha);
        surface.draw(r, x, y, r.width * r.scl(), r.height * r.scl(), u.rotation - 90f);
    }

    private void drawBanks() {
        pass = bank;
        Core.camera.bounds(bounds);
        int left = Math.max(0, World.toTile(bounds.x)), bottom = Math.max(0, World.toTile(bounds.y));
        int right = Math.min(world.width(), World.toTile(bounds.x + bounds.width) + 3);
        int top = Math.min(world.height(), World.toTile(bounds.y + bounds.height) + 3);
        Draw.shader(this);
        try {
            for (int y = bottom; y < top; y++) for (int x = left; x < right; x++) {
                Tile tile = world.tile(x, y);
                var block = tile.block();
                if (!block.solid || (tile.build == null && !(block instanceof StaticWall))) continue;
                // An exposed side may face sand and still reach water around a diagonal corner.
                // Test water at the destination, not at the foot of the wall.
                boolean south = open(x, y - 1), west = open(x - 1, y);
                if (!south && !west) continue;
                int height = Sunlight.height(tile, viewer);
                if (height == 0) continue;
                // Turret icons include guns. Only the fixed base can meet the waterline.
                TextureRegion r = block.fullIcon;
                if (block instanceof Turret turret && turret.drawer instanceof DrawTurret draw) r = draw.base;
                else if (block.variants > 0 && block.variantRegions != null) {
                    r = block.variantRegions[Mathf.randomSeed(tile.pos(), 0, block.variants - 1)];
                }
                if (r == null || !r.found()) continue;
                if (south) edge(tile, r, height, false);
                if (west) edge(tile, r, height, true);
            }
        } finally {
            Draw.shader();
        }
    }

    private boolean open(int x, int y) {
        Tile t = world.tile(x, y);
        return t != null && (!state.rules.fog || fogControl.isVisibleTile(viewer, x, y)) && !t.solid();
    }

    private void edge(Tile tile, TextureRegion r, int height, boolean west) {
        var block = tile.block();
        int size = block.size;
        int rot = tile.build != null && block.rotate && block.rotateDraw ? tile.build.rotation & 3 : 0;
        float ox = tile.build == null ? 0 : tile.x - tile.build.x / tilesize + (size - 1) * 0.5f;
        float oy = tile.build == null ? 0 : tile.y - tile.build.y / tilesize + (size - 1) * 0.5f;
        for (int i = 0; i < rot; i++) {
            float prev = ox;
            ox = oy;
            oy = size - 1 - prev;
        }
        float du = (r.u2 - r.u) / size, dv = (r.v2 - r.v) / size;
        float spans = Color.toFloatBits(Math.min(255, Math.round(du * 4080)), Math.min(255, Math.round(dv * 4080)), rot, 254);
        // Each fragment traces back to exactly one half-open edge. Adjacent walls share the
        // same displaced boundary, even when the two faces belong to different sprites.
        int range = height <= 100 ? 1 : 2;
        for (int i = west ? 1 : 0; i <= range; i++) for (int j = west ? 0 : 1; j <= range; j++) {
            int x = tile.x - i, y = tile.y - j;
            if (!surface.water(x, y)) continue;
            if (i == 2 && !open(x + 1, y) && !open(x + 1, y + 1)) continue;
            if (j == 2 && !open(x, y + 1) && !open(x + 1, y + 1)) continue;
            for (int k = 0; k < 4; k++) {
                int a = k < 2 ? 0 : 1, b = k == 1 || k == 2 ? 1 : 0, q = k * 6;
                quad[q] = (x + a - 0.5f) * tilesize;
                quad[q + 1] = (y + b - 0.5f) * tilesize;
                quad[q + 2] = Color.toFloatBits(2 - i + a, 2 - j + b, west ? 255 : 0, height);
                quad[q + 3] = r.u + ox * du;
                quad[q + 4] = r.v2 - oy * dv;
                quad[q + 5] = spans;
            }
            Draw.vert(r.texture, quad, 0, quad.length);
        }
    }
}
