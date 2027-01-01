package detunedstring.graphics.g3d;

import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.g3d.Camera3D;
import arc.graphics.g3d.PlaneBatch3D;
import arc.graphics.g3d.VertexBatch3D;
import arc.math.Mathf;
import arc.math.geom.Mat3D;
import arc.math.geom.Ray;
import arc.math.geom.Vec3;
import arc.util.Time;
import detunedstring.content.DetunedSectors;
import detunedstring.world.campaign.SkyRingMission;
import detunedstring.world.planet.SkyRingLayout;
import detunedstring.world.planet.TidalEphemeris;
import mindustry.Vars;
import mindustry.graphics.Pal;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.type.Planet;
import mindustry.type.Sector;
import mindustry.ui.dialogs.PlanetDialog;

/** A moving map marker for the empty, non-geographic tile reserved for the ring. */
public final class SkyRingPicker {
    private final Planet planet;
    private final Vec3 center = new Vec3(), delta = new Vec3(), tmp = new Vec3();
    private final Vec3 right = new Vec3(), up = new Vec3();
    private final Vec3 a = new Vec3(), b = new Vec3(), c = new Vec3(), d = new Vec3();
    private final Mat3D transform = new Mat3D();
    private final Color tint = new Color();

    public SkyRingPicker(Planet planet) {
        this.planet = planet;
    }

    public Sector sector() {
        return DetunedSectors.skyRingHub == null ? null : DetunedSectors.skyRingHub.sector;
    }

    public Vec3 relative(Vec3 out) {
        return SkyRingLayout.hubPosition(TidalEphemeris.currentEpochDays(), out).scl(planet.radius);
    }

    private boolean allowed() {
        Sector hub = sector();
        if (hub == null) return false;
        PlanetDialog dialog = Vars.ui == null ? null : Vars.ui.planet;
        if (dialog == null) return true;
        if (dialog.isShown() && dialog.state.planet == planet &&
            (!dialog.state.drawUi || dialog.state.uiAlpha <= .02f)) return false;
        return dialog.mode == PlanetDialog.Mode.look || dialog.mode == PlanetDialog.Mode.select
            && dialog.launchSector != null && dialog.launchSector.planet == planet && hub.hasBase();
    }

    private boolean occulted(Vec3 eye, Planet body) {
        float t = Mathf.clamp(tmp.set(body.position).sub(eye).dot(delta) / delta.len2());
        return tmp.sub(delta, t).len2() <= body.radius * body.radius;
    }

    private boolean visible(Vec3 eye) {
        relative(center).add(planet.position);
        delta.set(center).sub(eye);
        if (delta.isZero() || occulted(eye, planet)) return false;
        for (int i = 0; i < planet.children.size; i++) {
            Planet moon = planet.children.get(i);
            if (moon.visible() && occulted(eye, moon)) return false;
        }
        return true;
    }

    private float markerRadius(Camera3D cam) {
        float body = .08f * planet.radius;
        if (cam == null || cam.height <= 0f || cam.projection.val[Mat3D.M11] <= 0f) return body;
        float depth = tmp.set(center).sub(cam.position).dot(cam.direction);
        float pixel = 2f * depth / (cam.height * cam.projection.val[Mat3D.M11]);
        return Math.max(body, pixel * (Vars.mobile ? 22f : 14f));
    }

    /** Called before the stock 1.17 R grid pick, including rays that miss the globe entirely. */
    public boolean hit(Ray ray) {
        if (!allowed() || !visible(ray.origin)) return false;
        float distance = delta.dot(ray.direction);
        if (distance <= 0f) return false;
        Camera3D cam = Vars.renderer == null || Vars.renderer.planets == null ? null : Vars.renderer.planets.cam;
        float size = markerRadius(cam);
        return delta.sub(ray.direction, distance).len2() <= size * size;
    }

    private void billboard(Camera3D cam) {
        // Move towards the eye along the same pick ray to clear the antenna and upper deck.
        center.sub(delta.nor(), .085f * planet.radius);
        right.set(cam.direction).crs(cam.up).nor();
        up.set(right).crs(cam.direction).nor();
    }

    /** Project the vanilla sector, lock or user-selected icon on the same face as the brackets. */
    public void plane(PlaneBatch3D plane) {
        Camera3D cam = Vars.renderer.planets.cam;
        if (!allowed() || !visible(cam.position)) {
            plane.setPlane(planet.position, Vec3.Zero, Vec3.Zero);
            return;
        }
        billboard(cam);
        plane.setPlane(center, up, right);
    }

    public void draw(VertexBatch3D batch, Camera3D cam, PlanetParams params) {
        if (!(params.renderer instanceof PlanetDialog dialog) || !allowed() || !visible(cam.position)) return;
        Sector hub = sector();
        boolean selected = dialog.selected == hub, hover = dialog.hovered == hub;
        float size = markerRadius(cam);
        billboard(cam);
        // renderSectors already applied the planet's spin. Convert the billboard back to local space.
        planet.getTransform(transform);
        Mat3D.unrotate(center.sub(planet.position), transform);
        Mat3D.unrotate(right, transform);
        Mat3D.unrotate(up, transform);
        float alpha = params.uiAlpha;
        float radius = size * (selected ? 1.13f : hover ? 1.07f : 1f);
        Color color = selected || hover ? Pal.accent : SkyRingMission.repaired() ? Pal.heal :
            hub.preset.locked() ? Color.lightGray : Pal.accent;
        for (int i = 0; i < 8; i++) {
            float angle = i * 45f + 22.5f;
            boolean bright = selected || hover || i % 2 == 0;
            tint.set(color).a(alpha * (bright ? 1f : .45f));
            float start = angle + (selected ? 1f : 4f), end = angle + (selected ? 44f : 41f);
            float inner = radius * (bright ? .86f : .92f);
            batch.quad(point(a, start, radius), point(b, end, radius),
                point(c, end, inner), point(d, start, inner), tint);
        }
        batch.flush(Gl.triangles);
    }

    private Vec3 point(Vec3 out, float angle, float radius) {
        return out.set(center).add(right, radius * Mathf.cosDeg(angle)).add(up, radius * Mathf.sinDeg(angle));
    }

    /** The stock arc always clamps both ends to the ground. Only handle routes involving the hub. */
    public boolean route(VertexBatch3D batch, Vec3 source, Vec3 target, Color from, Color to,
                         float length, float timeScale, int count, float width) {
        Sector hub = sector();
        if (hub == null || source != hub.tile.v && target != hub.tile.v) return false;
        if (!allowed() || source == target) return true;
        Mat3D.unrotate(relative(center), planet.getTransform(transform));
        // Native routes animate from b towards a. Follow the great circle at increasing altitude.
        a.set(target == hub.tile.v ? center : target);
        b.set(source == hub.tile.v ? center : source);
        float r0 = target == hub.tile.v ? center.len() : 1.17f * planet.radius;
        float r1 = source == hub.tile.v ? center.len() : 1.17f * planet.radius;
        a.nor();
        b.nor();
        float dot = Mathf.clamp(a.dot(b), -1f, 1f);
        float angle = (float)Math.acos(dot);
        b.sub(a, dot);
        if (b.isZero(.0001f)) b.set(a).crs(Math.abs(a.y) < .9f ? Vec3.Y : Vec3.X);
        b.nor();
        right.set(a).crs(b).setLength(width);
        for (int i = 0; i <= count; i++) {
            float t = (float)i / count;
            float altitude = Mathf.lerp(r0, r1, t) + planet.radius * length * .32f * Mathf.sin(t * Mathf.PI);
            c.set(a).scl(Mathf.cos(t * angle)).add(b, Mathf.sin(t * angle)).scl(altitude);
            tint.set(from).lerp(to, (t + Time.globalTime / timeScale) % 1f);
            if (width > 0f) {
                batch.vertex(d.set(c).add(right), tint);
                batch.vertex(d.set(c).sub(right), tint);
            } else {
                batch.vertex(c, tint);
            }
        }
        if (width > 0f) Gl.disable(Gl.cullFace);
        batch.flush(width > 0f ? Gl.triangleStrip : Gl.lineStrip);
        if (width > 0f) Gl.enable(Gl.cullFace);
        return true;
    }
}
