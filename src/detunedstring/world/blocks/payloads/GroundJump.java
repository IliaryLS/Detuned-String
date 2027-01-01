package detunedstring.world.blocks.payloads;

import arc.struct.Seq;
import detunedstring.world.blocks.entangle.EntangleNetwork;
import detunedstring.world.blocks.payloads.WarpGateBlock.WarpGateBuild;
import mindustry.Vars;
import mindustry.ai.UnitCommand;
import mindustry.ai.types.CommandAI;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.TimedKillc;
import mindustry.gen.Unit;
import mindustry.world.Tile;
import mindustry.world.blocks.payloads.UnitPayload;

import static mindustry.Vars.tilesize;

/** A fresh near-to-far manifest for each quote and the final landing.
 * Only the initiating payload is physically stored. Other units can leave or cancel. */
final class GroundJump {
    private final WarpGateBuild gate;
    private final WarpGateBlock block;
    private final Seq<Unit> waiting = new Seq<>();
    private int count;
    int requested, funded;

    GroundJump(WarpGateBuild gate, WarpGateBlock block) {
        this.gate = gate;
        this.block = block;
    }

    private void collect(Unit unit) {
        if (unit.team != gate.team || !unit.isValid() || unit instanceof TimedKillc || !unit.type.allowedInPayloads
            || unit.hitSize > block.maxPayloadSize * tilesize || !unit.within(gate, block.ringRadius())
            || !(unit.controller() instanceof CommandAI ai) || ai.currentCommand() != UnitCommand.enterPayloadCommand) return;
        Building target = ai.targetBuild;
        if (target == null && ai.targetPos != null) target = Vars.world.buildWorld(ai.targetPos);
        if (target == null || target == gate) waiting.add(unit);
    }

    void plan(Unit pilot, boolean includeOrders) {
        waiting.clear();
        if (includeOrders) {
            float r = block.ringRadius() + tilesize;
            Groups.unit.intersect(gate.x - r, gate.y - r, 2f * r, 2f * r, this::collect);
        }
        if (pilot != null && pilot.isValid() && pilot.within(gate, block.ringRadius())) waiting.addUnique(pilot);
        if (waiting.size > 1) waiting.sort((a, b) -> {
            int byDistance = Float.compare(a.dst2(gate), b.dst2(gate));
            return byDistance != 0 ? byDistance : Integer.compare(a.id, b.id);
        });
        // An Enter Payload initiator is already in the center, outside the unit group.
        int reserved = gate.getPayload() instanceof UnitPayload p ? block.area(p.size()) : 0;
        int budget = Math.min(gate.items.get(EntangleNetwork.getOperatorItem()) / block.operatorsPerTile,
            (int)(gate.energy / block.energyPerTile));
        int wanted = reserved;
        count = 0;
        for (Unit unit : waiting) {
            wanted += block.area(unit.hitSize);
            if (wanted <= budget) count++;
        }
        requested = wanted * block.operatorsPerTile;
        funded = (reserved <= budget ? reserved : 0) * block.operatorsPerTile;
        for (int i = 0; i < count; i++) funded += block.operatorCost(waiting.get(i).hitSize);
    }

    /** Keep the formation around the chosen point. A lone pilot lands exactly on it. */
    int land(Tile end, boolean hasPayload, int damageTicks) {
        int area = 0;
        boolean formation = hasPayload || count > 1;
        for (int i = 0; i < waiting.size; i++) {
            Unit unit = waiting.get(i);
            if (unit.controller() instanceof CommandAI ai) {
                ai.clearCommands();
                ai.command(UnitCommand.moveCommand);
                unit.vel.setZero();
            }
            if (i >= count) continue;
            float x = end.worldx() + (formation ? unit.x - gate.x : 0f);
            float y = end.worldy() + (formation ? unit.y - gate.y : 0f);
            if (!gate.open(Vars.world.tileWorld(x, y), unit)) continue;
            gate.moveUnit(unit, x, y);
            gate.applyLanding(unit, damageTicks);
            area += block.area(unit.hitSize);
        }
        waiting.clear();
        return area;
    }
}
