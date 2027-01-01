package detunedstring.graphics;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.math.Interp;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.struct.IntMap;
import arc.struct.Seq;
import arc.util.Time;
import detunedstring.entities.abilities.DiveAbility;
import detunedstring.type.StealthAircraftType;
import detunedstring.world.water.WaterSurface;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.type.UnitType;

import static mindustry.Vars.*;

/** Client-only water pass. No simulation entities, effect IDs or private render targets. */
public final class WaterRenderer {
    private static final String setting = "detuned-string-reflections";
    private static final Color foam = Color.valueOf("b2edff"), deep = Color.valueOf("255379"),
        keel = Color.valueOf("526984");
    private final Rect view = new Rect();
    private final WaterProjection surface = new WaterProjection();
    private final WaterLight light = new WaterLight(surface);
    private final IntMap<Track> tracks = new IntMap<>();
    private final Seq<Wreck> wrecks = new Seq<>(false);
    private Team viewer;
    private boolean reflect;
    private float now;
    private int pass;

    public WaterRenderer() {
        Events.on(EventType.ClientLoadEvent.class, e -> {
            light.load();
            ui.settings.addCategory(Core.bundle.get("ui.detuned-string-lighting"), Icon.image,
                table -> table.checkPref(setting, true));
        });
        Events.on(EventType.UnitDestroyEvent.class, e -> impact(e.unit));
        Events.on(EventType.ResetEvent.class, e -> clear());
        Events.on(EventType.WorldLoadEvent.class, e -> clear());
        Events.on(EventType.DisposeEvent.class, e -> {
            clear();
            light.dispose();
        });
        Events.run(EventType.Trigger.afterGameUpdate, () -> now += Time.delta);
        Events.run(EventType.Trigger.draw, this::draw);
    }

    private void clear() {
        tracks.clear();
        wrecks.clear();
        viewer = null;
        now = 0f;
    }

    private void impact(Unit u) {
        if (player == null || !WaterSurface.impact(u) || (!DiveAbility.submerged(u) && u.inFogTo(player.team()))
            || !Core.camera.bounds(view).grow(u.hitSize * 3f).contains(u.x, u.y)) return;
        if (state.rules.fog && !fogControl.isVisible(player.team(), u.x, u.y)) return;
        tracks.remove(u.id);
        if (wrecks.size >= 128) wrecks.remove(0);
        wrecks.add(new Wreck(u, now));
    }

    private void draw() {
        if (player == null || !state.isGame()) return;
        if (viewer != null && viewer != player.team()) clear();
        viewer = player.team();
        pass++;
        surface.view(viewer);
        Core.camera.bounds(view).grow(96f);
        reflect = Core.settings.getBool(setting, true);
        float z = Draw.z(), stroke = Lines.getStroke();
        Draw.z(Layer.debris - 1.2f);
        if (reflect) {
            indexer.allBuildings(Core.camera.position.x, Core.camera.position.y,
                Mathf.dst(view.width, view.height) / 2f, this::building);
        }
        Groups.unit.intersect(view.x, view.y, view.width, view.height, this::unit);
        if (reflect) light.draw(Layer.debris - 1f, now);
        Draw.z(Layer.debris + 0.2f);
        var it = tracks.entries();
        while (it.hasNext()) {
            var t = it.next().value;
            if (t.seen != pass || t.unit != Groups.unit.getByID(t.unit.id)) it.remove();
            else t.draw();
        }
        Draw.z(Layer.debris - 0.4f);
        for (int i = wrecks.size - 1; i >= 0; i--) {
            Wreck w = wrecks.get(i);
            if (now - w.start >= w.life || !surface.visible(w.x, w.y)) wrecks.remove(i);
            else if (view.contains(w.x, w.y)) w.draw();
        }
        Lines.stroke(stroke);
        Draw.reset();
        Draw.z(z);
    }

    private void building(Building b) {
        if (!view.contains(b.x, b.y) || !b.isValid() || b.inFogTo(viewer)
            || !surface.visible(b.x, b.y) || b.block.privileged) return;
        int size = b.block.size;
        float x = b.x - size * tilesize / 2f, y = b.y - size * tilesize / 2f;
        float height = 0.19f + size * 0.26f;
        // Only the two sides facing the vanilla shadow direction can touch their reflection.
        for (int face = 0; face < 2; face++) {
            int start = -1;
            for (int i = 0; i <= size; i++) {
                float along = (i + 0.5f) * tilesize;
                if (i < size && surface.waterAt(x + (face == 0 ? along : -tilesize / 2f),
                    y + (face == 0 ? -tilesize / 2f : along))) {
                    if (start < 0) start = i;
                } else if (start >= 0) {
                    float span = (i - start) * tilesize;
                    if (face == 0) surface.facade(x + start * tilesize, y, span, 0, height);
                    else surface.facade(x, y + start * tilesize, 0, span, height);
                    start = -1;
                }
            }
        }
    }


    private void unit(Unit u) {
        if (!u.isValid() || u.isMissile() || !u.type.drawBody || !surface.visible(u.x, u.y)) return;
        boolean dived = DiveAbility.submerged(u);
        if (!dived && u.inFogTo(viewer)) return;
        if (u.type.naval && WaterSurface.water(u.tileOn())) {
            Track track = tracks.get(u.id);
            if (track == null || track.unit != u || track.dived != dived) {
                tracks.put(u.id, track = new Track(u, dived));
            }
            track.sample();
        }
        if (!reflect || dived || u.inFogTo(viewer)
            || (u.type instanceof StealthAircraftType air && air.concealed(u, viewer))) return;
        TextureRegion r = u.type.fullIcon;
        if (r == null || !r.found()) return;
        float w = r.width * r.scl(), h = r.height * r.scl(), rot = u.rotation - 90f;
        // Looking up at the underside retains the heading in the water plane. Use the
        // vanilla projected height for aircraft and a short freeboard for surface units.
        float e = u.isFlying() ? Mathf.clamp(u.elevation, u.type.shadowElevation, 1f) * u.type.shadowElevationScl
            : 0.16f + u.hitSize * (u.type.naval ? 0.019f : 0.032f);
        Draw.color(foam, u.isFlying() ? 0.54f : 0.47f);
        Draw.mixcol(deep, u.isFlying() ? 0.28f : 0.48f);
        surface.draw(r, u.x + UnitType.shadowTX * e, u.y + UnitType.shadowTY * e, w, h, rot, true);
        Draw.reset();
    }

    /** Sample in world space. Old samples stay behind when a ship turns or stops. */
    private final class Track {
        static final int count = 14;
        final Unit unit;
        final boolean dived;
        final float[] xs = new float[count], ys = new float[count], headings = new float[count],
            turns = new float[count], strengths = new float[count], births = new float[count];
        int cursor, seen;
        float last, angle;

        Track(Unit unit, boolean dived) {
            this.unit = unit;
            this.dived = dived;
            last = now - 4f;
            angle = unit.rotation;
        }

        void sample() {
            seen = pass;
            if (state.isPaused() || now - last < 4f) return;
            float speed = Mathf.clamp(unit.vel.len() / Math.max(0.1f, unit.type.speed));
            float turn = Mathf.clamp(Mathf.mod(unit.rotation - angle + 180f, 360f) - 180f, -24f, 24f);
            angle = unit.rotation;
            last = now;
            if (speed < 0.06f) return;
            cursor = (cursor + 1) % count;
            float stern = unit.hitSize * 0.54f;
            xs[cursor] = unit.x - Mathf.cosDeg(angle) * stern;
            ys[cursor] = unit.y - Mathf.sinDeg(angle) * stern;
            headings[cursor] = angle;
            turns[cursor] = turn / 24f;
            strengths[cursor] = speed;
            births[cursor] = now;
        }

        void draw() {
            float size = unit.hitSize;
            for (int side : Mathf.signs) {
                float px = 0, py = 0, previous = Float.MAX_VALUE;
                for (int k = 0; k < count; k++) {
                    int i = (cursor - k + count) % count;
                    float age = (now - births[i]) / 55f;
                    if (strengths[i] == 0 || age >= 1f) break;
                    float speed = strengths[i], fade = (1f - age) * Mathf.sqrt(speed);
                    float cos = Mathf.cosDeg(headings[i]), sin = Mathf.sinDeg(headings[i]);
                    float bank = 1f + turns[i] * side * 0.48f;
                    float spread = side * (0.21f * size + age * (3f + size * 0.62f) * bank);
                    float x = xs[i] - sin * spread, y = ys[i] + cos * spread;
                    if (previous - births[i] < 8 && Mathf.within(x, y, px, py, 10f)
                        && surface.waterAt(x, y) && surface.waterAt(px, py)
                        && surface.waterAt((x + px) / 2f, (y + py) / 2f)) {
                        float width = (0.46f + size * 0.026f) * (1f - age * 0.66f);
                        Draw.color(foam, fade * bank * (dived ? 0.23f : 0.78f));
                        Lines.stroke(width * (dived ? 0.66f : 1f));
                        Lines.line(x, y, px, py);
                        if (!dived && k % 3 != 0) {
                            Draw.color(Color.white, fade * 0.5f);
                            Lines.stroke(width * 0.43f);
                            Lines.line(x + sin * side * width * 1.7f, y - cos * side * width * 1.7f,
                                px + sin * side * width, py - cos * side * width);
                        }
                    }
                    px = x;
                    py = y;
                    previous = births[i];
                }
            }
            Draw.reset();
        }
    }

    /** Only immutable appearance and impact coordinates survive the destroy event. */
    private final class Wreck {
        final TextureRegion hull;
        final float x, y, heading, size, start, life, side;
        final boolean aircraft;

        Wreck(Unit u, float start) {
            this.start = start;
            hull = u.type.fullIcon;
            x = u.x;
            y = u.y;
            heading = u.rotation;
            size = u.hitSize;
            aircraft = !u.type.naval;
            life = aircraft ? 122f : 210f + Math.min(170f, size * 3.5f);
            side = (u.id & 1) == 0 ? 1f : -1f;
        }

        void draw() {
            float age = now - start, f = age / life;
            float roll = aircraft ? 0f : 174f * Interp.smooth.apply(Mathf.clamp((f - 0.21f) / 0.62f));
            float heel = Mathf.sinDeg(roll), face = Mathf.cosDeg(roll);
            float depth = Interp.smooth.apply(Mathf.clamp(aircraft ? (f - 0.15f) / 0.85f : (f - 0.56f) / 0.44f));
            float beam = hull.width * hull.scl(), length = hull.height * hull.scl();
            float angle = heading - 90f + side * (aircraft ? 15f : 7f) * f;
            float offset = side * beam * heel * 0.16f;
            float cx = x + Mathf.cosDeg(angle) * offset;
            float cy = y + Mathf.sinDeg(angle) * offset - depth * size * 0.2f;
            float alpha = (1f - depth) * (aircraft ? 0.82f : 1f);
            if (heel > 0.02f) {
                // The side of the hull remains visible as the deck goes edge-on.
                Draw.mixcol(keel, 0.88f);
                Draw.color(Color.white, alpha);
                surface.draw(hull, cx, cy, beam * 0.28f * heel, length, angle, false);
            }
            Draw.mixcol(deep, Mathf.clamp((face < 0 ? 0.81f : 0.1f) + depth * 0.85f));
            Draw.color(Color.white, alpha);
            surface.draw(hull, cx, cy, beam * face * (1 - depth * 0.32f),
                length * (1 - depth * (aircraft ? 0.28f : 0.55f)), angle, false);
            Draw.reset();
            ring(age, aircraft ? 56f : 92f, size * 1.28f + 9f);
            ring(age - 10f, 65f, size + 6f);
            if (!aircraft) {
                ring(age - life * 0.49f, life * 0.38f, size * 1.12f);
                ring(age - life * 0.72f, life * 0.28f, size * 0.83f);
            }
            float z = Draw.z();
            Draw.z(Layer.effect + 3f);
            spray(age, aircraft ? 1.22f : 0.92f);
            if (!aircraft) spray(age - life * 0.5f, 0.94f);
            Draw.z(z);
            Draw.reset();
        }

        void ring(float age, float duration, float radius) {
            float f = age / duration;
            if (f < 0 || f >= 1) return;
            float r = radius * (0.24f + 0.76f * (2 - f) * f);
            Draw.color(foam, 0.78f * (1 - f));
            Lines.stroke((1f - f * 0.75f) * (0.54f + size * 0.023f));
            int segments = Math.max(26, (int)(r * 1.6f));
            float px = x + r, py = y;
            for (int i = 1; i <= segments; i++) {
                float a = 360f * i / segments;
                float nx = x + Mathf.cosDeg(a) * r, ny = y + Mathf.sinDeg(a) * r * 0.82f;
                if (i % 9 != 0 && surface.waterAt(nx, ny) && surface.waterAt(px, py)) Lines.line(px, py, nx, ny);
                px = nx;
                py = ny;
            }
        }

        void spray(float age, float factor) {
            if (age < 0 || age >= 38f) return;
            for (int i = 0; i < 18 + size * 0.6f; i++) {
                float a = heading + 137.5f * i;
                float f = age / (23f + i * 7 % 16);
                if (f >= 1) continue;
                float r = (size * 0.6f + 7f) * (0.32f + f * 0.96f) * factor;
                float dx = Mathf.cosDeg(a) * r, dy = Mathf.sinDeg(a) * r * 0.72f;
                if (!surface.waterAt(x + dx, y + dy)) continue;
                float height = f * (1 - f) * (size + 26f) * factor * (0.84f + 0.15f * (i % 5));
                float radius = (i % 3 + 1) * (0.4f + size * 0.009f) * (1f - f);
                Draw.color(foam, Color.white, 1f - f);
                Draw.alpha(1f - f * f);
                float px = x + dx, py = y + dy + height;
                Fill.circle(px, py, radius);
                Lines.stroke(radius);
                Lines.line(px, py, px - dx * 0.14f, py - dy * 0.14f - height * (0.8f - f));
            }
        }
    }
}
