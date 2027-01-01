package detunedstring.graphics;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.struct.IntMap;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Time;
import detunedstring.entities.abilities.DiveAbility;
import detunedstring.type.StealthAircraftType;
import detunedstring.world.water.WaterSurface;
import mindustry.content.Fx;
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
    private final Color tint = new Color();
    private Shader wake;
    private final Rect view = new Rect();
    private final WaterProjection surface = new WaterProjection();
    private final Seq<Pulse> pulses = new Seq<>();
    private final IntMap<Track> tracks = new IntMap<>();
    private final Seq<WaterImpact> wrecks = new Seq<>();
    private Team viewer;
    private boolean reflect;
    private float now;
    private int pass;

    public WaterRenderer() {
        Events.on(EventType.ClientLoadEvent.class, e -> {
            try {
                wake = new Shader(tree.get("shaders/detuned-string-water.vert"), tree.get("shaders/detuned-string-water.frag"));
                Log.info("[detuned-string] Ship wake shader ready.");
            } catch (RuntimeException ex) {
                Log.warn("[detuned-string] Using simple wakes: @", ex.getMessage());
            }
            ui.settings.addCategory(Core.bundle.get("ui.detuned-string-lighting"), Icon.image,
                table -> table.checkPref(setting, true));
        });
        Events.on(EventType.UnitDestroyEvent.class, e -> impact(e.unit));
        Events.on(EventType.ResetEvent.class, e -> clear());
        Events.on(EventType.WorldLoadEvent.class, e -> clear());
        Events.on(EventType.DisposeEvent.class, e -> {
            clear();
            if (wake != null) wake.dispose();
        });
        Events.run(EventType.Trigger.afterGameUpdate, () -> now += Time.delta);
        Events.run(EventType.Trigger.draw, this::draw);
    }

    private void clear() {
        tracks.clear();
        wrecks.clear();
        pulses.clear();
        viewer = null;
        now = 0f;
    }

    private void impact(Unit u) {
        if (player == null || !WaterSurface.impact(u) || (!DiveAbility.submerged(u) && u.inFogTo(player.team()))
            || !Core.camera.bounds(view).grow(u.hitSize * 3f).contains(u.x, u.y)) return;
        if (state.rules.fog && !fogControl.isVisible(player.team(), u.x, u.y)) return;
        Track tail = tracks.get(u.id);
        if (tail != null && !tail.dived) {
            tail.lost = now;
            tail.bowX = u.x;
            tail.bowY = u.y;
            tail.heading = u.rotation;
        } else tracks.remove(u.id);
        if (wrecks.size >= 128) wrecks.remove(0);
        WaterImpact wreck = new WaterImpact(u, now);
        wrecks.add(wreck);
        pulse(wreck, 1f);
    }

    private void pulse(WaterImpact wreck, float strength) {
        if (!Fx.ripple.shouldCreate()) return;
        float x = wreck.sinkX(now), y = wreck.sinkY(now);
        if (!WaterSurface.water(world.tileWorld(x, y)) ||
            (state.rules.fog && !fogControl.isVisible(player.team(), x, y))) return;
        surface.view(player.team());
        if (pulses.size >= 12) pulses.remove(0);
        pulses.add(new Pulse(x, y, wreck.size, strength));
    }

    private final class Pulse {
        final WaterRipple ripple;
        final float start = now, life, x, y;
        int steps;

        Pulse(float x, float y, float size, float strength) {
            this.x = x;
            this.y = y;
            life = Mathf.clamp(45f + size, 50f, 90f);
            ripple = new WaterRipple(x, y, size, surface);
            ripple.disturb(x, y, strength);
        }

        boolean draw() {
            float age = now - start;
            if (age >= life || !Fx.ripple.shouldCreate() || !view.contains(x, y) || !surface.visible(x, y)) return false;
            while (steps + 1 <= age) {
                ripple.step();
                steps++;
            }
            ripple.draw(0.84f * Mathf.clamp((life - age) / (life * 0.42f)));
            return true;
        }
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
        Draw.z(Layer.debris + 0.2f);
        var it = tracks.entries();
        while (it.hasNext()) {
            var t = it.next().value;
            if (t.lost >= 0f) {
                if (now - t.lost > 66f || !view.contains(t.bowX, t.bowY) || !surface.visible(t.bowX, t.bowY)) it.remove();
                continue;
            }
            if (t.seen != pass || t.unit != Groups.unit.getByID(t.unit.id)) it.remove();
            else if (t.dived || wake == null) t.draw();
            else t.breakFoam();
        }
        if (wake != null && tracks.size > 0) Draw.draw(Layer.debris - 0.65f, this::drawWakes);
        Draw.z(Layer.debris - 0.4f);
        for (int i = wrecks.size - 1; i >= 0; i--) {
            WaterImpact w = wrecks.get(i);
            if (now - w.start >= w.life || !surface.visible(w.x, w.y)) wrecks.remove(i);
            else {
                if (!w.displaced && now - w.start >= w.life * 0.69f) {
                    w.displaced = true;
                    if (view.contains(w.x, w.y)) pulse(w, 0.68f);
                }
                if (view.contains(w.x, w.y)) w.draw(surface, now);
            }
        }
        Draw.z(Layer.debris - 0.54f);
        for (int i = pulses.size - 1; i >= 0; i--) {
            if (!pulses.get(i).draw()) pulses.remove(i);
        }
        Lines.stroke(stroke);
        Draw.reset();
        Draw.z(z);
    }

    private void drawWakes() {
        Draw.shader(wake);
        try {
            for (var t : tracks.values()) {
                if (!t.dived && (t.seen == pass || t.lost >= 0f)) t.breakers();
            }
        } finally {
            Draw.reset();
            Draw.shader();
        }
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
            if (track == null || track.lost >= 0f || track.unit != u || track.dived != dived) {
                tracks.put(u.id, track = new Track(u, dived));
            }
            // The stock centred footstep rings overlap at sailing speed. Leave
            // WaterMove's native trails and any custom walk sounds/effects alone.
            if (!u.type.emitWalkSound && u.floorOn().walkEffect == Fx.ripple && !state.isPaused()) u.splashTimer = 0f;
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
        Draw.color(Color.white, u.isFlying() ? 0.42f : 0.34f);
        var tile = world.tileWorld(u.x + UnitType.shadowTX * e, u.y + UnitType.shadowTY * e);
        if (WaterSurface.water(tile)) {
            Draw.mixcol(tint.set(WaterProjection.color(tile)).mul(0.78f), u.isFlying() ? 0.28f : 0.48f);
        }
        surface.draw(r, u.x + UnitType.shadowTX * e, u.y + UnitType.shadowTY * e, w, h, rot, true);
        Draw.reset();
    }

    /** Sample in world space. Old samples stay behind when a ship turns or stops. */
    private final class Track {
        static final int count = 32;
        final Unit unit;
        final boolean dived;
        final float length, halfBeam;
        final float[] xs = new float[count], ys = new float[count], headings = new float[count],
            turns = new float[count], strengths = new float[count], births = new float[count];
        int cursor, seen;
        float last, angle, moving, bank;
        float foamX, foamY, foamStart = -60f;
        float lost = -1f, bowX, bowY, heading;
        int samples;

        Track(Unit unit, boolean dived) {
            this.unit = unit;
            this.dived = dived;
            TextureRegion hull = unit.type.fullIcon;
            length = hull == null ? unit.hitSize : Mathf.clamp(hull.height * hull.scl(), unit.hitSize, unit.hitSize * 2.35f);
            halfBeam = hull == null ? unit.hitSize * 0.5f : Mathf.clamp(hull.width * hull.scl() * 0.5f, unit.hitSize * 0.29f, unit.hitSize * 0.72f);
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
            moving = Mathf.lerp(moving, speed, speed > moving ? 0.62f : 0.17f);
            bank = Mathf.lerp(bank, turn / 24f, 0.48f);
            if (speed < 0.06f) return;
            if (!dived && speed > 0.55f && Math.abs(bank) > 0.055f && now - foamStart >= 32f) {
                // A small stock ripple breaks away on the outside of the turn.
                float side = Mathf.sign(bank) * halfBeam;
                foamX = unit.x + Mathf.sinDeg(angle) * side;
                foamY = unit.y - Mathf.cosDeg(angle) * side;
                foamStart = now;
            }
            if (now - births[cursor] > 10f) samples = 0;
            samples = Math.min(samples + 1, count);
            cursor = (cursor + 1) % count;
            float stern = dived ? unit.hitSize * 0.54f : length * 0.10f;
            xs[cursor] = unit.x - Mathf.cosDeg(angle) * stern;
            ys[cursor] = unit.y - Mathf.sinDeg(angle) * stern;
            headings[cursor] = angle;
            turns[cursor] = turn / 24f;
            strengths[cursor] = speed;
            births[cursor] = now;
        }

        void breakFoam() {
            float age = now - foamStart;
            float scale = Mathf.clamp(halfBeam / 21f, 0.38f, 0.82f);
            if (age >= 30f * scale || !Fx.ripple.shouldCreate() || !surface.clear(foamX, foamY, 6f * scale + 1f)) return;
            tint.set(WaterProjection.color(world.tileWorld(foamX, foamY))).a(0.54f);
            float z = Draw.z();
            Fx.ripple.render(unit.id, tint, age, 30f * scale, scale, foamX, foamY, null);
            Draw.z(z);
        }

        // A swept ribbon follows old stern positions. Hold the bow to the current
        // heading and let the outside wake fan out through the turn.
        void breakers() {
            if (samples == 0 || moving < 0.035f) return;
            float fade = lost < 0f ? 1f : Mathf.clamp(1f - (now - lost) / 66f);
            float rot = lost < 0f ? unit.rotation : heading;
            float px = lost < 0f ? unit.x : bowX, py = lost < 0f ? unit.y : bowY;
            float c = Mathf.cosDeg(rot), s = Mathf.sinDeg(rot);
            float x = px - c * length * 0.10f, y = py - s * length * 0.10f;
            float ax = x, ay = y, end = 0.60f;
            int span = 0;
            for (; span < samples; span++) {
                int i = (cursor - span + count) % count;
                float d = Mathf.dst(ax, ay, xs[i], ys[i]);
                if (d > Math.max(12f, length * 0.62f) || end > 4.4f || now - births[i] > 124f) break;
                end += d / length;
                ax = xs[i];
                ay = ys[i];
            }
            Draw.color(Mathf.sqrt(moving) * fade, 0.5f + bank * 0.5f, Mathf.clamp(end / 8f), 1f);
            surface.strip(px + c * length * 0.65f, py + s * length * 0.65f, -s, c, -0.15f,
                x, y, -s, c, 0.60f, halfBeam);
            float aft = 0.60f;
            for (int k = 0; k < span; k++) {
                int i = (cursor - k + count) % count;
                float d = Mathf.dst(x, y, xs[i], ys[i]);
                if (d < 0.1f) continue;
                float nc = Mathf.cosDeg(headings[i]), ns = Mathf.sinDeg(headings[i]);
                surface.strip(x, y, -s, c, aft, xs[i], ys[i], -ns, nc, aft + d / length, halfBeam);
                aft += d / length;
                c = nc;
                s = ns;
                x = xs[i];
                y = ys[i];
            }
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
                        tint.set(WaterProjection.color(world.tileWorld(x, y))).mul(1.6f);
                        Draw.color(tint, fade * bank * (dived ? 0.25f : 0.78f));
                        Lines.stroke(width * (dived ? 0.66f : 1f));
                        Lines.line(x, y, px, py);
                        if (!dived && k % 3 != 0) {
                            Draw.color(tint, fade * 0.5f);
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
}
