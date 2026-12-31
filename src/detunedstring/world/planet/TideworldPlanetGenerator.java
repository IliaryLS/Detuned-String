package detunedstring.world.planet;

import arc.graphics.Color;
import arc.math.Mathf;
import arc.math.geom.Vec3;
import arc.util.noise.Simplex;
import mindustry.content.Blocks;
import mindustry.game.Schematics;
import mindustry.maps.generators.PlanetGenerator;
import mindustry.world.Block;
import mindustry.world.TileGen;

/**
 * High-ocean archipelago planet generator tuned to ~88% ocean coverage
 * (matching the Age of Tides modern sea-level baseline in GEOLOGY_AND_OCEAN.md).
 */
public class TideworldPlanetGenerator extends PlanetGenerator {
    private static final Color DEEP_OCEAN = Color.valueOf("0e233b");
    private static final Color MID_OCEAN = Color.valueOf("194163");
    private static final Color SHALLOW_SEA = Color.valueOf("2e7e99");
    private static final Color WET_SHORE = Color.valueOf("4f646d");
    private static final Color SAND_BEACH = Color.valueOf("b5ab8f");
    private static final Color COASTAL_PLAIN = Color.valueOf("4a6e59");
    private static final Color HIGHLAND = Color.valueOf("5f6866");
    private static final Color POLAR_ICE = Color.valueOf("cfe6f2");

    private static final float SEA_THRESHOLD = 0.595f;

    public float rawHeight(Vec3 position) {
        float n1 = (float) Simplex.noise3d(seed + 13, 6, 0.54, 1.35, position.x, position.y, position.z);
        float n2 = (float) Simplex.noise3d(seed + 71, 3, 0.45, 3.2, position.x, position.y, position.z);
        float latBoost = Math.abs(position.y) > 0.86f ? (Math.abs(position.y) - 0.86f) * 0.45f : 0f;
        return n1 * 0.78f + n2 * 0.22f + latBoost;
    }

    public boolean isOcean(Vec3 position) {
        return rawHeight(position) <= SEA_THRESHOLD;
    }

    @Override
    public float getHeight(Vec3 position) {
        float h = rawHeight(position);
        if (h <= SEA_THRESHOLD) {
            return 0f;
        }
        return Mathf.clamp((h - SEA_THRESHOLD) / (1f - SEA_THRESHOLD), 0f, 1f) * 0.55f;
    }

    @Override
    public void getColor(Vec3 position, Color out) {
        float h = rawHeight(position);
        float absLat = Math.abs(position.y);

        if (absLat > 0.90f && h > SEA_THRESHOLD - 0.08f) {
            out.set(POLAR_ICE);
            return;
        }

        if (h <= SEA_THRESHOLD) {
            float depth = Mathf.clamp((SEA_THRESHOLD - h) / 0.45f, 0f, 1f);
            if (depth > 0.58f) {
                out.set(DEEP_OCEAN).lerp(MID_OCEAN, (1f - depth) / 0.42f);
            } else {
                out.set(MID_OCEAN).lerp(SHALLOW_SEA, 1f - depth / 0.58f);
            }
            return;
        }

        float elev = Mathf.clamp((h - SEA_THRESHOLD) / 0.28f, 0f, 1f);
        if (elev < 0.14f) {
            out.set(SAND_BEACH).lerp(WET_SHORE, elev / 0.14f);
        } else if (elev < 0.52f) {
            out.set(COASTAL_PLAIN).lerp(HIGHLAND, (elev - 0.14f) / 0.38f);
        } else {
            out.set(HIGHLAND).lerp(POLAR_ICE, Mathf.clamp((elev - 0.52f) / 0.48f, 0f, 0.7f));
        }
    }

    @Override
    public float getSizeScl() {
        return 2200f;
    }

    @Override
    protected void genTile(Vec3 position, TileGen tile) {
        float h = rawHeight(position);
        if (h <= SEA_THRESHOLD - 0.24f) {
            tile.floor = Blocks.deepwater;
        } else if (h <= SEA_THRESHOLD - 0.06f) {
            tile.floor = Blocks.water;
        } else if (h <= SEA_THRESHOLD) {
            tile.floor = Blocks.sandWater;
        } else if (h <= SEA_THRESHOLD + 0.04f) {
            tile.floor = Blocks.sand;
        } else if (h <= SEA_THRESHOLD + 0.09f) {
            tile.floor = Blocks.darksand;
        } else if (h <= SEA_THRESHOLD + 0.17f) {
            tile.floor = Blocks.basalt;
        } else {
            tile.floor = Blocks.stone;
        }

        if (h > SEA_THRESHOLD + 0.24f) {
            tile.block = Blocks.stoneWall;
        } else {
            tile.block = Blocks.air;
        }
    }

    @Override
    protected void generate() {
        pass((x, y) -> {
            float elev = noise(x, y, 5, 0.55f, 140f);
            if (elev < 0.40f) {
                floor = Blocks.deepwater;
                block = Blocks.air;
            } else if (elev < 0.58f) {
                floor = Blocks.water;
                block = Blocks.air;
            } else if (elev < 0.65f) {
                floor = Blocks.sandWater;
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
