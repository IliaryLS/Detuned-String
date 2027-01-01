package detunedstring.graphics;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.FrameBuffer;
import arc.math.Angles;
import arc.math.Mat;
import arc.math.Mathf;
import arc.math.geom.Point2;
import arc.math.geom.Rect;
import arc.struct.IntSet;
import arc.struct.Seq;
import arc.util.Log;
import mindustry.content.Fx;
import mindustry.core.World;
import mindustry.entities.Effect;
import mindustry.entities.part.DrawPart;
import mindustry.entities.part.RegionPart;
import mindustry.entities.part.ShapePart;
import mindustry.entities.units.WeaponMount;
import mindustry.gen.Crawlc;
import mindustry.gen.EffectState;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.world.Tile;

import static mindustry.Vars.*;

/** One premultiplied weapon layer for the visible water and ice. The hull
 * cuts it out at full opacity before either reflection is faded or refracted. */
final class WaterArmament {
    private static final Blending erase = new Blending(Gl.zero, Gl.oneMinusSrcAlpha);
    private final DrawPart.PartParams params = new DrawPart.PartParams();
    private final Effect.EffectContainer flash = new Effect.EffectContainer();
    private final Mat saved = new Mat();
    private final Rect view = new Rect();
    private final IntSet visible = new IntSet();
    private final Seq<EffectState> flashes = new Seq<>();
    final IntSet tiles = new IntSet();
    private boolean unavailable;
    private int left, right, bottom, top;
    FrameBuffer buffer;
    float x0, y0, width, height;

    void clear() {
        if (buffer != null) buffer.dispose();
        buffer = null;
        visible.clear();
        flashes.clear();
        tiles.clear();
    }

    static float drop(Unit u) {
        return ((u.type.naval ? 0.32f : 0.47f) * u.hitSize + 9f * u.elevation) * (1f - u.drownTime);
    }

    private boolean collect(float x, float y, float radius, boolean water, boolean ice) {
        int x1 = Math.max(left, World.toTile(x - radius)), x2 = Math.min(right, World.toTile(x + radius));
        int y1 = Math.max(bottom, World.toTile(y - radius)), y2 = Math.min(top, World.toTile(y + radius));
        boolean wet = false;
        for (int j = y1; j <= y2; j++) for (int i = x1; i <= x2; i++) {
            Tile t = world.tile(i, j);
            if ((water && SurfaceEffects.water(t)) || (ice && SurfaceEffects.ice(t))) {
                tiles.add(t.pos());
                wet = true;
            }
        }
        return wet;
    }

    private static boolean found(TextureRegion region) {
        return region != null && region.found();
    }

    private static float radius(TextureRegion r) {
        return found(r) ? 0.5f * Mathf.len(r.width, r.height) * r.scl() : 0f;
    }

    boolean begin(Seq<Unit> units, boolean water, boolean ice) {
        if (unavailable) return false;
        Core.camera.bounds(view);
        left = Math.max(0, World.toTile(view.x) - 1);
        bottom = Math.max(0, World.toTile(view.y) - 1);
        right = Math.min(world.width() - 1, World.toTile(view.x + view.width) + 1);
        top = Math.min(world.height() - 1, World.toTile(view.y + view.height) + 1);
        visible.clear();
        flashes.clear();
        tiles.clear();
        for (Unit u : units) {
            if (u.mounts.length == 0 || u.dead || !u.type.drawBody) continue;
            visible.add(u.id);
            float extent = 0f;
            for (WeaponMount m : u.mounts) {
                var w = m.weapon;
                float r = Math.max(radius(w.region), Math.max(radius(w.outlineRegion), radius(w.cellRegion)));
                if (m.heat > 0f) r = Math.max(r, radius(w.heatRegion));
                if (!w.parts.isEmpty()) r = Math.max(r, u.hitSize);
                if (r > 0f) extent = Math.max(extent, Mathf.len(w.x, w.y) + r + Math.abs(w.recoil));
            }
            if (extent > 0f) collect(u.x, u.y - drop(u), extent + 4f, water, ice);
        }
        if (visible.isEmpty()) return false;
        // Effects are already in the native group, including delayed bursts.
        // Keep their real age, facing and random seed. Never call Weapon.draw,
        // shoot(), Effect.at or untrusted draw callbacks during this pass.
        for (int i = 0; i < Groups.effect.size(); i++) {
            var e = Groups.effect.index(i);
            if (e.data instanceof Unit u && visible.contains(u.id) && muzzle(e.effect)
                && collect(e.x, e.y - drop(u), 40f, water, ice)) flashes.add(e);
        }
        if (tiles.isEmpty()) return false;

        // Snap to world pixels, limit the offscreen texture to one 2048² page.
        int minX = right, minY = top, maxX = left, maxY = bottom;
        var it = tiles.iterator();
        while (it.hasNext) {
            int pos = it.next(), x = Point2.x(pos), y = Point2.y(pos);
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
        }
        x0 = (minX - 0.5f) * tilesize;
        y0 = (minY - 0.5f) * tilesize;
        int cols = maxX - minX + 1, rows = maxY - minY + 1;
        float pitch = Math.min(32f, 2048f / Math.max(cols, rows));
        int w = Math.min(2048, Mathf.ceil(cols * pitch / 128f) * 128);
        int h = Math.min(2048, Mathf.ceil(rows * pitch / 128f) * 128);
        if (buffer == null || w > buffer.getWidth() || h > buffer.getHeight()) {
            if (buffer != null) {
                w = Math.max(w, buffer.getWidth());
                h = Math.max(h, buffer.getHeight());
                buffer.dispose();
                buffer = null;
            }
            try {
                buffer = new FrameBuffer(w, h);
                buffer.getTexture().setFilter(TextureFilter.linear);
            } catch (RuntimeException ex) {
                unavailable = true;
                Log.warn("[detuned-string] Using hull-only mirrors: @", ex.getMessage());
                return false;
            }
        }
        width = buffer.getWidth() * tilesize / pitch;
        height = buffer.getHeight() * tilesize / pitch;
        render(units);
        flashes.clear();
        flash.data = null;
        flash.color = null;
        return true;
    }

    private void render(Seq<Unit> units) {
        Draw.flush();
        saved.set(Draw.proj());
        float z = Draw.z(), stroke = Lines.getStroke(), xs = Draw.xscl, ys = Draw.yscl;
        Blending blend = Draw.getBlend();
        buffer.begin(Color.clear);
        try {
            Draw.proj(x0, y0, width, height);
            Draw.reset();
            Draw.blend();
            for (Unit u : units) if (visible.contains(u.id)) {
                float y = u.y - drop(u);
                for (WeaponMount m : u.mounts) weapon(u, m, y);
            }
            for (var e : flashes) {
                flash.set(e.id, e.color, e.time, e.lifetime, e.rotation, e.x, e.y - drop((Unit)e.data), e.data);
                e.effect.render(flash);
                Draw.reset();
            }
            // Sorted SpriteBatch does not flush on blend changes inside a
            // draw callback. Finish the atlas batch before punching out hulls.
            Draw.flush();
            Draw.blend(erase);
            for (Unit u : units) {
                float y = u.y - drop(u);
                Draw.rect(u.type.region, u.x, y, u.rotation - 90f);
                if (u.type.flying && !u.type.naval && u.type.drawCell && !(u instanceof Crawlc) && found(u.type.cellRegion)) {
                    Draw.rect(u.type.cellRegion, u.x, y, u.rotation - 90f);
                }
            }
            Draw.flush();
        } finally {
            Draw.reset();
            Draw.scl(xs, ys);
            Draw.z(z);
            Lines.stroke(stroke);
            Draw.blend(blend);
            blend.apply();
            Draw.proj(saved);
            buffer.end();
        }
    }

    private void weapon(Unit u, WeaponMount m, float y) {
        var w = m.weapon;
        float a = u.rotation - 90f, b = a + (w.rotate ? m.rotation : w.baseRotation);
        float recoil = Mathf.pow(m.recoil, w.recoilPow) * w.recoil;
        float wx = u.x + Angles.trnsx(a, w.x, w.y) + Angles.trnsx(b, 0f, -recoil);
        float wy = y + Angles.trnsy(a, w.x, w.y) + Angles.trnsy(b, 0f, -recoil);
        float sign = w.flipSprite ? -1f : 1f;
        if (found(w.outlineRegion)) {
            Draw.xscl = sign;
            Draw.rect(w.outlineRegion, wx, wy, b);
            Draw.xscl = 1f;
        }
        if (!w.parts.isEmpty()) {
            params.set(m.warmup, w.reload > 0 ? m.reload / w.reload : 0f, m.smoothReload, m.heat, m.recoil, m.charge, wx, wy, b + 90f);
            params.sideMultiplier = (int)sign;
            parts(m, true);
        }
        Draw.xscl = sign;
        if (found(w.region)) Draw.rect(w.region, wx, wy, b);
        if (found(w.cellRegion)) {
            Draw.color(u.type.cellColor(u));
            Draw.rect(w.cellRegion, wx, wy, b);
            Draw.color();
        }
        if (m.heat > 0f && found(w.heatRegion)) {
            Draw.color(w.heatColor, m.heat);
            Draw.flush();
            Draw.blend(Blending.additive);
            Draw.rect(w.heatRegion, wx, wy, b);
            Draw.flush();
            Draw.blend();
            Draw.color();
        }
        Draw.xscl = 1f;
        if (!w.parts.isEmpty()) parts(m, false);
    }

    private void parts(WeaponMount m, boolean under) {
        for (var part : m.weapon.parts) if (part.under == under && visual(part)) {
            int i = part.recoilIndex;
            params.setRecoil(i >= 0 && m.recoils != null && i < m.recoils.length ? m.recoils[i] : m.recoil);
            part.draw(params);
        }
    }

    // Exclude spawners, lights and arbitrary mod callbacks, including child parts.
    private static boolean visual(DrawPart part) {
        if (part.getClass() == ShapePart.class) return true;
        if (part.getClass() != RegionPart.class || ((RegionPart)part).heatLight) return false;
        for (var child : ((RegionPart)part).children) if (!visual(child)) return false;
        return true;
    }

    private static boolean muzzle(Effect fx) {
        return fx == Fx.shootSmall || fx == Fx.shootSmallColor || fx == Fx.shootBig || fx == Fx.shootBig2
            || fx == Fx.shootBigColor || fx == Fx.shootHeal || fx == Fx.shootHealYellow || fx == Fx.shootTitan
            || fx == Fx.shootScepterSecondary || fx == Fx.shootSmallSmoke || fx == Fx.shootBigSmoke || fx == Fx.shootBigSmoke2
            || fx == Fx.shootSmokeDisperse || fx == Fx.shootSmokeSquare || fx == Fx.shootSmokeSquareSparse
            || fx == Fx.shootSmokeSquareBig || fx == Fx.shootLiquid;
    }
}
