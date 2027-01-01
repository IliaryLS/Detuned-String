package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Gl;
import arc.graphics.gl.FrameBuffer;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec3;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Table;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Items;
import mindustry.content.Planets;
import mindustry.core.GameState;
import mindustry.game.EventType;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.io.SaveIO;
import mindustry.type.Planet;
import mindustry.type.Sector;
import mindustry.ui.dialogs.PlanetDialog;

import static mindustry.Vars.*;

/** A completed city in a private profile, followed by the stock launch dialogs and a real power grid. */
public class SkyRingHubUiTest extends ClientLauncher {
    private static final int width = 1600, height = 1060;
    private static Fi dir;
    private Sector hub, city;
    private Planet planet;
    private PlanetDialog dialog;
    private int frame, landed, captures;
    private Mat3D orbit;
    private UiEphemeris sky;
    private FrameBuffer unlit;
    private byte[] before;
    private boolean closeup;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = width;
        cfg.height = height;
        new SdlApplication(new SkyRingHubUiTest(), cfg);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private boolean canPlay() throws Exception {
        var method = PlanetDialog.class.getDeclaredMethod("canPlaySector", Sector.class);
        method.setAccessible(true);
        return (boolean)method.invoke(dialog, hub);
    }

    private void setupCampaign() throws Exception {
        check(dataDirectory.file().getCanonicalFile().equals(dir.child("game").file().getCanonicalFile()),
            "hub test requires an isolated campaign profile");
        Core.settings.put("detach-camera", true);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("skipcoreanimation", true);
        Core.settings.put("screenshake", 0);
        Core.settings.put("fpscap", 0);
        Time.setDeltaProvider(() -> 1f);
        var loader = mods.locateMod("detuned-string").loader;
        sky = new UiEphemeris();
        sky.setDay(0d);
        // Keep the orbit fixed while the native power grid and repair timer continue to tick.
        Events.run(EventType.Trigger.preDraw, sky::apply);
        orbit = (Mat3D)loader.loadClass("detunedstring.world.planet.SkyRingLayout")
            .getMethod("orientation", double.class, Mat3D.class).invoke(null, 0d, new Mat3D());
        dialog = ui.planet;
        hub = content.sector("detuned-string-sky-ring-hub").sector;
        city = content.sector("detuned-string-everlasting-city").sector;
        planet = hub.planet;
        if (hub.save != null) hub.save.delete();
        hub.save = null; // SaveSlot.delete() leaves the in-memory sector reference in place.
        hub.clearInfo();
        hub.preset.clearUnlock();
        city.preset.unlock();
        city.save = control.saves.new SaveSlot(control.saves.getSectorFile(city));
        // CampaignCompleteDialog totals timePlayed on the first victory in a fresh profile.
        city.save.meta = SaveIO.getMeta(city.preset.generator.map.file);
        city.info.hasCore = true;
        city.info.waves = city.info.attack = false;
        city.info.items.add(Items.copper, 4000);
        city.info.items.add(Items.lead, 4000);
        dialog.state.planet = planet;
        dialog.mode = PlanetDialog.Mode.look;
        check(!canPlay(), "hub accessible before city capture");
        city.info.wasCaptured = true;
        Events.fire(new EventType.SectorCaptureEvent(city, true));
        check(hub.preset.unlocked() && canPlay(), "city capture did not open a launch route");
        Events.on(EventType.SectorCaptureEvent.class, e -> {
            if (e.sector == hub) captures++;
        });
        Events.run(EventType.Trigger.universeDrawBegin, this::focus);
        before = detail("offline");
        hub.info.shown = true;
        dialog.show();
        dialog.viewPlanet(planet, false);
        dialog.state.zoom = dialog.zoom = .66f;
        Mat3D.rot(dialog.state.camPos.set(.38f, 1.6f, -.12f), orbit);
    }

    private void select() throws Exception {
        var cam = renderer.planets.cam;
        Vec3 mark = planet.project(hub, cam, new Vec3());
        System.out.println("[HUB] projected " + mark + " alpha " + dialog.state.uiAlpha);
        check(mark.x > 0 && mark.x < width && mark.y > 0 && mark.y < height, "off-screen hub");
        var ray = cam.getPickRay(mark.x, mark.y);
        check(planet.getSector(ray, 1.17f * planet.radius) == hub, "ring pick missed");
        dialog.mode = PlanetDialog.Mode.planetLaunch;
        check(planet.getSector(ray, 1.17f * planet.radius) != hub, "accelerator can pick hub");
        dialog.mode = PlanetDialog.Mode.look;
        Vec3 back = planet.lookAt(hub, new Vec3());
        ray.origin.set(planet.position).sub(back, 4f);
        ray.direction.set(back);
        check(planet.getSector(ray, 1.17f * planet.radius) != hub, "picked through globe");
        check(canPlay(), "no launch route from menu");
        choosePlanet(Planets.erekir);
        choosePlanet(planet);
        // The two systems share a coordinate origin. Reproduce a projected overlap
        // without depending on the vanilla campaign clock or the user's save.
        int x = Math.round(mark.x), y = Math.round(mark.y);
        Vec3 saved = Planets.erekir.position.cpy();
        String lastPlanet = Core.settings.getString("lastplanet", "");
        try {
            ray = cam.getPickRay(x, y);
            Planets.erekir.position.set(ray.origin).add(ray.direction, 5f);
            check(dialog.getHoverPlanet(x, y) == Planets.erekir, "missing cross-system overlap fixture");
            dialog.hovered = planet.getSector(ray, 1.17f * planet.radius);
            check(dialog.hovered == hub, "cursor missed the hub");
            Core.scene.touchDown(x, y, 0, KeyCode.mouseLeft);
            Core.scene.touchUp(x, y, 0, KeyCode.mouseLeft);
            check(dialog.state.planet == planet, "invisible Erekir stole the orbital tap");
            check(lastPlanet.equals(Core.settings.getString("lastplanet", "")), "tap changed the saved planet");
            check(dialog.selected == hub, "orbital tap did not select the hub");
        } finally {
            Planets.erekir.position.set(saved);
        }
        System.out.println("[PASS] Ring tap selects the hub despite an overlapping invisible Erekir");
    }

    private void choosePlanet(Planet target) {
        TextButton button = dialog.find(e -> e instanceof TextButton t && target.localizedName.contentEquals(t.getText()));
        check(button != null, "missing planet button " + target.name);
        button.fireClick();
        check(dialog.state.planet == target, "planet list failed to switch to " + target.name);
    }

    private void click(Table table, String key) {
        TextButton button = table.find(e -> e instanceof TextButton t && Core.bundle.get(key).contentEquals(t.getText()));
        check(button != null && !button.isDisabled(), "missing or disabled " + key);
        button.fireClick();
    }

    // Keep both light measurements at exactly the same pose and animation phase.
    private void focus() {
        if (!closeup) return;
        float c = Mathf.cosDeg(22f), s = Mathf.sinDeg(22f);
        var cam = renderer.planets.cam;
        Vec3 target = Mat3D.rot(new Vec3(c, 0f, s), orbit).scl(1.435f).add(planet.position);
        cam.near = .025f;
        Mat3D.rot(cam.position.set(.32f * c - .29f * s, .46f, .32f * s + .29f * c), orbit).add(target);
        Mat3D.rot(cam.up.set(Vec3.Y), orbit);
        cam.lookAt(target);
        cam.update();
    }

    private byte[] detail(String name) {
        var cam = renderer.planets.cam;
        float near = cam.near, time = Time.globalTime;
        PlanetParams params = new PlanetParams();
        params.planet = planet;
        params.alwaysDrawAtmosphere = true;
        params.drawUi = false;
        try {
            closeup = true;
            Time.globalTime = 0;
            renderer.planets.render(params);
            check(Gl.getError() == Gl.noError, "GL error during hub closeup");
            ScreenUtils.saveScreenshot(dir.child(name + ".png"));
            return ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        } finally {
            cam.near = near;
            closeup = false;
            Time.globalTime = time;
        }
    }

    private void reload() {
        check(hub.isCaptured() && captures == 1, "stable supply failed to capture once");
        check(renderer.backgroundBuffer != null && renderer.backgroundBuffer != unlit, "stale offline backdrop");
        check(world.build(82, 71).power.status >= .99f, "outboard lights offline");
        hub.save.save();
        logic.reset();
        hub.loadInfo();
        check(hub.isCaptured(), "campaign lost restoration after leaving");
        hub.save.load();
        check(state.getSector() == hub && hub.isCaptured() && captures == 1, "lost hub on reload");
        sky.setDay(0d);
        byte[] after = detail("online");
        int hubPixels = 0, feederPixels = 0;
        for (int i = 0; i < after.length; i += 4) {
            int r = after[i] & 255, g = after[i + 1] & 255, b = after[i + 2] & 255;
            if (r - (before[i] & 255) > 60 && r > 145 && g > b + 25) {
                if (i / 4 % width < width * .36f) hubPixels++;
                else feederPixels++;
            }
        }
        System.out.printf("[HUB] restored amber pixels hub=%d line=%d%n", hubPixels, feederPixels);
        check(hubPixels > 300 && feederPixels > 300, "hub or power line remained dark");
        state.set(GameState.State.playing);
        renderer.setScale(1f);
        ui.hudfrag.shown = false;
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded || ++frame < 12) return;
            if (frame == 12) setupCampaign();
            if (frame == 75) select();
            if (frame == 90) {
                ScreenUtils.saveScreenshot(dir.child("orbit.png"));
                click(dialog.sectorTop, "sectors.launch");
            }
            if (frame == 110) {
                // Observe a bright side transit during gameplay, then return to the original orbit.
                sky.setDay(.055d);
                click(dialog.loadouts.buttons, "launch.text");
            }
            check(frame < 1000, "timed out waiting for orbital landing");
            if (state.getSector() != hub || !state.isPlaying()) return;
            Core.camera.position.set(72 * tilesize, 72 * tilesize);
            if (++landed == 1) renderer.setScale(1f);
            if (landed == 105) {
                check(!hub.isCaptured() && world.build(84, 72).power.status < .99f, "already powered on landing");
                unlit = renderer.backgroundBuffer;
                var background = state.rules.planetBackground;
                check(background.planet == planet && background.camPos.len() < 1.6f && background.camPos.len() > 1.4f &&
                    Math.abs(background.camDir.dot(background.camPos)) < 1.25f, "camera must look along the ring from above the hub");
                ui.hudfrag.shown = false;
            }
            if (landed == 215) {
                ScreenUtils.saveScreenshot(dir.child("decks.png"));
                ui.hudfrag.shown = true;
            }
            if (landed == 225) {
                var relay = world.build(76, 72);
                relay.onConfigureBuildTapped(relay);
                renderer.setScale(3f);
            }
            if (landed == 395) {
                check(!hub.isCaptured() && world.build(84, 72).power.status >= .99f, "invalid recovery timing");
                ScreenUtils.saveScreenshot(dir.child("repair.png"));
            }
            if (landed == 425) {
                renderer.setScale(1f);
                ui.hudfrag.shown = false;
            }
            if (landed == 565) {
                ScreenUtils.saveScreenshot(dir.child("restored.png"));
                reload();
            }
            if (landed == 650) {
                check(hub.isCaptured() && captures == 1, "repair repeated on reload");
                ScreenUtils.saveScreenshot(dir.child("night.png"));
                System.out.println("[PASS] Orbital selection, native launch, power network, save and restoration lighting");
                System.exit(0);
            }
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
