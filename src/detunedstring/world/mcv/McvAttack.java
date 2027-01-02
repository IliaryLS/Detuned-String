package detunedstring.world.mcv;

import arc.math.geom.Vec2;
import detunedstring.DetunedStringMod;
import mindustry.ai.Pathfinder;
import mindustry.ai.UnitCommand;
import mindustry.ai.types.CommandAI;
import mindustry.ai.types.FlyingAI;
import mindustry.ai.types.GroundAI;
import mindustry.ai.types.HugAI;
import mindustry.ai.types.SuicideAI;
import mindustry.entities.units.AIController;
import mindustry.game.Team;
import mindustry.gen.Teamc;
import mindustry.gen.Unit;

import static mindustry.Vars.*;

/** Attackers need a moving objective when the last enemy core packs up. */
public final class McvAttack {
    private static final Vec2 goal = new Vec2();

    private McvAttack() {}

    static void install() {
        for (var type : content.units()) {
            if (!type.hasWeapons() || !type.targetGround || type.aiController == null) continue;
            if (type.isModded() && !DetunedStringMod.MOD_NAME.equals(type.minfo.mod.name)) continue;
            var original = type.aiController;
            // Only extend the stock attack routines. Leave custom AI, player commands,
            // processors and support units in control of their own objectives.
            type.aiController = () -> {
                var ai = original.get();
                if (ai.getClass() == GroundAI.class) return new Ground();
                if (ai.getClass() == FlyingAI.class) return new Air();
                if (ai.getClass() == SuicideAI.class) return new Suicide();
                if (ai.getClass() == HugAI.class) return new Hug();
                return ai;
            };
        }
    }

    private static Unit closest(Unit unit) {
        if (McvSystem.vehicles.isEmpty() || unit.team == Team.derelict || !unit.type.targetGround
            || unit.closestEnemyCore() != null) return null;
        Unit best = null;
        float distance = Float.MAX_VALUE;
        for (var vehicle : McvSystem.vehicles) {
            if (vehicle.team == unit.team || vehicle.team == Team.derelict || !vehicle.isValid()
                || vehicle.health <= 0f || !vehicle.targetable(unit.team) || !vehicle.checkTarget(false, true)) continue;
            float d = unit.dst2(vehicle);
            if (d < distance) {
                distance = d;
                best = vehicle;
            }
        }
        return best;
    }

    // The RTS squad planner only considers buildings for offensive orders.
    static void idleSquads() {
        if (net.client() || McvSystem.vehicles.isEmpty() || state.isEditor() || state.gameOver) return;
        for (var data : state.teams.present) {
            if (!data.team.rules().rtsAi || !data.team.isOnlyAI()) continue;
            for (Unit unit : data.units) {
                if (!unit.isValid() || !unit.hasWeapons() || !(unit.controller() instanceof CommandAI ai)
                    || ai.currentCommand() != UnitCommand.moveCommand || ai.hasCommand()
                    || ai.attackTarget != null || ai.commandQueue.any()) continue;
                Unit vehicle = closest(unit);
                if (vehicle != null) ai.commandTarget(vehicle);
            }
        }
    }

    // Use the same live waypoint service as RTS move orders. An amphibious
    // boundary may require stopping on our side of the shore to fire.
    private static boolean pursue(AIController ai, Unit unit) {
        Unit vehicle = closest(unit);
        if (vehicle == null) return false;
        if (unit.within(vehicle, unit.range() * 0.7f)) return true;
        goal.set(vehicle);
        for (float offset = 0; offset < unit.range(); offset += tilesize) {
            if (offset > 0f) goal.set(unit).sub(vehicle).setLength(offset).add(vehicle);
            var tile = world.tileWorld(goal.x, goal.y);
            if (tile == null || !unit.canPass(tile.x, tile.y)
                || unit.type.canDrown && tile.floor().isDeep()) continue;
            var path = controlPath.getPathPosition(unit, goal);
            if (path.move) ai.moveTo(path.dest, 0f);
            break;
        }
        return true;
    }

    public static class Ground extends GroundAI {
        @Override public void updateMovement() {
            if (pursue(this, unit)) faceTarget();
            else super.updateMovement();
        }
    }

    private static class Air extends FlyingAI {
        @Override public Teamc findMainTarget(float x, float y, float range, boolean air, boolean ground) {
            Unit vehicle = ground ? closest(unit) : null;
            if (vehicle != null && vehicle.within(x, y, range)) return vehicle;
            var target = super.findMainTarget(x, y, range, air, ground);
            return target == null ? vehicle : target;
        }
    }

    private static class Suicide extends SuicideAI {
        @Override public void pathfind(int field) {
            if (field != Pathfinder.fieldCore || !pursue(this, unit)) super.pathfind(field);
        }
    }

    private static class Hug extends HugAI {
        @Override public void pathfind(int field) {
            if (field != Pathfinder.fieldCore || !pursue(this, unit)) super.pathfind(field);
        }
    }
}
