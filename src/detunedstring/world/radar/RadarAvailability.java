package detunedstring.world.radar;

import arc.struct.IntSet;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import mindustry.ctype.UnlockableContent;
import mindustry.entities.abilities.UnitSpawnAbility;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.units.Reconstructor;
import mindustry.world.blocks.units.UnitAssembler;
import mindustry.world.blocks.units.UnitAssemblerModule;
import mindustry.world.blocks.units.UnitFactory;

import static mindustry.Vars.*;

/** Snapshot of production routes for one in-game database page. */
final class RadarAvailability {
    private final ObjectSet<UnlockableContent> available = new ObjectSet<>();

    RadarAvailability() {
        var upgrades = new Seq<UnitType[]>();
        var assemblers = new Seq<UnitAssembler>();
        var modules = new IntSet();
        var team = player == null ? state.rules.defaultTeam : player.team();
        boolean production = state.rules.unitBuildSpeed(team) > 0f;

        for (Block block : content.blocks()) {
            if (!block.placeablePlayer || !visible(block)) continue;
            if (!block.environmentBuildable() || !block.supportsEnv(state.rules.env)) continue;
            available.add(block);
            if (block instanceof CoreBlock core && core.allowSpawn) add(core.unitType);
            if (!production) continue;
            if (block instanceof UnitFactory factory) {
                for (var plan : factory.plans) add(plan.unit);
            } else if (block instanceof Reconstructor reconstructor) {
                upgrades.addAll(reconstructor.upgrades);
            } else if (block instanceof UnitAssembler assembler) {
                assemblers.add(assembler);
            } else if (block instanceof UnitAssemblerModule module) {
                modules.add(module.tier);
            }
        }
        if (!production) return;

        // A missing module tier blocks all higher plans, just as in UnitAssemblerBuild.checkTier().
        int tier = 0;
        while (modules.contains(tier + 1)) tier++;

        // Grow the reachable set until even cyclic or out-of-order recipes yield no new units.
        int before;
        do {
            before = available.size;
            for (var pair : upgrades) {
                if (contains(pair[0])) add(pair[1]);
            }
            for (var assembler : assemblers) {
                for (int i = 0; i <= tier && i < assembler.plans.size; i++) {
                    var plan = assembler.plans.get(i);
                    if (plan.requirements == null || plan.requirements.allMatch(req -> contains(req.item))) add(plan.unit);
                }
            }
            for (UnitType type : content.units()) {
                if (!contains(type)) continue;
                for (var ability : type.abilities) {
                    if (ability instanceof UnitSpawnAbility spawn) add(spawn.unit);
                }
            }
        } while (available.size != before);
    }

    private static boolean visible(UnlockableContent value) {
        return !value.isHidden() && !value.hideDatabase && !value.isBanned() && value.unlockedNowHost();
    }

    private void add(UnitType unit) {
        if (unit == null || contains(unit) || !visible(unit)) return;
        if (!unit.supportsEnv(state.rules.env) || !unit.isOnPlanet(state.getPlanet())) return;
        available.add(unit);
    }

    boolean contains(UnlockableContent value) {
        return value != null && available.contains(value);
    }
}
