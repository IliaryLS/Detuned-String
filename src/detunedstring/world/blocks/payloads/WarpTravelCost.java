package detunedstring.world.blocks.payloads;

import arc.math.Mathf;
import arc.math.geom.Geometry;
import arc.math.geom.Position;
import arc.struct.IntFloatMap;
import mindustry.ai.PathfindQueue;
import mindustry.content.Blocks;
import mindustry.gen.Unit;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;

import static mindustry.Vars.*;

/** Estimates travel time in units of normal-floor distance. The same unit's speed
 * cancels from both choices. Never replace its live ControlPathfinder request. */
final class WarpTravelCost {
    private final PathfindQueue open = new PathfindQueue();
    private final IntFloatMap costs = new IntFloatMap();
    private static final float blocked = Float.POSITIVE_INFINITY;
    private static final int frameBudget = 65536;
    private int budget;
    private float fastestFloor = 1f;

    void loadFloors() {
        fastestFloor = 1f;
        for (var block : content.blocks()) {
            if (block instanceof Floor f) fastestFloor = Math.max(fastestFloor, f.speedMultiplier);
        }
    }

    float lowerBound(Unit unit, float length) {
        if (unit.isFlying() || unit.type.hovering) return length;
        return length / (float)Math.pow(fastestFloor, unit.type.floorMultiplier);
    }

    // Shared on the game thread. Charge more for expansions than for line samples.
    void beginFrame() {
        budget = frameBudget;
    }

    boolean canPlan() {
        return budget > 0;
    }

    boolean fresh() {
        return budget == frameBudget;
    }

    static boolean passable(Unit unit, Tile tile) {
        return tile != null && world.isInMapArea(tile.x, tile.y) && (unit.isFlying() || (unit.canPass(tile.x, tile.y)
            && !(unit.canDrown() && tile.isDeep())));
    }

    private static float weight(Unit unit, Tile tile) {
        if (unit.type.hovering || tile.block() != Blocks.air || tile.floor().speedMultiplier == 1f) return 1f;
        return 1f / (float)Math.pow(tile.floor().speedMultiplier, unit.type.floorMultiplier);
    }

    private static boolean step(Unit unit, int x, int y, Tile next) {
        return passable(unit, next) && (x == next.x || y == next.y
            || (passable(unit, world.tile(x, next.y)) && passable(unit, world.tile(next.x, y))));
    }

    // NaN means the search budget ran out. Infinity means proven impassable.
    float between(Unit unit, Position from, Position to) {
        float length = from.dst(to);
        Tile start = world.tileWorld(from.getX(), from.getY());
        Tile end = world.tileWorld(to.getX(), to.getY());
        if (!passable(unit, start) || !passable(unit, end)) return blocked;
        if (unit.isFlying()) return length;
        if (start == end) return length * weight(unit, end);

        int dx = end.x - start.x, dy = end.y - start.y;
        int n = Math.max(Math.abs(dx), Math.abs(dy));
        int x = start.x, y = start.y;
        float total = 0f;
        for (int i = 1; i <= n; i++) {
            if (--budget < 0) return Float.NaN;
            Tile next = world.tile(start.x + Math.round(dx * (float)i / n), start.y + Math.round(dy * (float)i / n));
            if (!step(unit, x, y, next)) return detour(unit, start, end);
            total += weight(unit, next);
            x = next.x;
            y = next.y;
        }
        return length * total / n;
    }

    /** Only obstructed segments need a search. Use sparse scratch space instead
     * of allocating/clearing a world-sized grid per unit and candidate gate. */
    private float detour(Unit unit, Tile start, Tile end) {
        open.clear();
        costs.clear();
        open.add(start.pos(), 0f);
        costs.put(start.pos(), 0f);
        float minimum = lowerBound(unit, 1f);
        int limit = 2048;
        while (!open.empty()) {
            int pos = open.poll();
            float cost = costs.get(pos, blocked);
            if (cost < 0f) continue;
            if (pos == end.pos()) return cost * tilesize;
            if (--limit < 0 || (budget -= 8) < 0) return Float.NaN;
            costs.put(pos, -1f);
            Tile at = world.tile(pos);
            for (var d : Geometry.d8) {
                Tile next = world.tile(at.x + d.x, at.y + d.y);
                if (!step(unit, at.x, at.y, next)) continue;
                float length = d.x == 0 || d.y == 0 ? 1f : Mathf.sqrt2;
                float candidate = cost + length * weight(unit, next);
                if (candidate >= costs.get(next.pos(), blocked)) continue;
                costs.put(next.pos(), candidate);
                int dx = Math.abs(next.x - end.x), dy = Math.abs(next.y - end.y);
                float remaining = Math.max(dx, dy) + (Mathf.sqrt2 - 1f) * Math.min(dx, dy);
                open.add(next.pos(), candidate + minimum * remaining);
            }
        }
        return blocked;
    }
}
