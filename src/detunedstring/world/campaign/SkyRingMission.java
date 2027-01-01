package detunedstring.world.campaign;

import arc.Core;
import arc.Events;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.util.Time;
import detunedstring.content.DetunedSectors;
import detunedstring.graphics.g3d.SkyRingBackdrop;
import mindustry.game.EventType;
import mindustry.game.MapObjectives;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.graphics.g3d.PlanetGrid;
import mindustry.type.Planet;
import mindustry.type.Sector;
import mindustry.type.SectorPreset;

import static detunedstring.world.campaign.SkyRingHubGenerator.*;
import static mindustry.Vars.*;

/** Peaceful orbital reconstruction. Capture and its persistence belong to the campaign host. */
public final class SkyRingMission {
    // Slots 0..91 are the surface grid. Never move an existing save or manufacture a surface hex.
    public static final int sectorId = 92;
    private static final String flag = "detuned-string-hub-online";
    private static final float duration = 5f * 60f;
    private static float stable;

    private SkyRingMission() {}

    public static SectorPreset create(Planet chorda) {
        if (chorda.sectors.size != sectorId) throw new IllegalStateException("Chorda sector 92 must follow the surface grid");
        // Arc JSON serializes anonymous subclasses with the stock Sector serializer.
        chorda.sectors.add(new Sector(chorda, new PlanetGrid.Ptile(sectorId, 0)) {
            @Override public int getSize() { return SkyRingHubGenerator.size; }
            @Override public boolean hasEnemyBase() { return false; }
            @Override public float getLight() { return 1f; }

            @Override public boolean isCaptured() {
                // A normal campaign sector with neither waves nor enemy cores counts as captured
                // upon landing. This one needs the actual SectorCaptureEvent.
                return info.wasCaptured && (hasBase() || isBeingPlayed());
            }
        });
        return new SectorPreset("sky-ring-hub", null) {
            {
                generator = new SkyRingHubGenerator(this);
                initialize(chorda, sectorId, true);
                difficulty = 1;
                addStartingItems = true;
                noLighting = true;
                overrideLaunchDefaults = true;
                allowLaunchLoadout = allowLaunchSchematics = false;
                rules = r -> {
                    SkyRingHubGenerator.rules(r);
                    r.objectives.add(new MapObjectives.FlagObjective(flag, "@detuned-string.hub.objective")
                        .markers(new MapObjectives.PointMarker(relayX * tilesize, relayY * tilesize, 2.5f, 3f, Pal.accent)));
                };
            }

            @Override public void loadIcon() {
                super.loadIcon();
                if (Icon.power != null) uiIcon = fullIcon = Icon.power.getRegion();
            }
        };
    }

    public static boolean repaired() {
        return DetunedSectors.skyRingHub != null && DetunedSectors.skyRingHub.sector.isCaptured();
    }

    public static boolean inHub() {
        return DetunedSectors.skyRingHub != null && state.rules.sector == DetunedSectors.skyRingHub.sector;
    }

    public static void registerEvents() {
        Events.on(EventType.SectorCaptureEvent.class, e -> {
            if (e.sector == null || DetunedSectors.skyRingHub == null) return;
            if (!net.client() && e.sector == DetunedSectors.everlastingCity.sector) DetunedSectors.skyRingHub.unlock();
            if (e.sector == DetunedSectors.skyRingHub.sector && !headless && ui != null) {
                // Backgrounds are cached until world load or resize. Refresh once on repair.
                if (inHub() && renderer.backgroundBuffer != null) {
                    renderer.backgroundBuffer.dispose();
                    renderer.backgroundBuffer = null;
                }
                ui.hudfrag.showToast(Core.bundle.get("detuned-string.hub.restored"));
            }
        });
        Events.on(EventType.ClientLoadEvent.class, e -> {
            // Include campaigns that completed the city before the orbital sector existed.
            Sector city = DetunedSectors.everlastingCity.sector;
            if (city.hasBase() && city.isCaptured()) DetunedSectors.skyRingHub.unlock();
        });
        Events.on(EventType.WorldLoadEvent.class, e -> stable = 0f);
        Events.on(EventType.ResetEvent.class, e -> stable = 0f);
        Events.run(EventType.Trigger.beforeGameUpdate, SkyRingMission::protectEquipment);
        Events.run(EventType.Trigger.update, SkyRingMission::update);
        if (!headless) {
            Events.run(EventType.Trigger.drawOver, SkyRingMission::drawProgress);
            SkyRingBackdrop.register();
        }
    }

    private static boolean active() {
        return state.isGame() && !state.gameOver && inHub() && !state.rules.sector.info.wasCaptured;
    }

    private static void protectEquipment() {
        if (!active()) return;
        boolean notify = false;
        for (var unit : Groups.unit) {
            if (unit.team != state.rules.defaultTeam || unit.plans == null) continue;
            for (int i = unit.plans.size - 1; i >= 0; i--) {
                var plan = unit.plans.get(i);
                if (!plan.breaking || !repairEquipment(plan.x, plan.y)) continue;
                unit.plans.removeIndex(i);
                if (!headless && player.unit() == unit) notify = true;
            }
        }
        if (notify) ui.showInfoFade("@detuned-string.hub.protected");
    }

    private static void update() {
        if (!active() || state.isPaused()) return;
        if (state.rules.defaultTeam.core() == null || !powered()) {
            stable = 0f;
            return;
        }
        stable = Math.min(duration, stable + Time.delta);
        if (stable < duration || net.client()) return;
        Call.setFlag(flag, true);
        Call.sectorCapture();
        if (headless) state.rules.sector.saveInfo();
        stable = 0f;
    }

    private static void drawProgress() {
        if (!active() || stable <= 0f) return;
        float z = Draw.z();
        Draw.z(Layer.overlayUI);
        Lines.stroke(2f, Pal.accent);
        Lines.arc(targetX * tilesize, targetY * tilesize, 2.7f * tilesize, stable / duration, 90f);
        Draw.reset();
        Draw.z(z);
    }
}
