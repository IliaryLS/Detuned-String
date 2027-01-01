package detunedstring.world.planet;

import arc.graphics.Color;
import arc.math.Mathf;
import arc.math.geom.Vec3;
import arc.util.Log;
import arc.util.noise.Simplex;
import detunedstring.content.ChordaSea;
import detunedstring.content.DetunedSectors;
import mindustry.content.Blocks;
import mindustry.game.Schematics;
import mindustry.maps.generators.PlanetGenerator;
import mindustry.type.Sector;
import mindustry.world.TileGen;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

/**
 * 1:1 Age of Tides planet generator backed by the baked {@code geology_v14} modern sea-level
 * (+600 m) global bathymetry and land elevation dataset ({@code /planets/tideworld-geo.bin.gz},
 * 360x720 @ 0.5 deg resolution, ~88.0% ocean coverage).
 */
public class TideworldPlanetGenerator extends PlanetGenerator {
    private static final String GEO_RESOURCE = "/planets/tideworld-geo.bin.gz";

    // Keep the geology and shoreline elevations, grading the ocean toward turquoise reefs.
    private static final Color TRENCH = Color.valueOf("0c2b3b");
    private static final Color ABYSSAL_PLAIN = Color.valueOf("165b67");
    private static final Color OCEAN_BASIN = Color.valueOf("268785");
    private static final Color SLOPE_SHELF = Color.valueOf("62bbb0");
    private static final Color SHALLOW_SHELF = Color.valueOf("b0e1d3");
    private static final Color COASTAL_SAND = Color.valueOf("c9c698");
    private static final Color LOWLAND = Color.valueOf("9fb081");
    private static final Color HIGHLAND = Color.valueOf("b5a085");
    private static final Color PEAK = Color.valueOf("ccb59d");
    private static final Color POLAR_ICE = Color.valueOf("dcebf4");

    private static volatile boolean gridLoaded = false;
    private static short[] elevGrid = null;
    private static int gridH = 0;
    private static int gridW = 0;

    private static synchronized void ensureGridLoaded() {
        if (gridLoaded) return;
        gridLoaded = true;
        try (InputStream raw = TideworldPlanetGenerator.class.getResourceAsStream(GEO_RESOURCE)) {
            if (raw == null) {
                Log.warn("[detuned-string] Baked AOT geology resource missing: @ (falling back to noise)", GEO_RESOURCE);
                return;
            }
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
                int h = in.readUnsignedShort();
                int w = in.readUnsignedShort();
                short[] data = new short[h * w];
                for (int i = 0; i < data.length; i++) {
                    data[i] = in.readShort();
                }
                gridH = h;
                gridW = w;
                elevGrid = data;
                Log.info("[detuned-string] Loaded AOT geology_v14 grid (@x@).", w, h);
            }
        } catch (Throwable t) {
            Log.err("[detuned-string] Failed to load AOT geology grid " + GEO_RESOURCE, t);
            elevGrid = null;
            gridH = 0;
            gridW = 0;
        }
    }

    public static boolean isBakedGridLoaded() {
        ensureGridLoaded();
        return elevGrid != null && gridH > 0 && gridW > 0;
    }

    /**
     * Returns elevation in meters relative to AOT modern sea level (+600 m),
     * bilinearly interpolated across the 0.5-deg global equirectangular grid.
     */
    public float sampleElevationMeters(Vec3 position) {
        ensureGridLoaded();
        if (elevGrid == null) {
            float n1 = (float) Simplex.noise3d(seed + 13, 6, 0.54, 1.35, position.x, position.y, position.z);
            float n2 = (float) Simplex.noise3d(seed + 71, 3, 0.45, 3.2, position.x, position.y, position.z);
            return (n1 * 0.78f + n2 * 0.22f - 0.635f) * 8000f;
        }

        float len = position.len();
        float nx = len > 0.00001f ? position.x / len : 0f;
        float ny = len > 0.00001f ? position.y / len : 0f;
        float nz = len > 0.00001f ? position.z / len : 1f;

        float lat = (float) Math.asin(Mathf.clamp(ny, -1f, 1f));
        float lon = (float) Math.atan2(nz, nx);

        // v in [0, gridH - 1] (south -> north)
        float v = Mathf.clamp((lat / Mathf.PI + 0.5f) * (gridH - 1), 0f, gridH - 1);
        // u in [0, gridW) (west -> east, seamlessly wrapped at +/-180 deg)
        float u = ((lon / Mathf.PI2 + 0.5f) * gridW) % gridW;
        if (u < 0f) u += gridW;

        int y0 = (int) Math.floor(v);
        int y1 = Math.min(y0 + 1, gridH - 1);
        float ty = v - y0;

        int x0 = (int) Math.floor(u) % gridW;
        int x1 = (x0 + 1) % gridW;
        float tx = u - (float) Math.floor(u);

        float e00 = elevGrid[y0 * gridW + x0];
        float e10 = elevGrid[y0 * gridW + x1];
        float e01 = elevGrid[y1 * gridW + x0];
        float e11 = elevGrid[y1 * gridW + x1];

        float top = e00 + (e10 - e00) * tx;
        float bot = e01 + (e11 - e01) * tx;
        return top + (bot - top) * ty;
    }

    public boolean isOcean(Vec3 position) {
        return sampleElevationMeters(position) <= 0f;
    }

    @Override
    public float getHeight(Vec3 position) {
        float elev = sampleElevationMeters(position);
        if (elev <= 0f) {
            return 0f;
        }
        return Mathf.clamp(elev / 2400f, 0f, 1f) * 0.42f;
    }

    @Override
    public void getColor(Vec3 position, Color out) {
        float elev = sampleElevationMeters(position);
        float absLat = Math.abs(position.y);

        if (elev <= 0f) {
            if (elev < -6000f) {
                float t = Mathf.clamp((elev + 9200f) / 3200f, 0f, 1f);
                out.set(TRENCH).lerp(ABYSSAL_PLAIN, t * 0.45f);
            } else if (elev < -4000f) {
                float t = Mathf.clamp((elev + 6000f) / 2000f, 0f, 1f);
                out.set(TRENCH).lerp(ABYSSAL_PLAIN, 0.45f + t * 0.55f);
            } else if (elev < -1000f) {
                float t = Mathf.clamp((elev + 4000f) / 3000f, 0f, 1f);
                out.set(ABYSSAL_PLAIN).lerp(OCEAN_BASIN, t);
            } else if (elev < -200f) {
                float t = Mathf.clamp((elev + 1000f) / 800f, 0f, 1f);
                out.set(OCEAN_BASIN).lerp(SLOPE_SHELF, t);
            } else {
                float t = Mathf.clamp((elev + 200f) / 200f, 0f, 1f);
                out.set(SLOPE_SHELF).lerp(SHALLOW_SHELF, t);
            }
            if (absLat > 0.93f) {
                out.lerp(POLAR_ICE, Mathf.clamp((absLat - 0.93f) / 0.07f, 0f, 0.55f));
            }
            return;
        }

        if (elev < 120f) {
            out.set(COASTAL_SAND).lerp(LOWLAND, elev / 120f);
        } else if (elev < 750f) {
            out.set(LOWLAND).lerp(HIGHLAND, (elev - 120f) / 630f);
        } else if (elev < 1500f) {
            out.set(HIGHLAND).lerp(PEAK, (elev - 750f) / 750f);
        } else {
            out.set(PEAK);
        }

        if (absLat > 0.88f) {
            out.lerp(POLAR_ICE, Mathf.clamp((absLat - 0.88f) / 0.12f, 0f, 0.65f));
        }
    }

    @Override
    public float getSizeScl() {
        return 2200f;
    }

    @Override
    public boolean allowAcceleratorLanding(Sector sector) {
        return sector != null && sector.preset == DetunedSectors.brokenMoonIslands;
    }

    @Override
    protected void genTile(Vec3 position, TileGen tile) {
        float elev = sampleElevationMeters(position);
        if (elev <= -1000f) {
            tile.floor = ChordaSea.deep;
        } else if (elev <= -200f) {
            tile.floor = ChordaSea.water;
        } else if (elev <= 0f) {
            tile.floor = ChordaSea.sand;
        } else if (elev <= 160f) {
            tile.floor = Blocks.sand;
        } else if (elev <= 650f) {
            tile.floor = Blocks.darksand;
        } else if (elev <= 1250f) {
            tile.floor = Blocks.basalt;
        } else {
            tile.floor = Blocks.stone;
        }

        tile.block = elev > 1550f ? Blocks.stoneWall : Blocks.air;
    }

    @Override
    protected void generate() {
        pass((x, y) -> {
            float elev = noise(x, y, 5, 0.55f, 140f);
            if (elev < 0.40f) {
                floor = ChordaSea.deep;
                block = Blocks.air;
            } else if (elev < 0.58f) {
                floor = ChordaSea.water;
                block = Blocks.air;
            } else if (elev < 0.65f) {
                floor = ChordaSea.sand;
                block = Blocks.air;
            } else if (elev < 0.72f) {
                floor = Blocks.sand;
                block = Blocks.air;
            } else if (elev < 0.84f) {
                floor = Blocks.darksand;
                block = Blocks.air;
            } else {
                floor = Blocks.basalt;
                block = elev > 0.90f ? Blocks.stoneWall : Blocks.air;
            }
        });

        int spawnX = width / 2;
        int spawnY = height / 2;
        erase(spawnX, spawnY, 12);
        each((x, y) -> {
            if (Mathf.dst(x, y, spawnX, spawnY) < 11f) {
                tiles.getn(x, y).setFloor(Blocks.sand.asFloor());
            }
        });

        ore(Blocks.oreCopper, Blocks.sand, 0.82f, 0.88f);
        ore(Blocks.oreLead, Blocks.darksand, 0.83f, 0.89f);
        ore(Blocks.oreTitanium, Blocks.basalt, 0.86f, 0.91f);
        ore(Blocks.oreCoal, Blocks.darksand, 0.87f, 0.92f);

        trimDark();
        Schematics.placeLaunchLoadout(spawnX, spawnY);
    }
}
