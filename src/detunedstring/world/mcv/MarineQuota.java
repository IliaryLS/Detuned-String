package detunedstring.world.mcv;

import arc.util.Strings;
import detunedstring.content.DetunedPlanets;
import detunedstring.world.blocks.storage.MarineCoreBlock;
import mindustry.content.Planets;
import mindustry.game.Team;
import mindustry.type.Sector;
import mindustry.world.blocks.ConstructBlock;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.payloads.UnitPayload;

import static mindustry.Vars.*;

/** The live world owns the quota. Saved values are for the sector card only. */
public record MarineQuota(int available, int owned) {
    private static final String key = "detuned-string-marine-quota";

    public static MarineQuota count(Team team, MarineCoreBlock marine) {
        var data = team.data();
        var ship = McvSystem.unitForCore(marine);
        int land = 0, owned = data.countType(ship), sites = 0;
        for (var core : team.cores()) {
            if (core.block == marine) owned++;
            else if (!core.block.requiresWater) land++;
        }
        for (var b : data.getBuildings(ConstructBlock.get(marine.size))) {
            if (b instanceof ConstructBuild site && site.current == marine) sites++;
        }
        // Team counts include units carried by other units, but omit units inside
        // buildings (e.g. Breeze during a warp gate's warmup).
        for (var entry : data.buildingTypes) {
            var block = entry.key;
            if (!block.acceptsPayload && !block.acceptsUnitPayloads && !block.outputsPayload) continue;
            for (var b : entry.value) {
                if (b.getPayload() instanceof UnitPayload p && p.unit.type == ship
                    && p.unit.team == team && !p.unit.dead && !p.unit.isAdded()) owned++;
            }
        }
        return new MarineQuota(Math.max(0, land - owned - sites), owned);
    }

    private static boolean supported(Sector sector) {
        return sector != null && (sector.planet == Planets.serpulo || sector.planet == DetunedPlanets.chorda);
    }

    static void save() {
        if (!state.isCampaign() || !supported(state.getSector()) || net.client()) return;
        var marine = (MarineCoreBlock)content.block("detuned-string-core-marine");
        var quota = count(state.rules.defaultTeam, marine);
        state.rules.tags.put(key, quota.available + "," + quota.owned);
    }

    public static MarineQuota forSector(Sector sector, MarineCoreBlock marine) {
        if (!supported(sector)) return null;
        if (sector.isBeingPlayed()) return count(state.rules.defaultTeam, marine);
        if (sector.save == null || sector.save.meta == null || sector.save.meta.rules == null) return null;
        String value = sector.save.meta.rules.tags.get(key);
        if (value == null) return null;
        int split = value.indexOf(',');
        if (split < 1) return null;
        int available = Strings.parseInt(value.substring(0, split), -1);
        int owned = Strings.parseInt(value.substring(split + 1), -1);
        return available < 0 || owned < 0 ? null : new MarineQuota(available, owned);
    }
}
