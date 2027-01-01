package detunedstring.world.blocks.payloads;

import arc.Events;
import arc.math.geom.Vec2;
import arc.struct.Bits;
import arc.struct.IntMap;
import arc.struct.Seq;
import arc.util.Time;
import detunedstring.world.blocks.payloads.WarpGateBlock.WarpGateBuild;
import mindustry.Vars;
import mindustry.ai.UnitCommand;
import mindustry.ai.UnitGroup;
import mindustry.ai.UnitStance;
import mindustry.ai.types.CommandAI;
import mindustry.game.EventType;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;

/** Server-side shortcuts for ordinary move orders. No saved or replicated waypoints. */
final class WarpNavigation {
    private static final Seq<WarpGateBuild> ready = new Seq<>();
    private static final Bits teams = new Bits();
    private static final IntMap<Route> routes = new IntMap<>();
    private static final WarpTravelCost cost = new WarpTravelCost();

    private WarpNavigation() {}

    static void registerEvents() {
        Events.on(EventType.ResetEvent.class, e -> clear());
        Events.on(EventType.ContentInitEvent.class, e -> cost.loadFloors());
        Events.on(EventType.WorldLoadEvent.class, e -> clear());
        Events.run(EventType.Trigger.beforeGameUpdate, WarpNavigation::before);
        Events.run(EventType.Trigger.afterGameUpdate, WarpNavigation::after);
    }

    private static void clear() {
        routes.clear();
        ready.clear();
    }

    private static boolean moving(Unit unit, CommandAI ai) {
        return unit.isValid() && unit.type.allowedInPayloads && ai.currentCommand() == UnitCommand.moveCommand
            && ai.targetPos != null && ai.attackTarget == null && !ai.hasStance(UnitStance.patrol);
    }

    private static void before() {
        if (Vars.net.client()) return;
        ready.clear();
        teams.clear();
        for (WarpGateBuild gate : WarpGateBlock.gates) {
            if (!gate.routeOpen()) continue;
            ready.add(gate);
            teams.set(gate.team.id);
        }
        if (ready.isEmpty()) {
            routes.clear();
            return;
        }

        cost.beginFrame();
        for (Unit unit : Groups.unit) {
            if (!teams.get(unit.team.id) || !(unit.controller() instanceof CommandAI ai) || !moving(unit, ai)) continue;
            Route route = routes.get(unit.id);
            if (route == null || route.unit != unit || route.ai != ai || route.target != ai.targetPos) {
                route = new Route(unit, ai);
                routes.put(unit.id, route);
            }
            route.update();
        }
    }

    private static void after() {
        if (Vars.net.client() || routes.isEmpty()) return;
        var it = routes.values();
        while (it.hasNext()) {
            Route route = it.next();
            if (route.diverted) route.restore();
            if (!teams.get(route.unit.team.id) || route.unit.controller() != route.ai || !moving(route.unit, route.ai)
                || route.ai.targetPos != route.target) it.remove();
        }
    }

    private static final class Route {
        final Unit unit;
        final CommandAI ai;
        final Vec2 target, goal = new Vec2(), waypoint = new Vec2();
        WarpGateBuild entrance, exit, lastExit;
        float checkIn, stalled, bestDistance;
        int terrain;
        boolean diverted;
        UnitGroup group;
        Building targetBuild;

        Route(Unit unit, CommandAI ai) {
            this.unit = unit;
            this.ai = ai;
            target = ai.targetPos;
        }

        void update() {
            if (entrance != null && entrance.routeExit(unit) != exit) {
                entrance = exit = null;
                checkIn = 0f;
            }
            checkIn -= Time.delta;
            if (checkIn <= 0f && (unit.isFlying() || cost.canPlan())) plan();
            if (entrance == null) return;

            float distance = unit.dst(entrance);
            if (distance < bestDistance - 1f) {
                bestDistance = distance;
                stalled = 0f;
            } else if ((stalled += Time.delta) > 180f) {
                // Native steering could not reach this entrance (e.g. a jam).
                entrance = exit = null;
                checkIn = 180f;
                return;
            }
            if (jump() || entrance == null) return;

            // CommandAI offsets the destination for formations and pops the next
            // command on arrival. Protect the real queue even on an early arrival.
            group = ai.group;
            targetBuild = ai.targetBuild;
            ai.group = null;
            ai.commandQueue.insert(0, target);
            ai.targetPos = waypoint.set(entrance);
            diverted = true;
        }

        void restore() {
            diverted = false;
            boolean pending = ai.commandQueue.size > 0 && ai.commandQueue.first() == target;
            if (pending) ai.commandQueue.remove(0);
            if (ai.targetPos != waypoint && (pending || !target.equals(ai.targetPos))) return;
            ai.targetPos = target;
            ai.targetBuild = targetBuild;
            ai.group = group;
            ai.setupLastPos();
            if (unit.controller() == ai && moving(unit, ai)) jump();
        }

        boolean jump() {
            if (!unit.within(entrance, ((WarpGateBlock)entrance.block).ringRadius())) return false;
            // An exit may have been fenced in while we were approaching.
            if (!unit.isFlying() && terrain != Vars.world.tileChanges + Vars.world.floorChanges) {
                plan();
                if (entrance == null || terrain != Vars.world.tileChanges + Vars.world.floorChanges) return false;
            }
            if (!entrance.routeUnit(unit, exit)) return false;
            lastExit = exit;
            entrance = exit = null;
            checkIn = 0f;
            return true;
        }

        void plan() {
            goal.set(target);
            UnitGroup formation = ai.group;
            if (formation != null && formation.valid && ai.groupIndex < formation.units.size) {
                int i = ai.groupIndex * 2;
                goal.add(formation.positions[i], formation.positions[i + 1]);
            }

            boolean fullBudget = cost.fresh();
            float best = Float.NaN;
            WarpGateBuild chosen = null, destination = null;
            for (WarpGateBuild gate : ready) {
                if (!unit.isFlying() && !cost.canPlan()) break;
                if (gate == lastExit || gate.team != unit.team) continue;
                WarpGateBuild other = gate.routeExit(unit);
                if (other == null || other == lastExit) continue;
                if (Float.isNaN(best)) {
                    best = cost.between(unit, unit, goal);
                    // On search timeout only take a route beating even the best-case direct trip.
                    if (Float.isNaN(best)) best = cost.lowerBound(unit, unit.dst(goal));
                }
                float radius = ((WarpGateBlock)gate.block).ringRadius();
                float approach = unit.within(gate, radius) ? 0f : Math.max(0f, cost.between(unit, unit, gate) - radius);
                if (!(approach < best)) continue;
                float via = approach + cost.between(unit, other, goal);
                if (via < best) {
                    chosen = gate;
                    destination = other;
                    best = via;
                }
            }
            // Retry a partial budget next tick. If this one unit used the entire
            // frame budget, let other units plan before trying this order again.
            if (!unit.isFlying() && !cost.canPlan() && chosen == null && !fullBudget) {
                checkIn = 1f;
                return;
            }
            terrain = Vars.world.tileChanges + Vars.world.floorChanges;
            if (chosen != entrance) {
                bestDistance = Float.POSITIVE_INFINITY;
                stalled = 0f;
            }
            entrance = chosen;
            exit = destination;
            checkIn = 45f + (unit.id & 15);
        }
    }
}
