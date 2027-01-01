package detunedstring.content;

import arc.graphics.Color;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.type.SectorPreset;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import java.util.regex.Pattern;

/** Chorda has its own ocean beds. Until desalination exists, normal pumps still supply water. */
public final class ChordaSea {
    public static Floor deep, water, sand, darksand;

    private ChordaSea() {}

    public static void load() {
        // Floor blending follows registration order, from deep water towards the beach.
        deep = floor("deep-seawater", Blocks.deepwater, "34899a");
        water = floor("seawater", Blocks.water, "48b2aa");
        sand = floor("sand-seawater", Blocks.sandWater, "67b0a4");
        darksand = floor("darksand-seawater", Blocks.darksandWater, "3b6b71");
    }

    private static Floor floor(String name, Block base, String color) {
        Floor from = base.asFloor();
        Floor sea = new Floor(name, 4);
        sea.shownPlanets.add(DetunedPlanets.chorda);
        // Match the centre pixel sampled by the desktop client from variant 1.
        sea.mapColor.set(Color.valueOf(color));
        sea.isLiquid = true;
        sea.cacheLayer = from.cacheLayer;
        sea.wall = from.wall;
        sea.liquidDrop = from.liquidDrop;
        sea.liquidMultiplier = from.liquidMultiplier;
        sea.supportsOverlay = from.supportsOverlay;
        sea.shallow = from.shallow;
        sea.speedMultiplier = from.speedMultiplier;
        sea.drownTime = from.drownTime;
        sea.status = from.status;
        sea.statusDuration = from.statusDuration;
        return sea;
    }

    private static Floor replace(Floor floor) {
        if (floor == Blocks.deepwater) return deep;
        if (floor == Blocks.water) return water;
        if (floor == Blocks.sandWater) return sand;
        if (floor == Blocks.darksandWater) return darksand;
        return floor;
    }

    // Shoreline scripts compare floors and set the next tide. Do not touch @water (liquid),
    // messages, variables, labels or other instructions.
    private static final Pattern floorOperand = Pattern.compile(
        "(?m)^(\\h*(?:jump|set)\\h+[^\\r\\n\"#]*?\\h)@(deep-water|shallow-water|sand-water|darksand-water)(?=\\h|$)");

    public static void applyOnLanding(SectorPreset preset) {
        // v160.8 runs this callback just after FileMapGenerator, before the world is indexed.
        // SaveIO reloads and maps opened in the editor don't go through this path.
        var original = preset.rules;
        preset.rules = rules -> {
            original.get(rules);
            if (!Vars.world.isGenerating() || rules.sector != preset.sector) return;

            for (Tile tile : Vars.world.tiles) {
                Floor next = replace(tile.floor());
                if (next != tile.floor()) tile.setFloor(next);
                if (tile.build instanceof LogicBuild logic && tile.isCenter() && logic.code != null) {
                    String script = floorOperand.matcher(logic.code).replaceAll(match ->
                        "$1@" + replace(Vars.content.block(match.group(2)).asFloor()).name);
                    if (!script.equals(logic.code)) logic.updateCode(script);
                }
            }
        };
    }
}
