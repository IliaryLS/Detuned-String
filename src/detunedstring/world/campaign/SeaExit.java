package detunedstring.world.campaign;

import arc.math.Angles;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import detunedstring.world.water.WaterSurface;
import mindustry.ai.UnitCommand;
import mindustry.ai.UnitStance;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Sector;
import mindustry.type.UnitType;
import mindustry.world.Tile;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

import static mindustry.Vars.*;

/** East, NE, NW, west, SW, SE. Both ends of a route use their own local tangent plane. */
public record SeaExit(int side, int x, int y) {
    public float wx() { return x * tilesize; }
    public float wy() { return y * tilesize; }

    public static int side(Sector at, Sector next) {
        if (!at.isNear(next)) return -1;
        record Bearing(Sector sector, float angle) {}
        var around = new ArrayList<Bearing>();
        at.near(s -> {
            var v = s.tile.v.cpy().sub(at.tile.v);
            around.add(new Bearing(s, Angles.angle(v.dot(at.rect.right), v.dot(at.rect.top))));
        });
        around.sort(Comparator.comparingDouble(Bearing::angle));
        // Round the entire ring together. Independent rounding can assign two neighbours
        // to one exit. A pentagon has one closed side on the same six-sided battlefield.
        float best = Float.MAX_VALUE;
        int result = -1;
        for (int gap = 0; gap <= (around.size() == 5 ? 5 : 0); gap++) {
            for (int offset = 0; offset < 6; offset++) {
                float score = 0;
                int target = -1;
                for (int i = 0; i < around.size(); i++) {
                    int edge = (offset + i + (around.size() == 5 && i >= gap ? 1 : 0)) % 6;
                    float delta = Angles.angleDist(around.get(i).angle, 60f * edge);
                    score += delta * delta;
                    if (around.get(i).sector == next) target = edge;
                }
                if (score < best) {
                    best = score;
                    result = target;
                }
            }
        }
        return result;
    }

    /** Use only the actual playable rim. A landlocked bearing cannot stand in for another exit. */
    public static SeaExit find(Sector at, Sector next) {
        int edge = side(at, next);
        if (edge < 0) return null;
        var r = state.rules;
        int left = r.limitMapArea ? r.limitX : 0, bottom = r.limitMapArea ? r.limitY : 0;
        int right = left + (r.limitMapArea ? r.limitWidth : world.width()) - 1;
        int top = bottom + (r.limitMapArea ? r.limitHeight : world.height()) - 1;
        float cx = (left + right) / 2f, cy = (bottom + top) / 2f;
        float best = Float.MAX_VALUE;
        SeaExit gate = null;
        boolean hex = FleetSea.active();
        for (int i = -29; i <= 29; i++) {
            float angle = 60f * edge + i;
            float dx = Mathf.cosDeg(angle), dy = Mathf.sinDeg(angle);
            float length = hex ? FleetSea.apothem / Mathf.cosDeg(i)
                : Math.min((right - cx) / Math.abs(dx), (top - cy) / Math.abs(dy));
            // The rounded point on a sloping side can fall one tile outside the water.
            for (int back = 0; back <= (hex ? 1 : 0); back++) {
                int x = Math.round(cx + dx * (length - back)), y = Math.round(cy + dy * (length - back));
                if (open(world.tile(x, y)) && Math.abs(i) < best) {
                    best = Math.abs(i);
                    gate = new SeaExit(edge, x, y);
                }
            }
        }
        return gate;
    }

    static boolean open(Tile tile) {
        return WaterSurface.water(tile) && !tile.solid() && world.isInMapArea(tile.x, tile.y);
    }

    /** Reserve non-overlapping positions in the water connected to this edge. */
    List<Tile> landingSites(List<UnitType> hulls) {
        var queue = new ArrayDeque<Tile>();
        var visited = new HashSet<Integer>();
        var positions = new ArrayList<Tile>();
        var inward = new Vec2().trns(side() * 60f + 180f, 1f);
        Tile edge = world.tile(x(), y());
        if (!SeaExit.open(edge)) return List.of();
        queue.add(edge);
        visited.add(edge.pos());
        while (!queue.isEmpty() && positions.size() < hulls.size()) {
            Tile t = queue.remove();
            if (t.dst(edge) > 40f * tilesize) continue;
            float distance = inward.dot(t.worldx() - wx(), t.worldy() - wy());
            float radius = hulls.get(positions.size()).hitSize / 2f;
            boolean free = distance >= radius + tilesize && !Groups.unit.contains(u ->
                !u.isFlying() && u.within(t.worldx(), t.worldy(), radius + u.hitSize / 2f));
            for (int i = 0; free && i < positions.size(); i++) {
                free = !t.within(positions.get(i), radius + hulls.get(i).hitSize / 2f);
            }
            if (free) positions.add(t);
            for (int i = 0; i < 4; i++) {
                Tile near = t.nearby(i);
                if (SeaExit.open(near) && visited.add(near.pos())) queue.add(near);
            }
        }
        return positions.size() == hulls.size() ? positions : List.of();
    }

    public boolean reached(Unit unit) {
        // A grounded naval centre is clamped inside the map by UnitComp. Count contact
        // of the hull with the exit, using the same stop radius as CommandAI.
        return open(world.tile(x, y)) && open(unit.tileOn()) && unit.within(wx(), wy(), unit.hitSize / 2f + 1f);
    }

    void order(Unit unit) {
        var ai = unit.command();
        ai.clearCommands();
        ai.group = null;
        ai.command(UnitCommand.moveCommand);
        ai.disableStance(UnitStance.patrol);
        ai.disableStance(UnitStance.holdPosition);
        ai.disableStance(UnitStance.pursueTarget);
        ai.commandPosition(new Vec2(wx(), wy()));
    }

    void release(Unit unit) {
        if (!unit.isCommandable()) return;
        var ai = unit.command();
        if (ai.targetPos != null && ai.targetPos.epsilonEquals(wx(), wy(), .1f)) ai.clearCommands();
    }
}
