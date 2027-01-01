package detunedstring.world.mcv;

import arc.Core;
import arc.Events;
import arc.struct.Seq;
import detunedstring.entities.units.DetunedMcvUnit;
import detunedstring.world.campaign.StoryLanding;
import mindustry.Vars;
import mindustry.game.EventType.*;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Call;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.world.blocks.payloads.UnitPayload;
import detunedstring.world.blocks.payloads.WarpGateBlock.WarpGateBuild;

/** Count mobile cores only for victory and team elimination, never as storage buildings. */
public final class McvVictory {
    private static final Seq<Team> mobile = new Seq<>();
    private static final Seq<Team> mobileOnly = new Seq<>();
    private static final Seq<Building> inTransit = new Seq<>();
    private static Rules sampled, pending;

    private McvVictory() {}

    static void registerEvents() {
        Events.on(WorldLoadEvent.class, e -> {
            clear();
            for (Building b : Groups.build) if (b instanceof WarpGateBuild) checkTransit(b);
        });
        Events.run(Trigger.update, McvVictory::beforeCheck);
        Events.run(Trigger.beforeGameUpdate, McvVictory::restore);
        Events.run(Trigger.afterGameUpdate, McvVictory::afterUpdate);
        // The engine also checks for victory while paused, without either game-update hook.
        Events.run(Trigger.preDraw, McvVictory::restore);
    }

    static void clear() {
        restore();
        pending = null;
        mobile.clear();
        mobileOnly.clear();
        inTransit.clear();
    }

    /** An MCV inside the gate is removed from Groups.unit for the duration of the
     * windup. Count it for victory only, without turning the gate into a spawn point. */
    public static void checkTransit(Building gate) {
        if (gate.getPayload() instanceof UnitPayload p && p.unit instanceof DetunedMcvUnit) inTransit.addUnique(gate);
    }

    private static void collect() {
        mobile.clear();
        for (int i = inTransit.size - 1; i >= 0; i--) {
            Building gate = inTransit.get(i);
            if (gate.isValid() && gate.getPayload() instanceof UnitPayload p && p.unit instanceof DetunedMcvUnit
                && !p.unit.dead && p.unit.health > 0f && gate.team == p.unit.team && gate.team != Team.derelict) {
                mobile.addUnique(gate.team);
            } else {
                inTransit.remove(i);
            }
        }
        for (DetunedMcvUnit unit : McvSystem.vehicles) {
            if (unit.team != Team.derelict && unit.isValid() && unit.health > 0f
                && !mobile.contains(unit.team)) mobile.add(unit.team);
        }
    }

    private static boolean alive(Team team) {
        return team.cores().any() || mobile.contains(team);
    }

    public static boolean hasMobile(Team team) {
        collect();
        return mobile.contains(team);
    }

    public static boolean hasMarine(Team team) {
        var marine = Vars.content.unit(detunedstring.DetunedStringMod.name("marine-mcv"));
        if (Groups.unit.contains(u -> u.team == team && u.type == marine && u.isValid() && u.health > 0)) return true;
        collect();
        return inTransit.contains(b -> b.team == team && b.getPayload() instanceof UnitPayload p && p.unit.type == marine);
    }

    private static void restore() {
        if (sampled != null) sampled.canGameOver = true;
        sampled = null;
    }

    private static void beforeCheck() {
        restore();
        pending = null;
        if (Vars.net.client() || !Vars.state.isGame() || Vars.state.gameOver || Vars.state.isEditor()) return;
        if (StoryLanding.active() && !Vars.net.active()) return;
        Rules rules = Vars.state.rules;
        collect();
        updateEliminations(rules);
        if (!rules.canGameOver || mobile.isEmpty() || Vars.world.isInvalidMap()) return;
        if (!mobile.contains(rules.defaultTeam) && !rules.attackMode && !Vars.state.isCampaign()) return;

        // v160.8 samples canGameOver between update and beforeGameUpdate, then checks
        // victory AFTER units and buildings update. A core can disappear in that interval.
        // Restore the map's flag before simulation, then resolve that tick with live MCVs.
        sampled = pending = rules;
        rules.canGameOver = false;
        if (Vars.state.isPaused()) Core.app.post(McvVictory::restore);
    }

    private static void afterUpdate() {
        Rules rules = pending;
        pending = null;
        if (rules == null || rules != Vars.state.rules || Vars.net.client() || Vars.state.gameOver) return;
        collect();
        updateEliminations(rules);
        if (!rules.canGameOver) return;
        boolean campaign = Vars.state.isCampaign();
        if ((campaign || !rules.attackMode) && !alive(rules.defaultTeam)) {
            finish(rules.waveTeam);
            return;
        }
        if (!campaign && rules.attackMode) {
            // A team with only a vehicle can be absent from Teams.getActive().
            int count = 0;
            Team winner = Team.derelict;
            for (var data : Vars.state.teams.getActive()) {
                if (data.team != Team.derelict && data.isAlive()) {
                    if (count == 0) winner = data.team;
                    count++;
                }
            }
            for (Team team : mobile) {
                if (team.cores().any()) continue;
                if (count == 0) winner = team;
                count++;
            }
            if (count <= 1 || (!rules.pvp && !alive(rules.defaultTeam))) finish(winner);
            return;
        }
        if (campaign && rules.waves && Vars.spawner.countSpawns() == 0 && !alive(rules.waveTeam)) rules.waves = false;
        boolean cleared = rules.waves && Vars.state.enemies == 0 && rules.winWave > 0
            && Vars.state.wave >= rules.winWave && !Vars.spawner.isSpawning();
        if (!campaign) {
            if (cleared) finish(rules.defaultTeam);
        } else if (cleared || (rules.attackMode && !alive(rules.waveTeam))) {
            if (!rules.attackMode && rules.sector.preset != null && rules.sector.preset.attackAfterWaves) {
                rules.attackMode = true;
                rules.waves = false;
                Call.setRules(rules);
            } else {
                Call.sectorCapture();
            }
        }
    }

    private static void finish(Team winner) {
        Vars.state.gameOver = true;
        Events.fire(new GameOverEvent(winner));
    }

    private static void updateEliminations(Rules rules) {
        if (!rules.pvp || !rules.cleanupDeadTeams) {
            mobileOnly.clear();
            return;
        }
        for (int i = mobileOnly.size - 1; i >= 0; i--) {
            Team team = mobileOnly.get(i);
            if (team.cores().any() || !mobile.contains(team)) {
                mobileOnly.remove(i);
                if (!alive(team)) team.data().destroyToDerelict();
            }
        }
        for (Team team : mobile) {
            if (team.cores().isEmpty() && !mobileOnly.contains(team)) mobileOnly.add(team);
        }
    }

    // Logic posts its PvP cleanup from CoreChangeEvent. Bracket that specific posted
    // check so it cannot schedule the destruction of a team that still has an MCV.
    public static void onCoreDestroyed(Team team, Runnable destroy) {
        Rules rules = Vars.state.rules;
        if (!rules.pvp || !rules.cleanupDeadTeams || team == Team.derelict) {
            destroy.run();
            return;
        }
        boolean[] deferred = {false};
        Core.app.post(() -> {
            if (rules != Vars.state.rules || !rules.cleanupDeadTeams || team.cores().any()) return;
            collect();
            if (mobile.contains(team)) {
                deferred[0] = true;
                rules.cleanupDeadTeams = false;
            }
        });
        try {
            destroy.run();
        } finally {
            Core.app.post(() -> {
                if (deferred[0]) rules.cleanupDeadTeams = true;
            });
        }
    }
}
