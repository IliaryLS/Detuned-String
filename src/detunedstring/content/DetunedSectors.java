package detunedstring.content;

import detunedstring.world.campaign.SkyRingMission;
import mindustry.type.Sector;
import mindustry.type.SectorPreset;

/**
 * Registers four surface sectors on Chorda (克罗多) and an orbital reconstruction site:
 * 1. Broken Moon Islands (碎月群岛) — Sector 41 (lon -115.0, lat +19.7, elev +82 m, NW coastal archipelago)
 * 2. After the Ebb       (退潮以后) — Sector 15 (lon  -90.0, lat +20.9, elev -84 m, flooded tidal bay east of #41)
 * 3. Eclipse Shoal       (蚀月沙洲) — Sector  2 (lon  +58.3, lat   0.0, elev -139 m, equatorial eclipse shoal)
 * 4. Everlasting City    (恒存城)   — Sector 63 (lon  -74.2, lat +40.1, elev +95 m, NW continent east bay)
 * 5. Sky Ring Hub       (天穹环枢纽) — Sector 92, outside the surface grid.
 *
 * Tech tree linkage onto the shared Serpulo / Chorda tree is wired in {@link DetunedTechTree#attach()}.
 */
public class DetunedSectors {
    public static SectorPreset brokenMoonIslands;
    public static SectorPreset afterTheEbb;
    public static SectorPreset eclipseShoal;
    public static SectorPreset everlastingCity;
    public static SectorPreset skyRingHub;

    public static void load() {
        ChordaSea.load();

        brokenMoonIslands = new SectorPreset("broken-moon-islands", DetunedPlanets.chorda, 41) {{
            alwaysUnlocked = false;
            captureWave = 0; // Attack sector. Only destroying the last enemy core ends the battle.
            difficulty = 2;
            // PlanetDialog rejects fixed loadouts for accelerator launches. Keep the core's cargo.
            addStartingItems = false;
            showSectorLandInfo = true;
        }};

        // A peaceful map is normally considered conquered on arrival. F1 owns this event.
        var chorda = DetunedPlanets.chorda;
        chorda.sectors.set(15, new Sector(chorda, chorda.sectors.get(15).tile) {
            @Override public boolean isCaptured() {
                return info.wasCaptured && (isBeingPlayed() || hasBase());
            }
        });
        afterTheEbb = new SectorPreset("after-the-ebb", chorda, 15) {{
            difficulty = 4;
            overrideLaunchDefaults = true;
            allowLaunchSchematics = allowLaunchLoadout = false;
            captureWave = 0;
            addStartingItems = true;
            showSectorLandInfo = true;
        }};

        eclipseShoal = new SectorPreset("eclipse-shoal", DetunedPlanets.chorda, 2) {{
            difficulty = 6;
            addStartingItems = true;
            showSectorLandInfo = true;
        }};

        everlastingCity = new SectorPreset("everlasting-city", DetunedPlanets.chorda, 63) {{
            captureWave = 90;
            difficulty = 8;
            addStartingItems = true;
            isLastSector = true;
            showSectorLandInfo = true;
        }};

        for (var preset : new SectorPreset[]{brokenMoonIslands, afterTheEbb, eclipseShoal, everlastingCity}) {
            ChordaSea.applyOnLanding(preset);
        }
        skyRingHub = SkyRingMission.create(DetunedPlanets.chorda);
    }
}
