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
import arc.struct.IntFloatMap;
import arc.struct.IntSeq;
import arc.struct.IntSet;
import arc.struct.Seq;
import arc.util.Log;
import mindustry.core.World;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.entities.bullet.LaserBoltBulletType;
import mindustry.entities.part.DrawPart;
import mindustry.entities.part.RegionPart;
import mindustry.entities.part.ShapePart;
import mindustry.entities.units.WeaponMount;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Bullet;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.world.Tile;

import static mindustry.Vars.*;

/** One premultiplied weapon and projectile layer for the visible water and ice. The hull
 * cuts it out at full opacity before either reflection is faded or refracted. */
final class WaterArmament {
    private static final Blending erase = new Blending(Gl.zero, Gl.oneMinusSrcAlpha);
    private final DrawPart.PartParams params = new DrawPart.PartParams();
    private final WaterUnderside underside;
    private final Color mix = new Color();
    private final Mat saved = new Mat();
    private final Rect view = new Rect();
    private final Seq<Unit> armed = new Seq<>();
    private final Seq<Unit> propelled = new Seq<>();
    private final Seq<Bullet> rounds = new Seq<>();
    private final IntFloatMap bulletDrops = new IntFloatMap();
    private final IntSet liveBullets = new IntSet();
    private final IntSeq staleBullets = new IntSeq();
    private TextureRegion circle;
    final IntSet tiles = new IntSet();
    private boolean unavailable;
    private int left, right, bottom, top;
    FrameBuffer buffer;
    float x0, y0, width, height;

    WaterArmament(WaterUnderside underside) {
        this.underside = underside;
    }

    void clear() {
        if (buffer != null) buffer.dispose();
        buffer = null;
        armed.clear();
        propelled.clear();
        rounds.clear();
        bulletDrops.clear();
        liveBullets.clear();
        staleBullets.clear();
        tiles.clear();
    }

    private static float defaultDrop(BasicBulletType type) {
        float w = type instanceof LaserBoltBulletType bolt ? bolt.width : type.width;
        return Mathf.clamp(w * 0.6f, 1.5f, 4f);
    }

    private float launchDrop(Bullet b, BasicBulletType t) {
        float drop0 = bulletDrops.get(b.id, -1f);
        if (drop0 >= 0f) return drop0;
        if (b.owner instanceof Unit shooter && shooter.type != null) {
            drop0 = Math.max(0f, WaterUnderside.drop(shooter));
        } else if (b.owner instanceof Building bld && bld.block != null) {
            drop0 = Mathf.clamp(Math.max(defaultDrop(t), bld.block.size * 1.4f), 1.5f, 5.5f);
        } else {
            drop0 = defaultDrop(t);
        }
        bulletDrops.put(b.id, drop0);
        return drop0;
    }

    private float drop(Bullet b, BasicBulletType t) {
        float drop0 = launchDrop(b, t);
        // Pure anti-air shots stay at the shooter's reflection offset; ground-capable
        // shots (including dual air+ground) converge onto the projectile over lifetime.
        if (t.collidesAir && !t.collidesGround) return drop0;
        return b.lifetime > 0f ? drop0 * Mathf.clamp(b.fout()) : 0f;
    }

    private void pruneBulletDrops() {
        if (bulletDrops.isEmpty()) return;
        if (Groups.bullet.isEmpty()) {
            bulletDrops.clear();
            return;
        }
        if (bulletDrops.size <= Math.max(128, Groups.bullet.size() * 2)) return;
        liveBullets.clear();
        Groups.bullet.each(b -> liveBullets.add(b.id));
        staleBullets.clear();
        var keys = bulletDrops.keys();
        while (keys.hasNext) {
            int id = keys.next();
            if (!liveBullets.contains(id)) staleBullets.add(id);
        }
        for (int i = 0; i < staleBullets.size; i++) {
            bulletDrops.remove(staleBullets.get(i), 0f);
        }
        liveBullets.clear();
        staleBullets.clear();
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

    boolean begin(Seq<Unit> units, boolean water, boolean ice, Team viewer) {
        if (unavailable) return false;
        Core.camera.bounds(view);
        left = Math.max(0, World.toTile(view.x) - 1);
        bottom = Math.max(0, World.toTile(view.y) - 1);
        right = Math.min(world.width() - 1, World.toTile(view.x + view.width) + 1);
        top = Math.min(world.height() - 1, World.toTile(view.y + view.height) + 1);
        armed.clear();
        propelled.clear();
        rounds.clear();
        tiles.clear();
        for (Unit u : units) {
            if (u.dead || underside.body(u.type) == null) continue;
            float drop = WaterUnderside.drop(u);
            if (!u.type.engines.isEmpty()) {
                boolean stock = u.isFlying() || u.type.shadowElevation > 0f;
                float alpha = stock ? u.shadowAlpha : 1f;
                float scale = u.type.useEngineElevation ? u.elevation : 1f;
                if (alpha > 0f && scale > 0.0001f) {
                    float ext = 0f;
                    for (var e : u.type.engines) {
                        ext = Math.max(ext, Mathf.len(e.x, e.y) + e.radius * 1.35f * scale);
                    }
                    if (ext > 0f && collect(u.x, u.y - drop, ext + 4f, water, ice)) propelled.add(u);
                }
            }
            if (u.mounts.length == 0) continue;
            boolean skipTop = WaterUnderside.aircraft(u.type) && underside.dedicated(u.type);
            float extent = 0f;
            for (WeaponMount m : u.mounts) {
                var w = m.weapon;
                if (skipTop && w.top) continue;
                float r = Math.max(radius(w.region), Math.max(radius(w.outlineRegion), radius(w.cellRegion)));
                if (!w.parts.isEmpty()) r = Math.max(r, u.hitSize);
                if (r > 0f) extent = Math.max(extent, Mathf.len(w.x, w.y) + r + Math.abs(w.recoil));
            }
            if (extent > 0f && collect(u.x, u.y - drop, extent + 4f, water, ice)) armed.add(u);
        }
        // A shot can cross the camera after the shooter has left the screen.
        // Use the live spatial index, never replay a shoot effect or draw callback.
        if (Core.settings.getBool(WaterSettings.bulletReflections, true) && !Groups.bullet.isEmpty()) {
            view.grow(32f);
            view.height += 48f;
            Groups.bullet.intersect(view.x, view.y, view.width, view.height, b -> {
                if (!(b.type instanceof BasicBulletType t) || t.underwater || !b.isAdded() || b.absorbed
                    || b.inFogTo(viewer) || (state.rules.fog && !fogControl.isVisible(viewer, b.x, b.y))) return;
                if (!(t instanceof LaserBoltBulletType) && !found(t.frontRegion) && !found(t.backRegion)) return;
                float bw = t instanceof LaserBoltBulletType bolt ? Math.max(t.width, bolt.width) : t.width;
                float bh = t instanceof LaserBoltBulletType bolt ? Math.max(t.height, bolt.height) : t.height;
                float radius = Mathf.len(bw, bh) * 0.5f + 4f;
                if (collect(b.x, b.y - drop(b, t), radius, water, ice)) rounds.add(b);
            });
        }
        pruneBulletDrops();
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
                clear();
                unavailable = true;
                Log.warn("[detuned-string] Using hull-only mirrors: @", ex.getMessage());
                return false;
            }
        }
        width = buffer.getWidth() * tilesize / pitch;
        height = buffer.getHeight() * tilesize / pitch;
        render(units);
        armed.clear();
        propelled.clear();
        rounds.clear();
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
            if (circle == null) circle = Core.atlas.find("circle");
            if (found(circle)) {
                for (Unit u : propelled) exhaust(u, u.y - WaterUnderside.drop(u));
            }
            for (Unit u : armed) {
                float y = u.y - WaterUnderside.drop(u);
                boolean skipTop = WaterUnderside.aircraft(u.type) && underside.dedicated(u.type);
                for (WeaponMount m : u.mounts) if (!skipTop || !m.weapon.top) weapon(u, m, y);
            }
            for (Bullet b : rounds) projectile(b, (BasicBulletType)b.type);
            // Sorted SpriteBatch does not flush on blend changes inside a
            // draw callback. Finish the atlas batch before punching out hulls.
            Draw.flush();
            Draw.blend(erase);
            for (Unit u : units) {
                var body = underside.body(u.type);
                if (body == null) continue;
                float y = u.y - WaterUnderside.drop(u);
                Draw.rect(body, u.x, y, u.rotation - 90f);
                if (underside.layered(u.type)) {
                    var cell = underside.cell(u);
                    if (cell != null) Draw.rect(cell, u.x, y, u.rotation - 90f);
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

    private void exhaust(Unit u, float y) {
        var type = u.type;
        boolean stock = u.isFlying() || type.shadowElevation > 0f;
        float alpha = stock ? u.shadowAlpha : 1f;
        float scale = type.useEngineElevation ? u.elevation : 1f;
        if (alpha <= 0f || scale <= 0.0001f) return;
        float angle = u.rotation - 90f, c = Mathf.cosDeg(angle), s = Mathf.sinDeg(angle);
        Color outer = type.engineColor == null ? u.team.color : type.engineColor;
        for (var e : type.engines) {
            float radius = (e.radius + Mathf.absin(arc.util.Time.time, 2f, e.radius / 4f)) * scale;
            if (radius < 0.02f) continue;
            float px = u.x + c * e.x - s * e.y, py = y + s * e.x + c * e.y;
            Color col = e.color == null ? outer : e.color;
            if (col != null && col.a > 0f) {
                Draw.color(col, col.a * alpha);
                Draw.rect(circle, px, py, radius * 2f, radius * 2f);
            }
            if (type.engineColorInner != null && type.engineColorInner.a > 0f) {
                float ix = px - Mathf.cosDeg(angle + e.rotation) * radius / 4f;
                float iy = py - Mathf.sinDeg(angle + e.rotation) * radius / 4f;
                Draw.color(type.engineColorInner, type.engineColorInner.a * alpha);
                Draw.rect(circle, ix, iy, radius, radius);
            }
        }
        Draw.reset();
    }

    // Only the two sprite layers and bolt core. No trails, lights or muzzle flashes.
    private void projectile(Bullet b, BasicBulletType t) {
        float y = b.y - drop(b, t);
        float remaining = t.shrinkInterp.apply(b.fout());
        float w = t.width * Mathf.lerp(1f, remaining, t.shrinkX);
        float h = t.height * Mathf.lerp(1f, remaining, t.shrinkY);
        float angle = b.rotation() - 90f + t.rotationOffset;
        if (t.spin != 0f) angle += Mathf.randomSeed(b.id, 360f) + b.time * t.spin;
        mix.set(t.mixColorFrom).lerp(t.mixColorTo, b.fin());
        Draw.mixcol(mix, mix.a);
        if (found(t.backRegion)) {
            Draw.color(t.backColor);
            Draw.rect(t.backRegion, b.x, y, w, h, angle);
        }
        if (found(t.frontRegion)) {
            Draw.color(t.frontColor);
            Draw.rect(t.frontRegion, b.x, y, w, h, angle);
        }
        Draw.reset();
        if (t instanceof LaserBoltBulletType bolt) {
            Draw.color(t.backColor);
            Lines.stroke(bolt.width);
            Lines.lineAngleCenter(b.x, y, b.rotation(), bolt.height);
            Draw.color(t.frontColor);
            Lines.lineAngleCenter(b.x, y, b.rotation(), bolt.height * 0.5f);
            Draw.reset();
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
            params.set(m.warmup, w.reload > 0 ? m.reload / w.reload : 0f, m.smoothReload, 0f, m.recoil, m.charge, wx, wy, b + 90f);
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
}
