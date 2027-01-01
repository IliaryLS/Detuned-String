package detunedstring.world.planet;

import arc.graphics.Color;
import arc.graphics.Pixmap;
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
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

/**
 * Age of Tides geology_v14, including bathymetry. The original 0.25 degree samples
 * are cell centres, ordered south to north and west to east.
 */
public class TideworldPlanetGenerator extends PlanetGenerator {
    private static final String GEO_RESOURCE = "/planets/tideworld-geo.bin.gz";
    private static final int WIDTH = 1440, HEIGHT = 720;

    // Keep the geology and shoreline elevations, grading the ocean toward turquoise reefs.
    private static final Color TRENCH = Color.valueOf("0c2b3b");
    private static final Color ABYSSAL_PLAIN = Color.valueOf("165b67");
    private static final Color OCEAN_BASIN = Color.valueOf("268785");
    private static final Color SLOPE_SHELF = Color.valueOf("62bbb0");
    private static final Color SHALLOW_SHELF = Color.valueOf("b0e1d3");
    private static final Color COASTAL_SAND = Color.valueOf("c9c698");
    private static final Color LOWLAND = Color.valueOf("9fb081");
    private static final Color HIGHLAND = Color.valueOf("b79b76");
    private static final Color PEAK = Color.valueOf("948788");
    private static final Color SUMMIT = Color.valueOf("f1efe4");
    private static final Color POLAR_ICE = Color.valueOf("dcebf4");

    private static final float[] elevation = loadElevation();

    private static float[] loadElevation() {
        try (InputStream raw = TideworldPlanetGenerator.class.getResourceAsStream(GEO_RESOURCE)) {
            if (raw == null) throw new IOException("Missing " + GEO_RESOURCE);
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw, 32768)))) {
                int h = in.readUnsignedShort();
                int w = in.readUnsignedShort();
                float seaLevel = in.readFloat();
                if (w != WIDTH || h != HEIGHT || seaLevel != 600f) {
                    throw new IOException("Unexpected geology_v14 grid " + w + "x" + h + " at " + seaLevel + "m");
                }
                float[] data = new float[h * w];
                for (int i = 0; i < data.length; i++) {
                    data[i] = in.readFloat() - seaLevel;
                    if (!Float.isFinite(data[i])) throw new IOException("Invalid elevation at " + i);
                }
                // Read through the gzip trailer so a damaged grid cannot silently pass its CRC.
                if (in.read() != -1) throw new IOException("Trailing geology_v14 data");
                Log.info("[detuned-string] Loaded AOT geology_v14 grid (@x@).", w, h);
                return data;
            }
        } catch (IOException ex) {
            Log.err("[detuned-string] Cannot load AOT geology, using noise", ex);
            return null;
        }
    }

    public static boolean isBakedGridLoaded() {
        return elevation != null;
    }

    /** Bilinear elevation in metres relative to the modern ocean. Works on unnormalized directions. */
    public float sampleElevationMeters(Vec3 position) {
        if (elevation == null) {
            float n1 = (float) Simplex.noise3d(seed + 13, 6, 0.54, 1.35, position.x, position.y, position.z);
            float n2 = (float) Simplex.noise3d(seed + 71, 3, 0.45, 3.2, position.x, position.y, position.z);
            return (n1 * 0.78f + n2 * 0.22f - 0.635f) * 8000f;
        }

        double lon = Math.atan2(position.z, position.x);
        double lat = Math.atan2(position.y, Math.hypot(position.x, position.z));
        double u = (lon / (2 * Math.PI) + .5) * WIDTH - .5;
        double v = Math.max(0, Math.min(HEIGHT - 1, (lat / Math.PI + .5) * HEIGHT - .5));
        int col = (int)Math.floor(u);
        int x0 = Math.floorMod(col, WIDTH), x1 = (x0 + 1) % WIDTH;
        int row = (int)v;
        int south = row * WIDTH, north = Math.min(row + 1, HEIGHT - 1) * WIDTH;
        float tx = (float)(u - col);
        return Mathf.lerp(
            Mathf.lerp(elevation[south + x0], elevation[south + x1], tx),
            Mathf.lerp(elevation[north + x0], elevation[north + x1], tx),
            (float)(v - row));
    }

    public boolean isOcean(Vec3 position) {
        return sampleElevationMeters(position) < 0f;
    }

    @Override
    public float getHeight(Vec3 position) {
        return relief(sampleElevationMeters(position));
    }

    // HexMesh displaces by 0.2 * height. Lift ridges more than beaches, below the 1.12 R cloud deck.
    private static float relief(float meters) {
        float h = Mathf.clamp(meters / 2400f);
        return h * (.43f + .12f * h);
    }

    @Override
    public void getColor(Vec3 position, Color out) {
        colorAt(sampleElevationMeters(position), Math.abs(position.y), out);
    }

    private static void colorAt(float elev, float absLat, Color out) {
        if (elev < 0f) {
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
            out.set(PEAK).lerp(SUMMIT, Mathf.clamp((elev - 1500f) / 625f));
        }

        if (absLat > 0.88f) {
            out.lerp(POLAR_ICE, Mathf.clamp((absLat - 0.88f) / 0.12f, 0f, 0.65f));
        }
    }

    /**
     * Preserve detail between hex corners. RGB is albedo. The top 223 alpha steps
     * encode relief, the bottom 32 fade the shadow across the continental shelf.
     * Pad the longitude seam for clamp-to-edge on non-power-of-two textures.
     */
    public static Pixmap surfaceMap() {
        Pixmap map = new Pixmap(WIDTH + 2, HEIGHT);
        Color color = new Color();
        for (int y = 0; y < HEIGHT; y++) {
            float absLat = (float)Math.abs(Math.sin(((y + .5) / HEIGHT - .5) * Math.PI));
            for (int x = 0; x < WIDTH; x++) {
                float meters = elevation[y * WIDTH + x];
                colorAt(meters, absLat, color);
                int height = meters > 0f ? 32 + Math.round(223f * relief(meters) / .55f)
                    : Math.round(32f * Mathf.clamp(1f + meters / 1000f));
                map.set(x + 1, y, (color.rgba8888() & 0xffffff00) | height);
            }
            map.set(0, y, map.get(WIDTH, y));
            map.set(WIDTH + 1, y, map.get(1, y));
        }
        return map;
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
        } else if (elev < 0f) {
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
