package detunedstring.graphics.g3d;

import arc.Events;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec3;
import detunedstring.world.campaign.SkyRingMission;
import detunedstring.world.planet.SkyRingLayout;
import detunedstring.world.planet.TidalEphemeris;
import mindustry.game.EventType.Trigger;

import static mindustry.Vars.*;

/** A view down the intact span from above the hub, cached by the native map background pass. */
public final class SkyRingBackdrop {
    private float near, fov;
    private static boolean active;
    private final Vec3 position = new Vec3(), direction = new Vec3(), up = new Vec3();

    private SkyRingBackdrop() {}

    static boolean rendering() {
        return active;
    }

    public static void register() {
        var sky = new SkyRingBackdrop();
        Events.run(Trigger.universeDrawBegin, sky::begin);
        Events.run(Trigger.universeDrawEnd, sky::end);
    }

    private void begin() {
        // The same renderer draws the campaign dialog while this sector is open.
        if (!SkyRingMission.inHub() || renderer.backgroundBuffer == null || !renderer.backgroundBuffer.isBound()) return;
        var cam = renderer.planets.cam;
        var planet = state.rules.sector.planet;
        active = true;
        near = cam.near;
        fov = cam.fov;
        position.set(cam.position);
        direction.set(cam.direction);
        up.set(cam.up);
        double day = TidalEphemeris.currentEpochDays();
        var radial = SkyRingLayout.hubPosition(day, new Vec3());
        var normal = Mat3D.rot(new Vec3(Vec3.Y), SkyRingLayout.orientation(day, new Mat3D()));
        cam.position.set(radial).add(normal, .21f);
        radial.nor();
        cam.position.add(radial, .03f).scl(planet.radius).add(planet.position);
        cam.direction.set(normal).crs(radial).add(radial, -.80f).add(normal, -.49f).nor();
        cam.up.set(normal).rotate(cam.direction, -9f);
        cam.normalizeUp();
        cam.near = .012f;
        cam.fov = 71f;
        cam.update();
        var background = state.rules.planetBackground;
        background.camPos.set(cam.position).sub(planet.position);
        background.camUp.set(cam.up);
        background.camDir.set(cam.direction);
    }

    private void end() {
        if (!active) return;
        var cam = renderer.planets.cam;
        cam.position.set(position);
        cam.direction.set(direction);
        cam.up.set(up);
        cam.near = near;
        cam.fov = fov;
        cam.update();
        active = false;
    }
}
