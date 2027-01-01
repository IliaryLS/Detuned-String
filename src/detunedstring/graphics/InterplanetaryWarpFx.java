package detunedstring.graphics;

import arc.Core;
import arc.Events;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.input.KeyCode;
import arc.math.Interp;
import arc.math.Mathf;
import arc.scene.event.ElementGestureListener;
import arc.scene.event.InputEvent;
import arc.util.Time;
import arc.util.Tmp;
import detunedstring.content.DetunedPlanets;
import detunedstring.world.planet.TidalEphemeris;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Planets;
import mindustry.game.EventType;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.type.Planet;
import mindustry.ui.dialogs.PlanetDialog;
import mindustry.world.blocks.campaign.Accelerator;

/**
 * Client-side polish animations for:
 * 1) Selecting / charging the Interplanetary Accelerator (smooth dual-star harmonic lock-on ring
 *    with live TidalEphemeris Yaoyang/Chaoyang phase markers and smooth deselect fade-out).
 * 2) Switching solar systems / opening the planet-launch dialog (string-resonance hyperspace
 *    screen-space transition with radial streaks, concentric harmonic rings, and eased camera zoom).
 */
public final class InterplanetaryWarpFx {
    private static final float WARP_DURATION_SEC = 0.95f;
    private static final float ZOOM_DURATION_T = 0.68f;
    private static final float WARP_ZOOM_FROM = 2.55f;
    private static final float WARP_ZOOM_TO = 1.15f;

    private static final Color GOLD = Color.valueOf("ffda85");
    private static final Color CYAN = Color.valueOf("7ad1f5");
    private static final Color WHITE_BLUE = Color.valueOf("e6f7ff");

    private static boolean eventsRegistered = false;

    // Planet/system warp transition state
    private static Planet lastSolarSystem = null;
    private static boolean warpActive = false;
    private static float warpTime = 0f;
    private static boolean warpToChorda = false;
    private static float initialZoom;

    // Accelerator selection easing state
    private static float selectAnim = 0f;
    private static float lastAccX = 0f;
    private static float lastAccY = 0f;
    private static float lastAccRadius = 32f;
    private static boolean lastAccReady = false;
    private static boolean lastAccLaunching = false;
    private static float lastAccProgress = 0f;

    private InterplanetaryWarpFx() {}

    public static void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;
        if (Vars.headless) return;

        Events.on(EventType.ClientLoadEvent.class, event -> {
            PlanetDialog dialog = Vars.ui.planet;
            guardPlanetTaps(dialog);
            dialog.hidden(() -> {
                ChordaLaunch.close();
                resetWarp();
            });
        });
        Events.on(EventType.ResetEvent.class, event -> {
            if (Vars.ui != null && Vars.ui.planet != null) ChordaLaunch.close();
            resetWarp();
            selectAnim = 0f;
        });
        Events.run(EventType.Trigger.acceleratorUse, () -> {
            ChordaLaunch.open();
            resetWarp();
        });
        Events.run(EventType.Trigger.update, InterplanetaryWarpFx::update);
        Events.run(EventType.Trigger.drawOver, InterplanetaryWarpFx::drawAcceleratorSelection);
        Events.run(EventType.Trigger.uiDrawEnd, InterplanetaryWarpFx::drawWarpOverlay);
    }

    // v160.8 renders just the active system, but getHoverPlanet raycasts every system
    // at the same origin. Filter only the stock map gesture, before viewPlanet can
    // clear the selection and persist lastplanet. Sector taps and menu buttons are separate.
    private static void guardPlanetTaps(PlanetDialog dialog) {
        var listeners = dialog.getCaptureListeners();
        for (int i = 0; i < listeners.size; i++) {
            if (!(listeners.get(i) instanceof ElementGestureListener stock)
                || stock.getClass().getEnclosingClass() != PlanetDialog.class) continue;
            listeners.set(i, new ElementGestureListener() {
                @Override
                public void tap(InputEvent event, float x, float y, int count, KeyCode button) {
                    Planet active = dialog.state.planet, hit = dialog.getHoverPlanet(x, y);
                    if (hit != null && active != null && hit.solarSystem != active.solarSystem
                        && (active.solarSystem == DetunedPlanets.barycenter || hit.solarSystem == DetunedPlanets.barycenter)) return;
                    stock.tap(event, x, y, count, button);
                }

                @Override
                public void zoom(InputEvent event, float initialDistance, float distance) {
                    stock.zoom(event, initialDistance, distance);
                }

                @Override
                public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                    stock.touchUp(event, x, y, pointer, button);
                }
            });
            return;
        }
    }

    /** Pure-math alpha envelope for the solar-system warp overlay (0..1). */
    public static float computeWarpAlpha(float t) {
        t = Mathf.clamp(t, 0f, 1f);
        if (t <= 0.16f) {
            return Interp.pow2Out.apply(t / 0.16f) * 0.85f;
        }
        return (1f - Interp.pow2In.apply((t - 0.16f) / 0.84f)) * 0.85f;
    }

    /** Pure-math camera zoom curve for entering a target solar system via the accelerator. */
    public static float computeWarpZoom(float t) {
        t = Mathf.clamp(t, 0f, 1f);
        float zt = Mathf.clamp(t / ZOOM_DURATION_T, 0f, 1f);
        return Mathf.lerp(WARP_ZOOM_FROM, WARP_ZOOM_TO, Interp.pow3Out.apply(zt));
    }

    private static void resetWarp() {
        warpActive = false;
        lastSolarSystem = null;
    }

    private static void updateWarp(PlanetDialog dialog) {
        if (dialog == null || !dialog.isShown() || dialog.state.planet == null) {
            resetWarp();
            return;
        }
        Planet planet = dialog.state.planet;
        boolean launch = dialog.mode == PlanetDialog.Mode.planetLaunch;
        Planet previous = lastSolarSystem;
        if (previous == null && launch && dialog.launchSector != null) previous = dialog.launchSector.planet.solarSystem;
        lastSolarSystem = planet.solarSystem;
        if (previous != null && previous != lastSolarSystem) {
            warpToChorda = lastSolarSystem == DetunedPlanets.barycenter;
            warpActive = warpToChorda || previous == DetunedPlanets.barycenter;
            if (warpActive) {
                dialog.state.otherCamPos = null;
                if (launch && planet == DetunedPlanets.chorda) ChordaLaunch.focus(dialog);
                warpTime = 0f;
                initialZoom = dialog.zoom;
            }
        }
        if (!warpActive) return;
        warpTime += Math.min(Core.graphics.getDeltaTime(), 0.05f);
        float t = warpTime / WARP_DURATION_SEC;
        // Only ease the rendered camera on entry. The player's wheel/pinch target belongs to PlanetDialog.
        if (launch && warpToChorda && t <= ZOOM_DURATION_T && dialog.zoom == initialZoom) {
            float zoom = initialZoom + computeWarpZoom(t) - WARP_ZOOM_TO;
            dialog.state.zoom = Mathf.clamp(zoom, planet.minZoom, planet.maxZoom);
        }
        if (t >= 1f) warpActive = false;
    }

    private static void update() {
        if (Vars.ui == null) return;
        updateWarp(Vars.ui.planet);

        // AcceleratorBuild.buildConfiguration immediately deselects the building in v160.8.
        Accelerator.AcceleratorBuild selected = null;
        if (Vars.state.isCampaign() && Vars.state.getSector().planet == Planets.serpulo
            && !Core.scene.hasMouse() && !Core.scene.hasDialog()
            && Vars.world.buildWorld(Core.input.mouseWorldX(), Core.input.mouseWorldY()) instanceof Accelerator.AcceleratorBuild ab
            && ab.block == Blocks.interplanetaryAccelerator && ab.team == Vars.player.team() && ab.isValid()) {
            selected = ab;
        }

        if (selected != null) {
            lastAccX = selected.x;
            lastAccY = selected.y;
            lastAccRadius = selected.block.size * Vars.tilesize * 0.56f;
            lastAccReady = selected.canLaunch();
            lastAccLaunching = selected.launching;
            lastAccProgress = Mathf.clamp(selected.progress, 0f, 1f);
            selectAnim = Mathf.approachDelta(selectAnim, 1f, 0.085f);
        } else {
            selectAnim = Mathf.approachDelta(selectAnim, 0f, 0.075f);
        }
    }

    private static void drawAcceleratorSelection() {
        if (selectAnim <= 0.005f || !Vars.state.isGame()) return;

        float e = Interp.pow3Out.apply(selectAnim);
        float now = Time.time;
        float cx = lastAccX;
        float cy = lastAccY;
        float baseR = lastAccRadius * Mathf.lerp(1.28f, 1.04f, e);
        if (lastAccReady) {
            baseR += Mathf.sin(now, 14f, 1.8f);
        }
        if (lastAccLaunching) {
            baseR *= Mathf.lerp(1f, 0.88f, Mathf.absin(now, 6f, 1f));
        }

        float z = Draw.z();
        Draw.z(Layer.effect + 2f);
        Draw.blend(Blending.additive);

        // Soft ambient halo
        Draw.color(lastAccLaunching ? WHITE_BLUE : (lastAccReady ? GOLD : CYAN), 0.14f * e);
        Lines.stroke(6f * e);
        Lines.circle(cx, cy, baseR * 1.06f);

        // Outer rotating dashed ring
        Draw.color(CYAN, 0.72f * e);
        Lines.stroke(1.4f * e);
        Lines.dashCircle(cx, cy, baseR * 1.18f);

        // 3 counter-rotating Yaoyang-gold / Chaoyang-cyan harmonic phase arcs
        float arcRad = baseR * (1.02f + 0.04f * lastAccProgress);
        float spin1 = now * 0.85f;
        float spin2 = -now * 1.15f;
        Lines.stroke(2.0f * e);
        Draw.color(GOLD, 0.80f * e);
        Lines.arc(cx, cy, arcRad, 0.24f, spin1);
        Lines.arc(cx, cy, arcRad, 0.18f, spin1 + 180f);

        Draw.color(CYAN, 0.80f * e);
        Lines.stroke(1.6f * e);
        Lines.arc(cx, cy, arcRad * 1.10f, 0.22f, spin2 + 60f);
        Lines.arc(cx, cy, arcRad * 1.10f, 0.16f, spin2 + 240f);

        // Charge progress ring inside
        if (lastAccProgress > 0.01f) {
            Draw.color(lastAccReady ? Pal.accent : CYAN, 0.65f * e);
            Lines.stroke(1.8f * e);
            Lines.arc(cx, cy, baseR * 0.90f, lastAccProgress, 90f);
        }

        // 4 corner lock-on brackets easing smoothly inward from 1.45x to 1.08x
        float bracketR = baseR * Mathf.lerp(1.45f, 1.08f, e);
        float bLen = 7.5f * e;
        Draw.color(lastAccReady ? GOLD : WHITE_BLUE, 0.88f * e);
        Lines.stroke(1.8f * e);
        for (int i = 0; i < 4; i++) {
            float ang = i * 90f + 45f;
            float bx = cx + Angles_x(ang, bracketR);
            float by = cy + Angles_y(ang, bracketR);
            float a1 = ang + 135f;
            float a2 = ang - 135f;
            Lines.line(bx, by, bx + Angles_x(a1, bLen), by + Angles_y(a1, bLen));
            Lines.line(bx, by, bx + Angles_x(a2, bLen), by + Angles_y(a2, bLen));
        }

        // Live TidalEphemeris dual-star phase markers (Yaoyang gold & Chaoyang cyan)
        double days = TidalEphemeris.currentEpochDays();
        float yaAng = TidalEphemeris.yaoyangAngleDeg(days);
        float chAng = TidalEphemeris.chaoyangAngleDeg(days);
        float markerR = baseR * 1.18f;
        Draw.color(GOLD, 0.92f * e);
        Fill.circle(cx + Angles_x(yaAng, markerR), cy + Angles_y(yaAng, markerR), 2.6f * e);
        Draw.color(CYAN, 0.92f * e);
        Fill.circle(cx + Angles_x(chAng, markerR), cy + Angles_y(chAng, markerR), 2.2f * e);

        Draw.blend();
        Draw.reset();
        Draw.z(z);
    }

    private static void drawWarpOverlay() {
        if (!warpActive || Vars.ui == null || Vars.ui.planet == null || !Vars.ui.planet.isShown()) return;

        float t = Mathf.clamp(warpTime / WARP_DURATION_SEC, 0f, 1f);
        float alpha = computeWarpAlpha(t);
        if (alpha <= 0.002f) return;

        float w = Core.graphics.getWidth();
        float h = Core.graphics.getHeight();
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float maxR = Mathf.dst(0f, 0f, cx, cy);

        Tmp.m1.set(Draw.proj());
        Draw.proj(0f, 0f, w, h);
        Draw.blend(Blending.additive);

        // Soft cyan-gold radial veil flash
        Color primary = warpToChorda ? CYAN : GOLD;
        Color secondary = warpToChorda ? GOLD : CYAN;
        Draw.color(WHITE_BLUE, alpha * 0.34f);
        Fill.rect(cx, cy, w, h);
        Draw.color(primary, alpha * 0.22f);
        Fill.circle(cx, cy, maxR * Mathf.lerp(0.25f, 1.15f, Interp.pow3Out.apply(t)));

        // 3 concentric expanding/contracting harmonic phase rings
        float ringAlpha = (1f - t) * 0.85f;
        Lines.stroke(Mathf.lerp(5.5f, 1.2f, t));
        Draw.color(primary, ringAlpha);
        Lines.circle(cx, cy, maxR * Mathf.lerp(0.08f, 0.92f, Interp.pow3Out.apply(t)));

        Lines.stroke(Mathf.lerp(3.5f, 1.0f, t));
        Draw.color(secondary, ringAlpha * 0.85f);
        Lines.dashCircle(cx, cy, maxR * Mathf.lerp(0.75f, 0.18f, Interp.pow2Out.apply(t)));

        Lines.stroke(Mathf.lerp(2.5f, 0.8f, t));
        Draw.color(WHITE_BLUE, ringAlpha * 0.70f);
        Lines.circle(cx, cy, maxR * Mathf.lerp(0.02f, 0.56f, Interp.pow4Out.apply(t)));

        // 28 radial star-streak lines converging with pow3Out
        int streaks = 28;
        float ease = Interp.pow3Out.apply(t);
        for (int i = 0; i < streaks; i++) {
            float seed = Mathf.sin(i * 12.9898f) * 43758.5453f;
            float frac = seed - Mathf.floor(seed);
            float ang = (i / (float) streaks) * 360f + frac * 7f;
            float r0 = maxR * Mathf.lerp(0.22f + frac * 0.28f, 0.04f, ease);
            float r1 = r0 + maxR * Mathf.lerp(0.42f, 0.08f, ease) * (0.65f + frac * 0.5f);
            float dx = Angles_x(ang, 1f);
            float dy = Angles_y(ang, 1f);
            Draw.color(i % 3 == 0 ? secondary : primary, ringAlpha * (0.45f + frac * 0.45f));
            Lines.stroke(Mathf.lerp(3.0f, 0.9f, ease));
            Lines.line(cx + dx * r0, cy + dy * r0, cx + dx * r1, cy + dy * r1);
        }

        Draw.blend();
        Draw.reset();
        Draw.proj(Tmp.m1);
    }

    private static float Angles_x(float deg, float len) {
        return Mathf.cosDeg(deg) * len;
    }

    private static float Angles_y(float deg, float len) {
        return Mathf.sinDeg(deg) * len;
    }
}
