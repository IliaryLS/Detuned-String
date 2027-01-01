package detunedstring.ui;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.g2d.Draw;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.math.geom.Vec3;
import arc.scene.Element;
import arc.scene.event.ElementGestureListener;
import arc.scene.event.InputEvent;
import detunedstring.world.campaign.SeaChart;
import detunedstring.world.campaign.SeaRaids;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.graphics.g3d.PlanetRenderer;
import mindustry.type.Planet;
import mindustry.type.Sector;

import java.util.List;

import static mindustry.Vars.renderer;

/** Draw with the stock renderer, but keep picks out of PlanetDialog's core-launch listener. */
final class FleetMap extends Element implements PlanetRenderer.PlanetInterfaceRenderer {
    private final PlanetRenderer planets = renderer.planets;
    private final PlanetParams view = new PlanetParams();
    private final Color tint = new Color();
    final SeaChart chart;
    Sector target, hover, stop;
    boolean fixed;
    List<Sector> path = List.of();

    FleetMap(SeaChart chart) {
        this.chart = chart;
        view.planet = chart.origin.planet;
        view.renderer = this;
        view.drawUi = true;
        view.zoom = .73f;
        focus(chart.origin);
        scrolled(amount -> zoomTo(view.zoom + amount * .1f));
        addListener(new ElementGestureListener() {
            float startZoom;

            @Override public void touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                startZoom = view.zoom;
            }

            @Override public void zoom(InputEvent event, float initial, float distance) {
                if (distance > 0f) zoomTo(startZoom * initial / distance);
            }

            @Override public void pan(InputEvent event, float x, float y, float dx, float dy) {
                if (Core.input.getTouches() > 1) return;
                orbit(dx, dy);
            }

            @Override public void tap(InputEvent event, float x, float y, int count, KeyCode button) {
                if (fixed || button != KeyCode.mouseLeft) return;
                Vec2 p = Core.scene.getViewport().project(new Vec2(event.stageX, event.stageY));
                Sector hit = view.planet.getSector(planets.cam.getPickRay(p.x, p.y), PlanetRenderer.outlineRad * view.planet.radius);
                if (hit != null) select(hit);
            }
        });
    }

    private void zoomTo(float zoom) {
        view.zoom = Mathf.clamp(zoom, view.planet.minZoom, Math.min(1.6f, view.planet.maxZoom));
    }

    private void orbit(float dx, float dy) {
        // Dragging the globe up moves the camera south. Keep a degree of clearance
        // from the renderer's Y-up axis, even when focusing a polar sector.
        Vec3 pos = view.camPos;
        double longitude = Math.atan2(pos.z, pos.x) + Math.toRadians(dx * .1f);
        float latitude = (float)Math.toDegrees(Math.atan2(pos.y, Math.hypot(pos.x, pos.z)));
        double pitch = Math.toRadians(Mathf.clamp(latitude - dy * .1f, -89f, 89f));
        double radius = Math.cos(pitch);
        pos.set((float)(radius * Math.cos(longitude)), (float)Math.sin(pitch), (float)(radius * Math.sin(longitude)));
    }

    void focus(Sector sector) {
        if (sector == null || sector.tile.tiles.length == 0) return;
        view.planet.lookAt(sector, view.camPos);
        orbit(0f, 0f);
    }

    void select(Sector sector) {
        target = sector;
        path = chart.route(sector);
        stop = chart.firstStop(path);
    }

    @Override public void draw() {
        planets.render(view);
    }

    @Override public void renderSectors(Planet planet) {
        hover = null;
        if (hasMouse()) {
            requestScroll();
            hover = planet.getSector(planets.cam.getMouseRay(), PlanetRenderer.outlineRad * planet.radius);
        }
        for (Sector s : planet.sectors) {
            switch (chart.kind(s)) {
                case base -> planets.drawSelection(s, Pal.accent, .025f, -.001f);
                case passage -> planets.drawSelection(s, Pal.heal, .02f, -.001f);
                case land, locked -> planets.fill(s, tint.set(Color.black).a(.54f), -.002f);
                case unknown -> planets.drawSelection(s, tint.set(Color.white).a(s.preset == null ? .2f : .9f),
                    s.preset == null ? .003f : .018f, -.001f);
            }
        }
        if (hover != null) planets.fill(hover, tint.set(Color.sky).a(.22f), -.001f);
        if (target != null) {
            Color color = path.isEmpty() ? Pal.remove : Color.sky;
            planets.drawSelection(target, color, .035f, .002f);
            planets.drawBorders(target, color, .44f);
        }
        planets.batch.flush(Gl.triangles);
    }

    @Override public void renderOverProjections(Planet planet) {
        boolean later = false;
        for (int i = 1; i < path.size(); i++) {
            Sector from = path.get(i - 1), to = path.get(i);
            planets.drawArcLine(planet, from.tile.v, to.tile.v, later ? Color.sky : Pal.accent,
                Color.clear, .25f, 80f, 24, later ? .004f : .009f);
            if (to == stop) later = true;
        }
    }

    @Override public void renderProjections(Planet planet) {
        for (Sector s : planet.sectors) {
            if (chart.kind(s) == SeaChart.Kind.orbital) continue;
            boolean threatened = SeaRaids.threatened(s);
            var icon = threatened ? Icon.warningSmall : s == chart.origin ? Icon.units : chart.kind(s) == SeaChart.Kind.locked ? Icon.lock :
                s == stop ? Icon.commandRally : s == target && !path.isEmpty() ? Icon.map :
                s.hasBase() ? Icon.home : null;
            if (icon != null) planets.drawPlane(s, () -> {
                Draw.color(threatened ? Pal.remove : s == chart.origin || s == stop ? Pal.accent : Color.white);
                Draw.rect(icon.getRegion(), 0f, 0f, 17f, 17f);
                Draw.reset();
            });
        }
    }
}
