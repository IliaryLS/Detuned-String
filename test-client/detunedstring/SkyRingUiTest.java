package detunedstring;

import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Gl;
import arc.graphics.Mesh;
import arc.graphics.Pixmap;
import arc.graphics.Texture;
import arc.math.Mathf;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import arc.util.Reflect;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.game.EventType.Trigger;
import mindustry.graphics.Shaders;
import mindustry.graphics.g3d.GenericMesh;
import mindustry.graphics.g3d.MultiMesh;
import mindustry.graphics.g3d.PlanetMesh;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.type.Planet;
import mindustry.type.Sector;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static mindustry.Vars.*;

/** Render the installed mod in the stock campaign renderer, including its depth and bloom passes. */
public class SkyRingUiTest extends ClientLauncher {
    private static final int width = 1600, height = 1060;
    private static Fi dir;
    private final PlanetParams view = new PlanetParams();
    private final Vec3 target = new Vec3(), eye = new Vec3(), north = new Vec3();
    private int frames;
    private Planet chorda;
    private Field shadows;
    private UiEphemeris sky;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = width;
        cfg.height = height;
        new SdlApplication(new SkyRingUiTest(), cfg);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private byte[] render(String name) {
        renderer.planets.render(view);
        int error = Gl.getError();
        check(error == Gl.noError, "Planet renderer GL error " + error + " in " + name);
        if (name != null) ScreenUtils.saveScreenshot(dir.child(name + ".png"));
        return ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
    }

    private byte[] withoutRing() {
        // Leave the globe, cloud meshes, skybox, moons and solar illumination untouched.
        GenericMesh[] layers = Reflect.get(MultiMesh.class, chorda.mesh, "meshes");
        GenericMesh ring = layers[1];
        check(Reflect.get(PlanetMesh.class, ring, "shader") != Shaders.planet, "ring shader fell back to vanilla");
        try {
            layers[1] = new MultiMesh();
            return render(null);
        } finally {
            layers[1] = ring;
        }
    }

    private static int brightness(byte[] pixels, int i) {
        return (pixels[i] & 255) + (pixels[i + 1] & 255) + (pixels[i + 2] & 255);
    }

    private void pole(Mat3D orbit) {
        view.zoom = .87f;
        Mat3D.rot(view.camPos.set(Vec3.Y), orbit);
        byte[] ring = render("sky-ring-pole"), bare = withoutRing();
        Vec3 pos = new Vec3();
        int solid = 0, gap = 0;
        // Equal angular windows through all three tiers. Allow detached panels in the break.
        for (int window = 0; window < 2; window++) {
            for (int angle = 0; angle < 20; angle++) {
                float a = (window == 0 ? 130 : 49) + angle;
                for (int j = 0; j < 42; j++) {
                    float r = (1.33f + .005f * j) * chorda.radius;
                    Mat3D.rot(pos.set(Mathf.cosDeg(a) * r, 0f, Mathf.sinDeg(a) * r), orbit).add(chorda.position);
                    renderer.planets.cam.project(pos, 0, 0, width, height);
                    int i = ((int)pos.y * width + (int)pos.x) * 4;
                    if (Math.abs(brightness(ring, i) - brightness(bare, i)) > 24) {
                        if (window == 0) solid++;
                        else gap++;
                    }
                }
            }
        }
        System.out.printf("[RING] intact=%d fracture=%d%n", solid, gap);
        check(solid > 200 && gap * 3 < solid, "missing ring tiers or obstructed main fracture");
    }

    private void night() {
        view.zoom = .62f;
        view.camPos.set(1f, .57f, .71f);
        byte[] ring = render("sky-ring-night"), bare = withoutRing();
        int gold = 0, cyan = 0;
        for (int i = 0; i < ring.length; i += 4) {
            if (brightness(ring, i) - brightness(bare, i) < 45) continue;
            int r = ring[i] & 255, g = ring[i + 1] & 255, b = ring[i + 2] & 255;
            if (r > 140 && r > g + 10 && g > b + 22) gold++;
            if (b > 115 && g > r + 26 && b > r + 36) cyan++;
        }
        System.out.printf("[RING] gold=%d cyan=%d%n", gold, cyan);
        check(gold > 25 && cyan > 25, "missing power and tidal circuit lights");
    }

    private int daylight(int day, float elevation, float yaw, boolean clouds) throws IllegalAccessException {
        sky.setDay(day);
        view.zoom = .51f;
        // v160.8 hides the selected planet's clouds when the sector UI reaches full opacity.
        view.uiAlpha = clouds ? 0f : 1f;
        view.camPos.set(content.planet("detuned-string-yaoyang").position).sub(chorda.position).nor().rotate(Vec3.Y, yaw);
        view.camPos.y = elevation;
        byte[] shade = render("sky-ring-day-" + day);
        shadows.setBoolean(null, false);
        byte[] clear = render("sky-ring-day-" + day + "-off");
        shadows.setBoolean(null, true);
        // Count only the interior of the disc, excluding the atmosphere and background.
        int dark = 0, bright = 0;
        int radius = (int)(.8 * height * .5 / Math.tan(Math.toRadians(renderer.planets.cam.fov * .5))
            * chorda.radius / view.camPos.len());
        for (int y = -radius; y <= radius; y++) for (int x = -radius; x <= radius; x++) {
            if (x * x + y * y > radius * radius) continue;
            int i = ((height / 2 + y) * width + width / 2 + x) * 4;
            int loss = brightness(clear, i) - brightness(shade, i);
            if (loss > 12) dark++;
            if (loss < -12) bright++;
        }
        System.out.printf("[RING] day=%d darkened=%d brightened=%d%n", day, dark, bright);
        check(dark < radius * radius * 1.5, "shadow covered most of the disc");
        return dark - bright;
    }

    // Same two single-star transits as WaterUiTest. Look straight down at the sector so the
    // camera stays on its side of the orbital plane and the foreground ring cannot mask it.
    private void shoal(Class<?> layout, boolean primary) throws ReflectiveOperationException {
        Sector sector = chorda.sectors.get(2);
        double day = (primary ? 91 : 734) / 144d;
        sky.setDay(day);
        Vec2 pair = new Vec2();
        layout.getMethod("transmissionAt", Sector.class, double.class, Vec2.class)
            .invoke(null, sector, day, pair);
        check(pair.epsilonEquals(primary ? .08f : 1f, primary ? 1f : .08f, .01f), "shoal transit " + pair);

        view.uiAlpha = 1f;
        view.zoom = .32f;
        Vec3 normal = Mat3D.rot(sector.tile.v.cpy().nor(), chorda.getTransform(new Mat3D()));
        view.camPos.set(normal);
        String name = primary ? "chorda-ring-yaoyang" : "chorda-ring-chaoyang";
        byte[] shade = render(name);
        shadows.setBoolean(null, false);
        byte[] clear = render(name + "-off");
        shadows.setBoolean(null, true);
        Vec3 point = renderer.planets.cam.project(normal.scl(chorda.radius).add(chorda.position), 0, 0, width, height);
        // Thin outer-panel shadow. The projected centre lies between the four nearest pixels.
        int cx = Math.round(point.x), cy = Math.round(point.y);
        float[] ratio = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            int before = 0, after = 0;
            for (int y = cy - 1; y <= cy; y++) for (int x = cx - 1; x <= cx; x++) {
                int i = (y * width + x) * 4 + channel;
                before += clear[i] & 255;
                after += shade[i] & 255;
            }
            ratio[channel] = (float)after / before;
        }
        float warmth = ratio[0] - ratio[2];
        System.out.printf("[RING] sector=%d day=%.5f pair=%s pixel=(%d,%d) green=%.3f warmth=%.3f%n",
            sector.id, day, pair, cx, cy, ratio[1], warmth);
        check(ratio[1] < .97f, "missing shadow over Eclipse Shoal");
        check(primary ? warmth < -.03f : warmth > .01f, "wrong star occluded over Eclipse Shoal");
    }

    // PlanetRenderer looks at the globe by default. For close-ups, move the camera after
    // setup and before the stock skybox, depth and bloom passes. Its default near plane is 1 R.
    private void focusBay() {
        var cam = renderer.planets.cam;
        cam.near = .025f;
        cam.position.set(eye);
        cam.up.set(north);
        cam.lookAt(target);
        cam.update();
        view.camPos.set(eye).sub(chorda.position);
        view.camUp.set(cam.up);
        view.camDir.set(cam.direction);
    }

    private void detail(Method orientation, String name, double day, float bearing, float outward, float rise, float along)
        throws ReflectiveOperationException {
        sky.setDay(day);
        Mat3D orbit = (Mat3D)orientation.invoke(null, day, new Mat3D());
        // Offset the eye in the bay's radial, normal and tangential directions, in planetary radii.
        float c = Mathf.cosDeg(bearing), s = Mathf.sinDeg(bearing);
        Mat3D.rot(target.set(c, 0f, s), orbit).scl(1.435f * chorda.radius).add(chorda.position);
        Mat3D.rot(eye.set(c * outward - s * along, rise, s * outward + c * along), orbit)
            .scl(chorda.radius).add(target);
        Mat3D.rot(north.set(Vec3.Y), orbit);
        byte[] ring = render("sky-ring-" + name), bare = withoutRing();
        int visible = 0, leftGold = 0, rightGold = 0;
        for (int i = 0; i < ring.length; i += 4) {
            if (Math.abs(brightness(ring, i) - brightness(bare, i)) <= 25) continue;
            visible++;
            int r = ring[i] & 255, g = ring[i + 1] & 255, b = ring[i + 2] & 255;
            if (r > 150 && g > 100 && r >= g && g > b + 22) {
                if (i / 4 % width < width / 2) leftGold++;
                else rightGold++;
            }
        }
        System.out.printf("[RING] %s visible=%d gold=(%d,%d)%n", name, visible, leftGold, rightGold);
        check(visible > width * height / 30, "clipped or missing " + name);
        if (name.equals("breach")) {
            check(leftGold > 25 && rightGold > 25, "missing light on one side of the breach");
            checkCall(ring, orbit);
        }
        if (name.equals("hub")) checkNearRim(ring, bare);
    }

    private void checkCall(byte[] before, Mat3D orbit) throws ReflectiveOperationException {
        // Age only the transient signal. Advancing globalTime would also move the debris and feeder lights.
        var ring = mods.locateMod("detuned-string").loader.loadClass("detunedstring.graphics.g3d.SkyRingMesh");
        Field start = ring.getDeclaredField("callStart");
        start.setAccessible(true);
        float saved = start.getFloat(null);
        try {
            ring.getMethod("pulseCall").invoke(null);
            float now = start.getFloat(null);
            check(now == Time.globalTime, "call did not start on the render clock");
            start.setFloat(null, now - 90f);
            byte[] peak = render("sky-ring-call");
            start.setFloat(null, now - 300f);
            byte[] tail = render(null);
            start.setFloat(null, now - 366f);
            byte[] after = render(null);
            // Sample around each projected radio mast instead of counting skybox or planet highlights.
            for (int bay : new int[]{9, 21}) {
                float a = (bay + .5f) * 3.75f;
                var pos = new Vec3(Mathf.cosDeg(a), 0f, Mathf.sinDeg(a)).scl(1.435f * chorda.radius);
                renderer.planets.cam.project(Mat3D.rot(pos, orbit).add(chorda.position), 0, 0, width, height);
                int cx = Math.round(pos.x), cy = Math.round(pos.y);
                check(cx >= 64 && cy >= 64 && cx < width - 64 && cy < height - 64, "terminal off screen");
                int lit = 0, power = 0, fading = 0, residual = 0;
                for (int y = cy - 64; y < cy + 64; y++) for (int x = cx - 64; x < cx + 64; x++) {
                    int i = (y * width + x) * 4;
                    int base = brightness(before, i), gain = brightness(peak, i) - base;
                    if (gain > 90) lit++;
                    power += Math.max(0, gain);
                    fading += Math.max(0, brightness(tail, i) - base);
                    residual += Math.abs(brightness(after, i) - base);
                }
                System.out.printf("[RING] call bay=%d lit=%d gain=%d tail=%d residual=%d%n",
                    bay, lit, power, fading, residual);
                check(lit > 500 && fading > power / 40 && fading < power / 2 && residual < power / 100,
                    "missing or persistent radio flash at bay " + bay);
            }
            System.out.println("[PASS] Both radio terminals brighten and fade to their original lighting");
        } finally {
            start.setFloat(null, saved);
        }
    }

    private void checkNearRim(byte[] ring, byte[] bare) {
        boolean previous = chorda.hasAtmosphere;
        try {
            chorda.hasAtmosphere = false;
            byte[] metal = render(null), globe = withoutRing();
            int overlap = 0, washedOut = 0;
            for (int i = 0; i < ring.length; i += 4) {
                // Find foreground metal in front of the bright limb, allowing some bloom spill.
                if (brightness(bare, i) - brightness(globe, i) < 120 ||
                    Math.abs(brightness(metal, i) - brightness(globe, i)) < 60) continue;
                overlap++;
                if (brightness(ring, i) - brightness(metal, i) > 80) washedOut++;
            }
            System.out.printf("[RING] near rim overlap=%d washed out=%d%n", overlap, washedOut);
            check(overlap > 1000 && washedOut * 8 < overlap, "atmosphere covers foreground metal");
        } finally {
            chorda.hasAtmosphere = previous;
        }
    }

    private void mountains() throws ReflectiveOperationException {
        GenericMesh[] layers = Reflect.get(MultiMesh.class, chorda.mesh, "meshes");
        Mesh mesh = Reflect.get(PlanetMesh.class, layers[0], "mesh");
        var vertices = mesh.getVerticesBuffer();
        int count = mesh.getNumVertices(), stride = mesh.getVertexSize() / Float.BYTES;
        int triangles = (mesh.getNumIndices() == 0 ? count : mesh.getNumIndices()) / 3;
        check(triangles == 87476, "expected subdivision 7 surface, got " + triangles + " triangles");
        Vec3 point = new Vec3(), site = new Vec3();
        float min = Float.MAX_VALUE, max = 0f;
        for (int i = 0; i < count * stride; i += stride) {
            point.set(vertices.get(i), vertices.get(i + 1), vertices.get(i + 2));
            float r = point.len();
            min = Math.min(min, r);
            if (r > max) {
                max = r;
                site.set(point);
            }
        }
        check(Math.abs(min - 1f) < .0001f && max > 1.10f && max < 1.12f, "sea or summit clipped");
        site.nor();
        check(Math.abs(1f + .2f * chorda.generator.getHeight(site) - max) < .0001f, "wrong peak displacement");
        view.uiAlpha = 1f;
        renderer.planets.cam.fov = 46f;
        sky.setDay(16d / 130d);
        Mat3D.rot(north.set(site), chorda.getTransform(new Mat3D()));
        Vec3 sun = content.planet("detuned-string-yaoyang").position.cpy().sub(chorda.position).nor();
        Vec3 tangent = sun.cpy().sub(north, sun.dot(north)).nor().rotate(north, -75f);
        eye.set(chorda.position).add(north, 1.39f).add(tangent, .91f);
        target.set(chorda.position).add(north, 1.0f);
        byte[] ridge = render("chorda-ridge");

        // Control render with identical RGB, geometry, face normals, stars and ring.
        // Clear just the relief channel and require a real cast shadow on the terrain.
        Object shader = Reflect.get(PlanetMesh.class, layers[0], "shader");
        check(shader.getClass().getName().endsWith(".RingShadowShader"), "vanilla surface lighting fallback");
        Texture terrain = Reflect.get(shader, "terrain");
        var factory = chorda.generator.getClass().getMethod("surfaceMap");
        Pixmap control = (Pixmap)factory.invoke(null);
        byte[] flat;
        try {
            for (int i = 3; i < control.pixels.capacity(); i += 4) control.pixels.put(i, (byte)0);
            terrain.draw(control);
            flat = render(null);
        } finally {
            control.dispose();
            Pixmap restored = (Pixmap)factory.invoke(null);
            terrain.draw(restored);
            restored.dispose();
        }
        int dark = 0, bright = 0;
        for (int i = 0; i < ridge.length; i += 4) {
            int loss = brightness(flat, i) - brightness(ridge, i);
            if (loss > 12) dark++;
            if (loss < -12) bright++;
        }
        System.out.printf("[TERRAIN] triangles=%d min=%.6f peak=%.6f cast=%d brightened=%d%n",
            triangles, min, max, dark, bright);
        check(dark > 500 && bright < dark / 10, "missing or inverted terrain shadows");
        System.out.println("[PASS] Chorda relief mesh, summit clearance and cast shadows");
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded || ++frames < 12) return;
            var mod = mods.locateMod("detuned-string");
            check(mod != null && !mod.hasContentErrors(), "missing or broken mod");
            chorda = content.planet("detuned-string-chorda");
            view.planet = chorda;
            view.uiAlpha = 0f;
            view.alwaysDrawAtmosphere = true;
            sky = new UiEphemeris();
            shadows = mod.loader.loadClass("detunedstring.graphics.g3d.RingShadowShader").getField("enabled");
            check(shadows.getBoolean(null), "ring shadows not enabled");
            var layout = mod.loader.loadClass("detunedstring.world.planet.SkyRingLayout");
            var orientation = layout.getMethod("orientation", double.class, Mat3D.class);
            sky.setDay(0);
            pole((Mat3D)orientation.invoke(null, 0d, new Mat3D()));
            night();
            int shadow = daylight(13, .52f, 23f, true);
            shadow = Math.max(shadow, daylight(50, -.47f, -26f, false));
            shadow = Math.max(shadow, daylight(112, .83f, 14f, true));
            check(shadow > 500, "no projected ring shadow on Chorda");
            System.out.println("[PASS] Chorda ring fracture, active lights and projected shadows");
            shoal(layout, true);
            shoal(layout, false);
            System.out.println("[PASS] Projected Eclipse Shoal transits match surface daylight for each sun");

            // Keep custom camera poses last so the campaign checks above use the unmodified camera.
            Events.run(Trigger.universeDrawBegin, this::focusBay);
            detail(orientation, "breach", .070d, 58.125f, .38f, .947f, .223f);
            detail(orientation, "fracture", .077d, 37.45f, .181f, .171f, .282f);
            detail(orientation, "hub", .015d, 182.25f, .133f, .16f, -.316f);
            detail(orientation, "truss", .059d, 301f, .13f, .167f, .348f);
            System.out.println("[PASS] Sky Ring rupture, beacon, hub and trusses visible at close range");
            mountains();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
