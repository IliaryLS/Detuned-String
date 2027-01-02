package detunedstring.graphics.g3d;

import arc.Events;
import arc.graphics.g3d.Camera3D;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import detunedstring.world.campaign.SkyRingMission;
import detunedstring.world.planet.SkyRingLayout;
import detunedstring.world.planet.TidalEphemeris;
import mindustry.game.EventType.Trigger;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.type.Planet;

import static mindustry.Vars.*;

/** A view down the intact span from above the hub, cached by the native map background pass. */
public final class SkyRingBackdrop {
    private static final Vec3 hubRadial = new Vec3(), hubNormal = new Vec3(), hubRight = new Vec3();
    private static final Mat3D hubOrientation = new Mat3D();
    private static boolean active;

    private float near, fov;
    private boolean saved;
    private final Vec3 position = new Vec3(), direction = new Vec3(), up = new Vec3();

    private SkyRingBackdrop() {}

    static boolean rendering() {
        return active;
    }

    static void setActive(boolean value) {
        active = value;
    }

    /** Frames the orbital hub camera down the intact span, with optional subtle screen-plane parallax. */
    public static boolean applyHubCamera(Camera3D cam, PlanetParams background, Vec2 parallax) {
        if (cam == null) return false;
        Planet planet = background != null && background.planet != null
            ? background.planet
            : (state.rules.sector != null ? state.rules.sector.planet : null);
        if (planet == null) return false;
        double day = TidalEphemeris.currentEpochDays();
        SkyRingLayout.hubPosition(day, hubRadial);
        Mat3D.rot(hubNormal.set(Vec3.Y), SkyRingLayout.orientation(day, hubOrientation));
        cam.position.set(hubRadial).add(hubNormal, .21f);
        hubRadial.nor();
        cam.position.add(hubRadial, .03f).scl(planet.radius).add(planet.position);
        cam.direction.set(hubNormal).crs(hubRadial).add(hubRadial, -.80f).add(hubNormal, -.49f).nor();
        cam.up.set(hubNormal).rotate(cam.direction, -9f);
        cam.normalizeUp();
        if (parallax != null && !parallax.isZero()) {
            hubRight.set(cam.direction).crs(cam.up).nor();
            cam.position.add(hubRight, parallax.x * 0.25f).add(cam.up, parallax.y * 0.25f);
        }
        cam.near = .012f;
        cam.fov = 71f;
        cam.update();
        if (background != null) {
            background.camPos.set(cam.position).sub(planet.position);
            background.camUp.set(cam.up);
            background.camDir.set(cam.direction);
        }
        return true;
    }

    public static void register() {
        var sky = new SkyRingBackdrop();
        Events.run(Trigger.universeDrawBegin, sky::begin);
        Events.run(Trigger.universeDrawEnd, sky::end);
    }

    private void begin() {
        // The same renderer draws the campaign dialog while this sector is open.
        if (active || !SkyRingMission.inHub() || renderer.backgroundBuffer == null || !renderer.backgroundBuffer.isBound()) return;
        var cam = renderer.planets.cam;
        near = cam.near;
        fov = cam.fov;
        position.set(cam.position);
        direction.set(cam.direction);
        up.set(cam.up);
        if (!applyHubCamera(cam, state.rules.planetBackground, null)) return;
        saved = true;
        active = true;
    }

    private void end() {
        if (!active) return;
        if (saved) {
            var cam = renderer.planets.cam;
            cam.position.set(position);
            cam.direction.set(direction);
            cam.up.set(up);
            cam.near = near;
            cam.fov = fov;
            cam.update();
            saved = false;
        }
        active = false;
    }
}
