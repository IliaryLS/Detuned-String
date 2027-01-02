package detunedstring.graphics;

import arc.Core;
import arc.Events;
import arc.func.Boolf;
import arc.func.Boolf2;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.math.Rand;
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import arc.struct.IntMap;
import arc.struct.ObjectFloatMap;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Time;
import mindustry.content.Fx;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustry.gen.Legsc;
import mindustry.gen.Unit;
import mindustry.gen.WaterMovec;
import mindustry.graphics.Layer;
import mindustry.type.Sector;
import mindustry.type.UnitType;

import static mindustry.Vars.*;

/** Client-only water pass. Only temporary wave heights and silhouettes, no simulation entities or effect IDs. */
public final class WaterRenderer {
    private final Boolf<Unit> submerged;
    private final Boolf2<Unit, Team> concealed;
    private final Color tint = new Color();
    private final Rand drops = new Rand(0L);
    private Shader wake;
    private final Sunlight sunlight;
    private final WaterSkybox skybox = new WaterSkybox();
    private final WaterLightRays rays = new WaterLightRays();
    private final WaterLight light = new WaterLight();
    private final WaterBounce bounce;
    private WaterReflection reflection;
    private final Rect view = new Rect();
    private final WaterProjection surface = new WaterProjection();
    private final WaterContacts contacts = new WaterContacts(surface, view);
    final WaterWaves waves;
    private final WaterCrash crash = new WaterCrash();
    private WaterImpact.WreckShader wreckShader;
    private final WaterOrdnance ordnance = new WaterOrdnance();
    private final Seq<Pulse> pulses = new Seq<>(), footfalls = new Seq<>();
    private final IntMap<Track> tracks = new IntMap<>();
    private final ObjectFloatMap<UnitType> trailWidths = new ObjectFloatMap<>();
    private final Seq<WaterImpact> wrecks = new Seq<>();
    private Team viewer;
    private boolean reflect, ice;
    private float now;
    private int pass;

    public WaterRenderer() {
        this(u -> false, (u, viewer) -> false);
    }

    public WaterRenderer(Boolf<Unit> submerged, Boolf2<Unit, Team> concealed) {
        this(submerged, concealed, null);
    }

    public interface Sky {
        void sample(Sector sector, Vec2 transmission, Vec2 elevation, Vec3 tide, Vec3 frost);
    }

    public WaterRenderer(Boolf<Unit> submerged, Boolf2<Unit, Team> concealed, Sky sky) {
        this.submerged = submerged;
        this.concealed = concealed;
        sunlight = new Sunlight(sky);
        sunlight.setSkybox(skybox);
        waves = new WaterWaves(surface, contacts, sunlight, skybox);
        bounce = new WaterBounce(waves, sunlight, light);
        Events.on(EventType.ClientLoadEvent.class, e -> {
            WaterVisibility.install();
            try {
                wake = new Shader(tree.get("shaders/detuned-string-water.vert"), tree.get("shaders/detuned-string-water.frag")) {
                    @Override public void apply() {
                        setUniformi("u_mode", waves.mode);
                    }
                };
                waves.load(wake, this::drawWakes);
                Log.info("[detuned-string] Ship wake shader ready.");
            } catch (RuntimeException ex) {
                Log.warn("[detuned-string] Using simple wakes: @", ex.getMessage());
            }
            crash.load();
            try {
                wreckShader = new WaterImpact.WreckShader();
            } catch (RuntimeException ex) {
                Log.warn("[detuned-string] Using simple wreck fragments: @", ex.getMessage());
            }
            sunlight.load();
            skybox.load();
            try {
                reflection = new WaterReflection(surface, waves, sunlight, light);
            } catch (RuntimeException ex) {
                Log.warn("[detuned-string] Reflections unavailable: @", ex.getMessage());
            }
            ui.settings.addCategory(Core.bundle.get("ui.detuned-string-lighting"), Icon.image,
                table -> {
                    WaterSettings.add(table);
                    table.checkPref(WaterLightRays.setting, false);
                    table.checkPref(WaterBounce.setting, false);
                    table.checkPref(Sunlight.setting, true);
                    if (sky != null) table.checkPref(Sunlight.ambientSetting, true);
                    table.sliderPref(Sunlight.lengthSetting, 100, 50, 150, 5, value -> value + "%");
                    table.checkPref(Sunlight.solarSetting, true);
                    if (sunlight.lightingPack) table.checkPref(Sunlight.binarySetting, false);
                    table.checkPref(WaterSkybox.setting, true);
                    table.sliderPref(WaterSkybox.strengthSetting, 100, 25, 150, 5, value -> value + "%");
                    table.checkPref(WaterSkybox.backdropSetting, true);
                });
        });
        Events.on(EventType.UnitDestroyEvent.class, e -> impact(e.unit));
        Events.on(EventType.ResetEvent.class, e -> clear());
        Events.on(EventType.WorldLoadEvent.class, e -> {
            clear();
            rays.onWorldLoad();
        });
        Events.on(EventType.TilePreChangeEvent.class, e -> rays.onTilePreChange(e.tile));
        Events.on(EventType.TileChangeEvent.class, e -> rays.onTileChange(e.tile));
        Events.on(EventType.DisposeEvent.class, e -> {
            restoreTrails();
            clear();
            crash.dispose();
            if (wreckShader != null) wreckShader.dispose();
            skybox.dispose();
            sunlight.dispose();
            waves.dispose();
            if (reflection != null) reflection.dispose();
            if (wake != null) wake.dispose();
        });
        Events.run(EventType.Trigger.afterGameUpdate, () -> now += Time.delta);
        Events.run(EventType.Trigger.draw, this::draw);
        Events.run(EventType.Trigger.drawOver, this::hideTrails);
        Events.run(EventType.Trigger.postDraw, this::restoreTrails);
        Events.run(EventType.Trigger.postDraw, rays::restore);
        Events.run(EventType.Trigger.postDraw, sunlight::restoreLight);
        // Recover before the next simulation tick if another draw handler aborted the frame.
        Events.run(EventType.Trigger.update, this::restoreTrails);
    }

    // WaterMove reads trailScl for both ribbons immediately after UnitType.draw.
    // Keep the native trail history intact, including when the wake shader fails.
    private void hideTrails() {
        if (wake == null || player == null || !state.isGame() || !WaterSettings.enabled()) return;
        for (var track : tracks.values()) {
            if (track.seen != pass || track.lost >= 0f || !(track.unit instanceof WaterMovec)) continue;
            UnitType type = track.unit.type;
            if (!type.naval || type.trailScl == 0f) continue;
            if (!type.isVanilla() && !"detuned-string".equals(type.minfo.mod.name)) continue;
            trailWidths.put(type, type.trailScl);
            type.trailScl = 0f;
        }
    }

    private void restoreTrails() {
        if (trailWidths.isEmpty()) return;
        for (var entry : trailWidths) {
            if (entry.key.trailScl == 0f) entry.key.trailScl = entry.value;
        }
        trailWidths.clear();
    }

    private void clear() {
        restoreTrails();
        contacts.clear();
        light.clear();
        bounce.dispose();
        rays.dispose();
        skybox.clear();
        sunlight.clear();
        waves.clear();
        ordnance.clear();
        if (reflection != null) reflection.clear();
        tracks.clear();
        wrecks.clear();
        pulses.clear();
        footfalls.clear();
        viewer = null;
        now = 0f;
    }

    private void impact(Unit u) {
        if (!WaterSettings.enabled()) return;
        // Keep the generic blast detector from turning an airburst back into a water impact.
        if ((u.type.naval || u.type.flying) && !u.isMissile() && SurfaceEffects.water(u.tileOn())) {
            ordnance.claim(u.x, u.y);
        }
        crash.impact(u);
        if (!WaterVisibility.units() || player == null || !SurfaceEffects.impact(u) || (!submerged.get(u) && u.inFogTo(player.team()))
            || !Core.camera.bounds(view).grow(u.hitSize * 3f).contains(u.x, u.y)) return;
        if (state.rules.fog && !fogControl.isVisible(player.team(), u.x, u.y)) return;
        Track tail = tracks.get(u.id);
        if (tail != null && !tail.dived) {
            tail.lost = now;
            // A wreck now owns its water contact. Only the deposited foam remains.
            tail.moving = 0f;
        } else tracks.remove(u.id);
        if (wrecks.size >= 128) wrecks.remove(0);
        WaterImpact wreck = new WaterImpact(u, now);
        wrecks.add(wreck);
        emit(wreck.x, wreck.y, wreck.size, 1f, WaterRipple.hullRadius(wreck.size), -1f);
    }

    void emit(float x, float y, float size, float strength, float radius, float spray) {
        if (!Fx.ripple.shouldCreate()) return;
        surface.view(player.team());
        if (!surface.waterAt(x, y)) return;
        if (pulses.size >= 12) pulses.remove(0);
        pulses.add(new Pulse(x, y, size, strength, radius, spray));
        waves.hit(x, y, radius, strength);
    }

    private final class Pulse {
        WaterRipple ripple;
        final float start = now, life, x, y, size, strength, radius, spray;
        int steps;

        Pulse(float x, float y, float size, float strength, float radius, float spray) {
            this.x = x;
            this.y = y;
            this.size = size;
            this.strength = strength;
            this.radius = radius;
            this.spray = spray;
            life = Mathf.clamp(45f + size, 50f, 90f);
        }

        boolean draw(boolean gpu) {
            float age = now - start;
            if (age >= life || !Fx.ripple.shouldCreate() || !view.contains(x, y) || !surface.visible(x, y)) return false;
            if (spray >= 0f && age < Fx.hitLiquid.lifetime && surface.waterAt(x, y)) {
                float z = Draw.z();
                // End the native spray at the bank rather than throwing drops through it.
                float t = age / Fx.hitLiquid.lifetime;
                if (surface.clear(x, y, 2f + 15f * t)) {
                    tint.set(WaterProjection.color(world.tileWorld(x, y))).mul(1.6f).a(0.46f + 0.42f * strength);
                    Fx.hitLiquid.render(Mathf.round(x * 197f + y * 17f + start), tint, age,
                        Fx.hitLiquid.lifetime, spray, x, y, null);
                    Draw.z(z);
                }
            }
            if (gpu) return true;
            if (ripple == null) {
                ripple = new WaterRipple(x, y, size, radius, surface);
                ripple.disturb(x, y, strength);
            }
            while (steps + 1 <= age) {
                ripple.step();
                steps++;
            }
            float gain = 0.84f * Mathf.clamp((life - age) / (life * 0.42f));
            ripple.draw(gain);
            if (reflect) reflection.disturb(ripple, gain);
            return true;
        }
    }

    private void draw() {
        if (player == null || !state.isGame()) return;
        skybox.updateSpaceBackdrop();
        if (!WaterSettings.enabled()) {
            if (viewer != null) clear();
            return;
        }
        if (viewer != null && viewer != player.team()) clear();
        viewer = player.team();
        pass++;
        surface.view(viewer);
        Core.camera.bounds(view).grow(96f);
        reflect = reflection != null && Core.settings.getBool(WaterSettings.waterReflections, true);
        ice = reflection != null && Core.settings.getBool(WaterSettings.iceReflections, true);
        float z = Draw.z(), stroke = Lines.getStroke();
        Draw.z(Layer.debris - 1.2f);
        skybox.update(sunlight, skybox.enabled());
        sunlight.schedule(viewer, reflect ? reflection::replaces : null);
        rays.schedule(viewer);
        boolean indirect = bounce.schedule(viewer);
        light.begin(reflect || ice || skybox.enabled(), indirect);
        if (reflection != null && (reflect || ice || sunlight.enabled() || sunlight.binary())) reflection.schedule(viewer, reflect, ice);
        contacts.begin(now);
        if (WaterVisibility.units()) {
            Groups.unit.intersect(view.x, view.y, view.width, view.height, this::unit);
        } else {
            // No new hull pressure or footprint. Waves already on the surface can decay.
            tracks.clear();
            wrecks.clear();
            footfalls.clear();
        }
        contacts.end();
        Draw.z(Layer.debris + 0.2f);
        boolean sailing = false, aerated = false;
        var it = tracks.entries();
        while (it.hasNext()) {
            var t = it.next().value;
            if (t.lost >= 0f) {
                if (now - t.lost > 100f || !view.contains(t.prevX, t.prevY) || !surface.visible(t.prevX, t.prevY)) it.remove();
                else aerated |= t.hasFoam();
                continue;
            }
            if (t.seen != pass || t.unit != Groups.unit.getByID(t.unit.id)) it.remove();
            else if (t.dived || wake == null) t.draw();
            else {
                if (t.samples > 0 && now - t.births[t.cursor] < 13f && WaterSettings.spray() > 0f
                    && Fx.hitLiquid.shouldCreate()) t.spray();
                if (t.moving > 0f) sailing = true;
                aerated |= t.hasFoam();
            }
        }
        Draw.z(Layer.debris - 0.4f);
        for (int i = wrecks.size - 1; i >= 0; i--) {
            WaterImpact w = wrecks.get(i);
            if (now - w.start >= w.life || !surface.visible(w.x, w.y)) wrecks.remove(i);
            else if (view.contains(w.x, w.y)) {
                w.update(now);
                if (Fx.ripple.shouldCreate()) w.contact(contacts);
                w.drawSplash(surface, now);
            }
        }
        if (!wrecks.isEmpty()) Draw.draw(Layer.debris - 0.4f, this::drawWrecks);
        if (Fx.ripple.shouldCreate()) Events.fire(WaterInteraction.class, contacts);
        ordnance.flush(this);
        boolean gpu = waves.schedule(now, sailing, reflect);
        boolean waterSkyFallback = !waves.available();
        if (skybox.enabled()) {
            skybox.scheduleSurface(viewer, surface, waterSkyFallback, true, reflection != null ? reflection.iceSurface : null, light);
        }
        if (!gpu && sailing && wake != null) Draw.draw(Layer.debris - 0.65f, this::drawWakes);
        if (aerated && wake != null) Draw.draw(Layer.debris - 0.66f, this::drawWash);
        Draw.z(Layer.debris - 0.54f);
        if (!gpu) {
            contacts.fallback();
            // No animated water. Use the same local height solver as splashes,
            // with a separate budget so a stampede cannot evict a shell hit.
            var steps = contacts.steps;
            for (int i = Math.max(0, steps.size - 12 * 4); i < steps.size; i += 4) {
                if (footfalls.size >= 12) footfalls.remove(0);
                float radius = steps.items[i + 2];
                footfalls.add(new Pulse(steps.items[i], steps.items[i + 1], radius,
                    steps.items[i + 3], radius, -1f));
            }
            steps.clear();
            drawPulses(footfalls, false);
        } else {
            footfalls.clear();
        }
        drawPulses(pulses, gpu);
        Lines.stroke(stroke);
        Draw.reset();
        Draw.z(z);
    }

    private void drawPulses(Seq<Pulse> list, boolean gpu) {
        for (int i = list.size - 1; i >= 0; i--) {
            if (!list.get(i).draw(gpu)) list.remove(i);
        }
    }

    private void drawWash() {
        waves.mode = 3;
        try {
            drawWakes();
        } finally {
            waves.mode = 0;
        }
    }

    private void drawWrecks() {
        if (wreckShader != null) Draw.shader(wreckShader);
        try {
            for (int i = wrecks.size - 1; i >= 0; i--) {
                WaterImpact w = wrecks.get(i);
                if (view.contains(w.x, w.y)) w.draw(surface, wreckShader);
            }
        } finally {
            Draw.reset();
            if (wreckShader != null) Draw.shader();
        }
    }

    private void drawWakes() {
        surface.wakes(waves.mode == 1);
        Draw.shader(wake);
        try {
            for (var t : tracks.values()) {
                if (!t.dived && (t.seen == pass || t.lost >= 0f)) t.breakers();
            }
        } finally {
            Draw.reset();
            Draw.shader();
            surface.wakes(false);
        }
    }

    private void unit(Unit u) {
        if (u.isMissile() || !u.type.drawBody || !surface.visible(u.x, u.y)) return;
        if (!u.isValid()) {
            // Native aircraft remain drawable from death until ground contact.
            if (!u.inFogTo(viewer) && !concealed.get(u, viewer)) {
                if (u.dead && u.type.flying) rays.unit(u);
                if (reflection != null && (reflect || ice || sunlight.enabled() || sunlight.binary())) reflection.falling(u);
            }
            return;
        }
        boolean dived = submerged.get(u);
        boolean hidden = u.inFogTo(viewer);
        if (!dived && hidden) return;
        boolean visible = !hidden && !concealed.get(u, viewer);
        if (visible && Fx.ripple.shouldCreate()) {
            if (u instanceof WaterInteraction.Source source) source.contact(contacts);
            else if (u instanceof Legsc walker) contacts.walk(u, walker);
            else if (u.type.hovering) contacts.hover(u);
        }
        if (u.type.naval && (SurfaceEffects.water(u.tileOn()) || waves.available() && waves.supports(u.tileOn()))) {
            Track track = tracks.get(u.id);
            if (track == null || track.lost >= 0f || track.unit != u || track.dived != dived) {
                tracks.put(u.id, track = new Track(u, dived));
            }
            // The stock centred footstep rings overlap at sailing speed. Leave
            // custom walk sounds/effects alone.
            if (!u.type.emitWalkSound && u.floorOn().walkEffect == Fx.ripple && !state.isPaused()) u.splashTimer = 0f;
            track.sample();
        }
        if (dived || !visible) return;
        rays.unit(u);
        sunlight.unit(u);
        if (reflection != null && (reflect || ice || sunlight.enabled() || sunlight.binary())) reflection.add(u);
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
        float last, angle, travelAngle, travelCos, travelSin, effLength, effHalfBeam, sailWeight, moving, bank;
        float prevX, prevY, measured;
        float lost = -1f;
        int samples;

        Track(Unit unit, boolean dived) {
            this.unit = unit;
            this.dived = dived;
            TextureRegion hull = unit.type.fullIcon;
            length = hull == null ? unit.hitSize : Mathf.clamp(hull.height * hull.scl(), unit.hitSize, unit.hitSize * 2.35f);
            halfBeam = hull == null ? unit.hitSize * 0.5f : Mathf.clamp(hull.width * hull.scl() * 0.5f, unit.hitSize * 0.29f, unit.hitSize * 0.72f);
            last = now - 4f;
            angle = travelAngle = unit.rotation;
            travelCos = Mathf.cosDeg(travelAngle);
            travelSin = Mathf.sinDeg(travelAngle);
            effLength = length;
            effHalfBeam = halfBeam;
            sailWeight = 1f;
            prevX = unit.x;
            prevY = unit.y;
            measured = now;
        }

        void sample() {
            seen = pass;
            if (state.isPaused()) return;
            // Measure travel before the four-tick path sampler. Post-drag
            // velocity underestimates cruise speed, and deltaLen lags a tick.
            // speed() includes deep water, shallows and status modifiers.
            float dt = now - measured;
            if (dt <= 0f) return;
            float fullSpeed = Math.max(0.1f, unit.speed());
            float dx = unit.x - prevX, dy = unit.y - prevY;
            float distance = Mathf.len(dx, dy);
            measured = now;
            prevX = unit.x;
            prevY = unit.y;
            moving = Mathf.clamp(distance / (dt * fullSpeed));
            if (moving < 0.06f) {
                moving = 0f;
                return;
            }
            // Follow the actual displacement vector so sideways or reverse shoves
            // form wakes along the direction of travel rather than fixed to the bow.
            travelAngle = Mathf.angle(dx, dy);
            travelCos = dx / distance;
            travelSin = dy / distance;
            float bowCos = Mathf.cosDeg(unit.rotation), bowSin = Mathf.sinDeg(unit.rotation);
            float forwardDot = travelCos * bowCos + travelSin * bowSin;
            float slip = Math.abs(forwardDot);
            float cross = Mathf.sqrt(Math.max(0f, 1f - slip * slip));
            effLength = slip * length + cross * (halfBeam * 2f);
            effHalfBeam = slip * halfBeam + cross * (length * 0.5f);
            sailWeight = Mathf.clamp((forwardDot - 0.25f) / 0.60f);

            float interval = now - last;
            if (interval < 4f) return;
            float turn = Mathf.clamp(Mathf.mod(travelAngle - angle + 180f, 360f) - 180f, -24f, 24f);
            angle = travelAngle;
            last = now;
            bank = Mathf.lerp(bank, turn / 24f, 0.48f);
            if (!dived && interval <= 9f && distance < Math.max(12f, length * 0.62f)
                && wake != null && waves.available()) {
                // Keep full Kelvin arms during forward sailing and soften them gently on broadside pushes.
                waves.packets.emit(unit.x, unit.y, travelAngle, effLength, effHalfBeam,
                    fullSpeed * moving, moving * (0.50f + 0.50f * sailWeight), interval, now);
            }
            if (now - births[cursor] > 100f) samples = 0;
            samples = Math.min(samples + 1, count);
            cursor = (cursor + 1) % count;
            float stern = dived ? unit.hitSize * 0.54f : effLength * 0.38f;
            xs[cursor] = unit.x - travelCos * stern;
            ys[cursor] = unit.y - travelSin * stern;
            headings[cursor] = travelAngle;
            turns[cursor] = turn / 24f;
            strengths[cursor] = moving * (0.55f + 0.45f * sailWeight);
            births[cursor] = now;
        }

        boolean hasFoam() {
            return !dived && samples >= 2 && now - births[cursor] < 100f && WaterSettings.foam() > 0f;
        }

        // Integrate the white wash along the actual propeller path. The
        // contribution is proportional to distance, not the number of
        // samples. Broad overlapping kernels remain smooth at bends.
        void drawFoam() {
            if (!hasFoam()) return;
            float foam = WaterSettings.foam();
            for (int k = 1; k < samples; k++) {
                int i = (cursor - k + count) % count, j = (i + 1) % count;
                float age = (now - (births[i] + births[j]) * 0.5f) / 100f;
                if (age >= 1f) break;
                float dist = Mathf.dst(xs[i], ys[i], xs[j], ys[j]);
                // Never bridge a pause or a teleport. Older wash still fades in place.
                if (births[j] - births[i] > 9f || dist > Math.max(12f, length * 0.62f)) continue;
                if (dist < 0.05f) continue;
                float radius = Math.max(3f, halfBeam * (0.88f + age * 0.76f));
                int steps = Mathf.ceil(dist / (radius * 0.58f));
                float speed = 0.5f * (strengths[i] + strengths[j]);
                float rise = Mathf.clamp(age * 6f);
                float opacity = speed * rise * rise * (3f - 2f * rise) * (1f - age) * (1f - age)
                    * dist / (steps * radius);
                Draw.color(Mathf.clamp(opacity * foam), 0f, 0f, 1f);
                for (int n = 0; n < steps; n++) {
                    float f = (n + 0.5f) / steps;
                    surface.foam(Mathf.lerp(xs[i], xs[j], f), Mathf.lerp(ys[i], ys[j], f), radius);
                }
            }
        }

        // A few native liquid-coloured droplets peel from the same bow
        // profile as the pressure field. Use the launch pose, even on a
        // hard turn. No effect entities, global RNG, or new ripples on landing.
        void spray() {
            float gain = WaterSettings.spray();
            float z = Draw.z();
            Draw.z(Layer.debris - 0.64f);
            for (int k = 0; k < samples; k++) {
                int i = (cursor - k + count) % count;
                float age = now - births[i];
                if (age >= 13f) break;
                float speed = strengths[i];
                if (speed < 0.28f) continue;
                float c = Mathf.cosDeg(headings[i]), s = Mathf.sinDeg(headings[i]);
                drops.setSeed(((long)unit.id << 32) ^ Float.floatToIntBits(births[i]));
                for (int side : Mathf.signs) {
                    int n = Mathf.clamp(Mathf.ceil(halfBeam / 5f), 1, 4);
                    for (int j = 0; j < n; j++) {
                        float t = age / drops.random(8f, 13f);
                        float y = (j + drops.nextFloat()) * 0.30f / n;
                        float f = (0.88f - y) * effLength + age * speed * drops.random(0.34f, 0.82f);
                        float w = side * (effHalfBeam * 1.50f * Mathf.sqrt(y + 0.021f) + age * speed * drops.random(0.28f, 0.72f));
                        float size = drops.random(0.62f, 1.30f) * Mathf.clamp(halfBeam / 13f, 0.60f, 1.12f);
                        if (t >= 1f) continue;
                        float arc = 4f * t * (1f - t);
                        float x = xs[i] + c * f - s * w;
                        float py = ys[i] + s * f + c * w + 1.6f * arc;
                        if (!surface.clear(x, py, size)) continue;
                        Draw.color(WaterProjection.color(world.tileWorld(x, py)), Color.white, 0.65f + 0.21f * arc);
                        Draw.alpha(Mathf.clamp(0.66f * gain * speed * speed * arc));
                        Draw.rect("circle", x, py, size * (1.55f - 0.55f * t), size * 0.78f, headings[i] + side * 48f);
                    }
                }
            }
            Draw.color();
            Draw.z(z);
        }

        void breakers() {
            if (waves.mode == 3) {
                drawFoam();
                return;
            }
            if (moving <= 0f || lost >= 0f) return;
            float pressure = moving * moving;
            // The pressure depends on hull speed, never on the clock.
            Draw.color(pressure * (2f - pressure), 0.5f + bank * 0.5f, WaterSettings.hull() / 1.5f, 1f);
            surface.hull(unit.x, unit.y, travelCos, travelSin, effLength, effHalfBeam);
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
