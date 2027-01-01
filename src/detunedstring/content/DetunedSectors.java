package detunedstring.content;

import mindustry.type.SectorPreset;

/**
 * Registers the 4 campaign sectors on Chorda (克罗多) at geographically matched coordinates:
 * 1. Broken Moon Islands (碎月群岛) — Sector 41 (lon -115.0, lat +19.7, elev +82 m, NW coastal archipelago)
 * 2. After the Ebb       (退潮以后) — Sector 15 (lon  -90.0, lat +20.9, elev -84 m, flooded tidal bay east of #41)
 * 3. Eclipse Shoal       (蚀月沙洲) — Sector  2 (lon  +58.3, lat   0.0, elev -139 m, equatorial eclipse shoal)
 * 4. Everlasting City    (恒存城)   — Sector 63 (lon  -74.2, lat +40.1, elev +95 m, NW continent east bay)
 *
 * Tech tree linkage onto the shared Serpulo / Chorda tree is wired in {@link DetunedTechTree#attach()}.
 */
public class DetunedSectors {
    public static SectorPreset brokenMoonIslands;
    public static SectorPreset afterTheEbb;
    public static SectorPreset eclipseShoal;
    public static SectorPreset everlastingCity;

    public static void load() {
        ChordaSea.load();

        brokenMoonIslands = new SectorPreset("broken-moon-islands", DetunedPlanets.chorda, 41) {{
            alwaysUnlocked = false;
            captureWave = 30;
            difficulty = 2;
            addStartingItems = true;
            showSectorLandInfo = true;
        }};

        afterTheEbb = new SectorPreset("after-the-ebb", DetunedPlanets.chorda, 15) {{
            difficulty = 4;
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
    }
}
