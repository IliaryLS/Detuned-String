package detunedstring.world.campaign;

import arc.Core;
import detunedstring.world.doralia.DoraliaSystem;
import detunedstring.world.mcv.McvVictory;
import mindustry.game.Team;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Planet;
import mindustry.type.Sector;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import static detunedstring.DetunedStringMod.name;
import static mindustry.Vars.*;

/** Story completion is independent of the route taken to the map. */
public final class StoryMission {
    static final String cleared = name("story-cleared"), occupied = name("story-occupied");

    private StoryMission() {}

    static void openEbb() {
        if (!StoryLanding.surface(state.getSector()) || state.getSector().id != 15 || state.isEditor()
            || !(world.build(219, 171) instanceof LogicBuild route)) return;
        // The old bridge tutorial shrinks the playable map to 80x140, killing inbound
        // ships and hiding the required lab. Keep its signs without granting either lesson.
        state.rules.limitMapArea = false;
        String code = route.code.replace("jump routeCheck equal area 2", "set area 2\njump routeCheck always 0 0");
        if (!code.equals(route.code)) route.updateCode(code);
    }

    public static void install(Planet chorda) {
        // An empty wave list during the experiment or city prologue is not a capture.
        for (int id : new int[]{15, 2, 63}) {
            chorda.sectors.set(id, new Sector(chorda, chorda.sectors.get(id).tile) {
                @Override public boolean isCaptured() {
                    if (!info.wasCaptured || !super.isCaptured()) return false;
                    var rules = isBeingPlayed() ? state.rules : save != null && save.meta != null ? save.meta.rules : null;
                    // A previous win remains part of campaign history. It does not win a new attempt.
                    return rules == null || !rules.tags.containsKey(StoryLanding.tag)
                        || rules.tags.containsKey(occupied) && (isBeingPlayed() || !StoryLanding.retry(this));
                }

                @Override public boolean hasEnemyBase() {
                    return id != 15 && super.hasEnemyBase();
                }
            });
        }
    }

    static void rules() {
        var r = state.rules;
        if (r.tags.containsKey(occupied)) {
            if (r.sector.id != 2) r.disableWorldProcessors = false;
            return;
        }
        switch (r.sector.id) {
            case 2 -> {
                // SectorInfo.write infers attack mode from the surviving enemy cores on reload.
                r.attackMode = false;
                r.winWave = 0;
            }
            case 15 -> {
                r.disableWorldProcessors = false;
                r.winWave = 0;
                r.attackMode = false;
            }
            case 63 -> {
                r.disableWorldProcessors = false;
                r.winWave = 91; // wave is incremented when the 90th wave spawns
                if (r.tags.containsKey(cleared)) r.waves = false;
            }
        }
    }

    /** Only the two sealed demonstration pairs are instruments, never colony seeds. */
    public static boolean sample(Unit seed) {
        if (!StoryLanding.surface(state.getSector()) || state.getSector().id != 15
            || seed.team != state.rules.defaultTeam || seed.tileY() != 108) return false;
        return switch (seed.tileX()) {
            case 373 -> seed.flag == 12400004;
            case 383 -> seed.flag == 12400005;
            case 409 -> seed.flag == 12400024;
            case 419 -> seed.flag == 12400025;
            default -> false;
        };
    }

    private static boolean measured() {
        if (!(world.build(387, 100) instanceof LogicBuild lab)) return false;
        var phase = lab.executor.optionalVar("phase");
        // The western chamber publishes phase 2 only after both labelled samples survive
        // the full comparison. The eastern wither demonstration is optional.
        return phase != null && phase.num() == 2;
    }

    static boolean activeSources() {
        var node = content.block(name("activated-doralia"));
        var seed = content.unit(name("doralia-seed"));
        // Activated Doralia is a Wall. Non-ticking buildings do not belong to Groups.build.
        for (Team team : Team.all) {
            var data = state.teams.getOrNull(team);
            if (data != null && data.getCount(node) > 0) return true;
        }
        return Groups.unit.contains(u -> u.type == seed && !u.dead && u.health > 0)
            || DoraliaSystem.doraliaTeam.data().buildings.contains(b ->
                b.isValid() && DoraliaSystem.isDoraliaOre(b.tile.overlay()));
    }

    private static boolean complete(int id) {
        return switch (id) {
            case 15 -> measured();
            case 2 -> state.rules.waveTeam.cores().isEmpty() && !activeSources();
            case 63 -> state.wave >= 91 && !spawner.isSpawning()
                && !Groups.unit.contains(u -> u.team == state.rules.waveTeam && u.isEnemy() && u.isValid() && u.health > 0);
            default -> false;
        };
    }

    static void update() {
        Sector here = state.getSector();
        if (!StoryLanding.surface(here) || net.client() || state.isEditor() || !state.isGame()
            || state.gameOver || here.id == 41 || !StoryLanding.prerequisite(here)) return;
        var r = state.rules;
        if (r.tags.containsKey(occupied)) return;
        if (!r.tags.containsKey(cleared)) {
            if (!complete(here.id)) {
                if (!headless && here.id != 63) r.mission = Core.bundle.get("detuned-string.fleet.goal-" + here.id);
                return;
            }
            if (here.id == 63) r.waves = false;
            r.tags.put(cleared, "1");
        }
        if (r.defaultTeam.core() == null && !(StoryLanding.active()
            ? McvVictory.hasMarine(r.defaultTeam) : McvVictory.hasMobile(r.defaultTeam))) {
            if (!headless) r.mission = Core.bundle.get("detuned-string.fleet.await-core");
            return;
        }
        if (here.id == 2 && !complete(2)) {
            r.tags.remove(cleared);
            return;
        }
        r.tags.put(occupied, "1");
        if (here.id == 63) {
            // The old victory processor can only see fixed cores. The epilogue also
            // needs the military victory signal after a mobile occupation.
            r.objectiveFlags.add("ec_win");
            StoryLanding.cityMemory(13, 1);
        }
        r.mission = null;
        Call.sectorCapture();
        // Keep free-play lessons and optional post-war restoration available.
        if (here.id != 2) r.disableWorldProcessors = false;
        if (here.id == 15 || here.id == 2) here.planet.sectors.get(here.id == 15 ? 2 : 63).preset.unlock();
    }
}
