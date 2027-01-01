package detunedstring.world.campaign;

import arc.Events;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Sector;

import java.util.HashSet;

import static detunedstring.world.campaign.FleetVoyageTest.*;
import static mindustry.Vars.*;

/** Real universe turns, native campaign settings, two independent sector files and live ships. */
final class SeaRaidTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static int enemies() {
        return Groups.unit.count(u -> u.team == Team.crux);
    }

    private static Unit lead() {
        return Groups.unit.find(u -> u.team == Team.crux && u.type == UnitTypes.minke);
    }

    private static void turns(int count) {
        for (int i = 0; i < count; i++) universe.runTurn();
    }

    private static void untilThreat(Sector at) {
        for (int i = 0; !SeaRaids.threatened(at) && i < 80; i++) universe.runTurn();
        check(SeaRaids.threatened(at), "missing raid at " + at.id);
    }

    private static void removeRaid(FleetVoyages data) {
        for (var unit : Groups.unit.copy()) if (unit.team == Team.crux) unit.remove();
        data.update();
        check(!SeaRaids.threatened(data.plans.origin), "stale raid");
    }

    static void run() {
        saveDirectory = saveDirectory.child("raids");
        saveDirectory.mkdirs();
        var planet = home.planet;
        check(planet.allowCampaignRules && planet.allowSectorInvasion && planet.showRtsAIRule &&
            !planet.clearSectorOnLose && planet.campaignRules.clearSectorOnLose && !SeaRaids.enabled(), "campaign defaults");
        for (Sector s : planet.sectors) s.save = null;
        worldAtHome();
        home.info.hasCore = home.info.wasCaptured = true;
        state.rules.waves = state.rules.attackMode = false;
        save(home);
        var data = FleetVoyages.current();
        var chart = data.plans.chart();
        var sources = SeaRaids.approaches(home, chart);
        check(sources.contains(sea) && !sources.contains(planet.sectors.get(15))
            && sources.allMatch(s -> home.isNear(s) && s.preset == null && chart.kind(s) == SeaChart.Kind.unknown),
            "not an unknown neighbouring sea");
        var known = new HashSet<Sector>();
        sources.each(known::add);
        check(SeaRaids.approaches(home, new SeaChart(home, known)).isEmpty(), "interior targeted");
        check(SeaRaids.approaches(planet.sectors.get(92), chart).isEmpty(), "orbital target");
        for (var t : world.tiles) t.setFloor(Blocks.stone.asFloor());
        check(SeaRaids.approaches(home, chart).isEmpty(), "inland sector targeted");
        for (var t : world.tiles) t.setFloor(Blocks.deepwater.asFloor());
        turns(30);
        check(enemies() == 0 && !SeaRaids.threatened(home), "default raids");
        SeaRaids.setEnabled(true);
        state.rules.attackMode = true;
        turns(30);
        check(enemies() == 0 && !SeaRaids.threatened(home), "story battle was eligible");
        state.rules.attackMode = false;
        state.set(GameState.State.paused);
        turns(30);
        check(!SeaRaids.threatened(home), "paused attack");
        state.set(GameState.State.playing);
        untilThreat(home);
        check(enemies() == 2 && lead() != null && home.isCaptured() && !home.isAttacked(), "base raid changed capture");
        for (Unit u : Groups.unit) {
            if (u.team == Team.crux) check(SeaExit.open(u.tileOn()) && sources.contains(from -> {
                SeaExit gate = SeaExit.find(home, from);
                return u.within(gate.wx(), gate.wy(), 8 * tilesize);
            }), "wrong entry side or dry spawn");
        }
        int original = lead().id;
        turns(30);
        check(enemies() == 2 && lead().id == original, "overlapping raids");
        removeRaid(data);
        Events.fire(new EventType.TurnEvent());
        check(!SeaRaids.threatened(home), "turn replayed");
        save(home);
        System.out.println("[PASS] Chorda campaign defaults, optional native turns, occupied wet border and no invasion overlap");

        // Leave the coast, then test warnings while the only loaded map is an
        // unresolved sea. No combat may be simulated in the unloaded sector.
        logic.reset();
        player.team(Team.sharded);
        planet.campaignRules.fog = true;
        FleetSea.generate(sea);
        state.set(GameState.State.playing);
        check(state.rules.fog && state.rules.staticFog, "campaign fog ignored");
        planet.campaignRules.fog = false;
        planet.applyRules(state.rules);
        data = FleetVoyages.current();
        check(SeaRaids.approaches(sea, data.plans.chart()).isEmpty(), "uncleared sea eligible");
        untilThreat(home);
        check(enemies() == 0 && !SeaRaids.threatened(sea), "off-map damage");
        SeaRaids.setEnabled(false);
        check(!SeaRaids.threatened(home), "disabled option left a queued raid");
        SeaRaids.setEnabled(true);
        untilThreat(home);
        save(sea);
        data = reload(home);
        check(enemies() == 0, "spawn on load");
        data.update();
        check(enemies() == 2 && lead() != null, "pending attack missing");
        removeRaid(data);
        state.rules.attackMode = true;
        save(home);
        data = reload(sea);
        data.encounter.phase = SeaEncounter.Phase.passage;
        state.rules.tags.put(SeaEncounter.tag, "passage");
        check(SeaRaids.approaches(sea, data.plans.chart()).isEmpty(), "empty sea eligible");
        var hull = content.unit("detuned-string-wake").spawn(player.team(), 900f, 900f);
        hull.health = 131.5f;
        int playerId = hull.id;
        check(!SeaRaids.approaches(sea, data.plans.chart()).contains(home), "known base is a raid source");
        save(sea);
        reload(home);
        untilThreat(sea);
        check(enemies() == 0, "remote raid leaked to base");
        data = reload(sea);
        // FleetSea.enter commits the destination before its first simulation tick.
        data.receive();
        save(sea);
        data = reload(sea);
        data.update();
        check(ships() == 1 && enemies() == 2 && FleetSea.cleared(sea) && !data.fighting(), "raid reopened encounter");
        check(lead() != null, "no lead ship");
        lead().health = 91.75f;
        int enemyId = lead().id;
        Groups.unit.find(u -> u.type == UnitTypes.risso && u.team == Team.crux).remove();
        SeaRaids.setEnabled(false);
        for (int i = 0; i < 3; i++) {
            save(sea);
            data = reload(sea);
            data.update();
            check(ships() == 1 && Groups.unit.getByID(playerId).health == 131.5f
                && enemies() == 1 && lead().id == enemyId && lead().health == 91.75f
                && lead().controller().getClass().getName().endsWith("$RaidAI")
                && FleetSea.cleared(sea) && SeaRaids.threatened(sea) && !data.fighting(), "raid save/load " + i);
        }
        removeRaid(data);
        save(sea);
        reload(sea).update();
        turns(30);
        check(enemies() == 0 && ships() == 1 && FleetSea.cleared(sea) && !SeaRaids.threatened(sea), "disabled after combat");
        System.out.println("[PASS] Off-map warning, cancellation, arrival, optional sea raid, three reloads and permanent passage");
    }
}
