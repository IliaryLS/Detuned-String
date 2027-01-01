package detunedstring.world.campaign;

import arc.files.Fi;
import arc.struct.Seq;
import arc.struct.StringMap;
import mindustry.Vars;
import mindustry.content.Items;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.graphics.g3d.PlanetParams;
import mindustry.maps.Map;
import mindustry.maps.generators.FileMapGenerator;
import mindustry.type.ItemStack;
import mindustry.type.SectorPreset;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.WorldParams;
import mindustry.world.blocks.power.LightBlock.LightBuild;

import static mindustry.content.Blocks.*;

/** The landing pier, fractured power bus and outboard trusses of a single Sky Ring bay. */
public final class SkyRingHubGenerator extends FileMapGenerator {
    public static final int size = 144, coreX = 72, coreY = 53;
    public static final int targetX = 84, targetY = 72, relayX = 76, relayY = 72;
    private static final int center = size / 2;

    public SkyRingHubGenerator(SectorPreset preset) {
        // SectorPreset requires a FileMapGenerator. The launch dialog reads map.rules()
        // before generating the world, so it must see the same cargo as the landing core.
        super(new Map(new Fi(preset.name + ".msav"), size, size, StringMap.of("name", preset.localizedName), false) {
            @Override public Rules rules(Rules out) {
                SkyRingHubGenerator.rules(out);
                return out;
            }
        }, preset);
    }

    public static void rules(Rules rules) {
        rules.waves = rules.waveTimer = rules.waveSending = rules.attackMode = false;
        rules.winWave = 0;
        rules.spawns = new Seq<>();
        rules.weather = new Seq<>();
        rules.borderDarkness = false;
        rules.loadout = ItemStack.list(Items.copper, 100, Items.lead, 60);
    }

    public static boolean powered() {
        var projector = Vars.world.build(targetX, targetY);
        return projector != null && projector.block == forceProjector && projector.isValid() &&
            projector.tileX() == targetX && projector.tileY() == targetY &&
            projector.team == Vars.state.rules.defaultTeam && projector.enabled &&
            projector.power.status >= .99f && projector.efficiency >= .99f;
    }

    // The starting cargo is insufficient to replace dismantled equipment.
    static boolean repairEquipment(int tileX, int tileY) {
        var build = Vars.world.build(tileX, tileY);
        if (build == null || build.team != Vars.state.rules.defaultTeam) return false;
        int x = build.tileX(), y = build.tileY();
        if (build.block == forceProjector) return x == targetX && y == targetY;
        if (build.block == powerNode) return y == relayY && (x == relayX || Math.abs(x - relayX) == 6);
        if (build.block == battery) return y == relayY && (x == 68 || x == 69);
        return build.block == largeSolarPanel && (x == 63 || x == 66) && (y == relayY || Math.abs(y - relayY) == 3);
    }

    @Override public void generate(Tiles tiles, WorldParams params) {
        for (int x = 0; x < tiles.width; x++) {
            for (int y = 0; y < tiles.height; y++) {
                Block floor = floor(x - center, y - center);
                tiles.set(x, y, new Tile(x, y, floor, air, air));
            }
        }

        PlanetParams sky = new PlanetParams();
        sky.planet = preset.planet;
        sky.camPos.set(-1f, .42f, .39f);
        sky.uiAlpha = 0f;
        // Fallback for renderers without the hub's tangent camera.
        sky.zoom = .05f;
        Vars.state.rules.planetBackground = sky;

        Team team = Vars.state.rules.defaultTeam;
        tiles.getn(coreX, coreY).setBlock(coreShard, team);
        tiles.getn(coreX, coreY).build.items.add(map.rules().loadout);
        for (int x = 63; x <= 66; x += 3) {
            for (int y = relayY - 3; y <= relayY + 3; y += 3) tiles.getn(x, y).setBlock(largeSolarPanel, team);
        }
        tiles.getn(68, relayY).setBlock(battery, team);
        tiles.getn(69, relayY).setBlock(battery, team);
        // Each pair is one vanilla node span apart. Generation leaves the beams disconnected.
        for (int x = relayX - 6; x <= relayX + 6; x += 6) tiles.getn(x, relayY).setBlock(powerNode, team);
        tiles.getn(targetX, targetY).setBlock(forceProjector, team);
        for (int sign : new int[]{-1, 1}) {
            lamp(tiles, team, 68, relayY + sign * 2, 0x65e3ecff);
            lamp(tiles, team, targetX - 2, targetY + sign, 0xffb454ff);
            // Solid raised beams frame the two pools of service lights.
            for (int j = -2; j <= 2; j++) {
                tiles.getn(center + sign * 17, center + j).setBlock(metalWall1);
                tiles.getn(center + sign * 8, coreY + j).setBlock(metalWall2);
            }
            // Ore reclaimed from the two cargo bays. Even the starting ship can mine it.
            for (int x = 13; x <= 16; x++) {
                for (int y = -2; y <= 2; y++) {
                    if ((x == 13 || x == 16) && Math.abs(y) == 2) continue;
                    tiles.getn(center + sign * x, coreY + y).setOverlay(sign == 1 ? oreLead : oreCopper);
                }
            }
        }
    }

    private static void lamp(Tiles tiles, Team team, int x, int y, int rgba) {
        Tile tile = tiles.getn(x, y);
        tile.setBlock(illuminator, team);
        ((LightBuild)tile.build).color = rgba;
    }

    // The three decks run east-west. Coordinates are relative to the center of the interchange.
    private static Block floor(int x, int y) {
        int u = Math.abs(x), v = Math.abs(y);
        if (u <= 21 && v <= 15 && u + v <= 29) return hub(x, y);
        if (y < -13 && y >= -42) {
            Block dock = pier(u, -y);
            if (dock != empty) return dock;
        }
        if (v <= 10) return spine(x, v);
        // Pairs of diagonal rails and a narrow gantry joining the three decks.
        if (v < 43) {
            if (u <= 3) return u == 3 ? metalTiles7 : metalTiles9;
            if (Math.abs(u + v - 37) <= 1 && u > 3) return metalTiles2;
            if (Math.abs(u - v - 1) <= 1 && v >= 18) {
                if (x > 0 && y < 0 && v > 32) return v <= 34 ? metalFloorDamaged : empty;
                return metalTiles13;
            }
            if (u >= 41 && u <= 45 && !(x > 0 && y < 0)) return u == 43 ? metalTiles3 : metalTiles9;
        }
        if (y >= 40 && y <= 54) {
            // Louvered panels, with an outboard panel torn off along its hinge.
            if (y <= 42 && x < 49) return metalTiles7;
            if (x > 36) return x == 41 && y <= 46 ? metalFloorDamaged : empty;
            if (u % 14 >= 12 || u <= 2) return empty;
            return y == 54 ? metalTiles13 : metalTiles11;
        }
        if (y <= -40 && y >= -46) {
            if (x > 32) return x < 40 && y == -42 ? metalTiles8 : empty;
            if (y == -43) return metalTiles10;
            return u % 16 <= 2 ? metalTiles2 : metalTiles9;
        }
        return empty;
    }

    private static Block hub(int x, int y) {
        int u = Math.abs(x), v = Math.abs(y);
        // A scorched cradle marks the failed relay. The two ends share its yellow deck stripe.
        if (x >= -2 && x <= 10 && v <= 2) {
            if (Math.abs(x - 4) <= 1 && v <= 1) return metalTiles12;
            if (v == 0) return metalTiles3;
            return v == 1 ? metalTiles11 : metalTiles7;
        }
        if (x >= -11 && x <= -4 && v <= 5) return metalTiles2;
        int panel = Math.abs(x - 12);
        if (panel <= 4 && v <= 4 && panel + v <= 6) {
            return panel + v <= 3 ? metalTiles10 : metalTiles3;
        }
        if (v == 0 && u >= 16) return metalTiles3;
        if (v <= 1 || u <= 1) return metalTiles1;
        int rim = Math.max(Math.max(u - 21, v - 15), u + v - 29);
        if (rim == 0) return metalTiles7;
        if (rim == -1) return metalTiles11;
        if (u >= 16 && v <= 5) return metalTiles2;
        if (u <= 12 && v >= 9 && v <= 12) {
            if (u % 6 == 0) return metalTiles7;
            return u < 5 ? metalTiles3 : metalTiles11;
        }
        return metalTiles9;
    }

    private static Block pier(int u, int south) {
        int v = Math.abs(south - 19);
        if (u <= 9 && v <= 8 && u + v <= 14) {
            if (u + v <= 4 && v <= 3) return metalTiles7;
            if (u == 5 && v <= 4 || v == 5 && u <= 4) return metalTiles3;
            if (u >= 7) return metalTiles2;
            return metalTiles9;
        }
        if (u >= 9 && u <= 19 && v <= 4 && u + v <= 21) {
            if (u == 11 && v != 0) return metalTiles3;
            return metalTiles2;
        }
        if (south > 25 && u <= 6) {
            if (u == 6) return metalTiles7;
            if (u == 4 && south % 6 <= 2) return metalTiles3;
            return u < 3 ? metalTiles9 : metalTiles1;
        }
        return empty;
    }

    private static Block spine(int x, int v) {
        // Exposed truss cells at the breach. The two longitudinal girders break at different lengths.
        if (x > 25 && x < 58) {
            if (x > 48 && (v < 7 || x > 51)) return empty;
            if (v >= 8) return x >= 45 ? metalFloorDamaged : metalTiles7;
            if (Math.abs(v - Math.abs((x - 25) % 16 - 8)) <= 1) return metalTiles2;
            if (v <= 1 && x <= 33) return metalTiles8;
            return empty;
        }
        if (x >= 58 && x < 60 + v / 2) return v >= 9 ? metalFloorDamaged : empty;
        if (v == 0) return metalTiles3;
        if (v == 1 || v == 10) return metalTiles7;
        if (v >= 8) return metalTiles2;
        if (v == 7 || x % 12 == 0) return metalTiles1;
        return metalTiles9;
    }
}
