package detunedstring.world.mcv;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.struct.ObjectMap;
import arc.util.Time;
import detunedstring.entities.abilities.DiveAbility;
import detunedstring.graphics.McvFx;
import mindustry.Vars;
import mindustry.content.Fx;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

/** Player spawning only. A vehicle never joins Team.cores() or the shared item pool. */
public final class McvRespawn {
    private static final float buildTicks = 3f * Time.toSeconds;
    private static final ObjectMap<Player, Construction> builds = new ObjectMap<>();

    private McvRespawn() {}

    static void registerEvents() {
        Events.on(EventType.WorldLoadEvent.class, e -> clear());
        Events.on(EventType.PlayerLeave.class, e -> builds.remove(e.player));
        Events.on(EventType.UnitChangeEvent.class, e -> {
            if (e.unit != null) builds.remove(e.player);
        });
        Events.run(EventType.Trigger.drawOver, McvRespawn::draw);
    }

    static void clear() {
        builds.clear();
    }

    private static final class Construction {
        final Unit vehicle;
        final Team team;
        final CoreBlock core;
        float elapsed;

        Construction(Unit vehicle) {
            this.vehicle = vehicle;
            team = vehicle.team;
            core = (CoreBlock)McvSystem.coreForUnit(vehicle.type);
        }

        boolean valid(Player player) {
            return player.team() == team && vehicle.team == team && vehicle.isValid() && vehicle.health > 0f
                && McvSystem.coreForUnit(vehicle.type) == core && eligible(core);
        }
    }

    private static boolean eligible(CoreBlock core) {
        return core.allowSpawn && core.unitType != null && core.unitType.supportsEnv(Vars.state.rules.env);
    }

    // Extend Player.bestCore's ordering. A stationary core wins an exact tie.
    private static Unit bestVehicle(Player player, CoreBuild fixed) {
        int size = fixed != null && eligible((CoreBlock)fixed.block) ? fixed.block.size : 0;
        float distance = size == 0 ? Float.POSITIVE_INFINITY : fixed.dst2(player);
        Unit best = null;
        for (Unit unit : McvSystem.vehicles) {
            if (unit.team != player.team() || !unit.isValid() || unit.health <= 0f) continue;
            if (!(McvSystem.coreForUnit(unit.type) instanceof CoreBlock core) || !eligible(core)) continue;
            float d = unit.dst2(player);
            if (core.size > size || (core.size == size && d < distance)) {
                best = unit;
                size = core.size;
                distance = d;
            }
        }
        return best;
    }

    // Player.update may request a spawn again every 60 ticks. Keep building at the
    // original vehicle even if another of the same tier drives past in the meantime.
    public static boolean request(Player player, CoreBuild fixed) {
        if (Vars.state.gameOver || player == null || !player.dead() || player.team() == Team.derelict
            || (fixed != null && (player.team() != fixed.team || !fixed.isValid()))) return false;
        Construction current = builds.get(player);
        if (current != null && current.valid(player)) return true;
        builds.remove(player);
        Unit mcv = bestVehicle(player, fixed);
        if (mcv == null) return false;
        builds.put(player, new Construction(mcv));
        return true;
    }

    static void update(float delta) {
        if (Vars.state.gameOver) {
            clear();
            return;
        }
        for (Player player : Groups.player) {
            if (!player.dead()) continue;
            Construction build = builds.get(player);
            if (build != null && !build.valid(player)) {
                builds.remove(player);
                build = null;
            }
            // Count the first second as part of construction. A negative timer is the
            // native campaign landing delay. Without a core the native timer never runs.
            if (build == null) {
                if (player.deathTimer < 0f || (player.deathTimer > 0f && player.team().cores().any())) continue;
                if (!request(player, player.bestCore())) continue;
                build = builds.get(player);
            }
            build.elapsed = Math.min(buildTicks, build.elapsed + delta);
            if (!Vars.headless && player == Vars.player && Core.camera != null) {
                Core.camera.position.lerpDelta(build.vehicle, 0.12f);
            }
            if (build.elapsed >= buildTicks && !Vars.net.client()) {
                builds.remove(player);
                player.deathTimer = 0f;
                spawn(player, build.vehicle);
            }
        }
    }

    private static void draw() {
        if (Vars.headless || Vars.player == null || builds.isEmpty()) return;
        Construction local = builds.get(Vars.player);
        for (var entry : builds) {
            Construction build = entry.value;
            if (build.team != Vars.player.team() || !build.valid(entry.key)) continue;
            if (local != null && local != build && local.vehicle == build.vehicle) continue;
            McvFx.drawPlayerBuild(build.vehicle, build.core.unitType, build.elapsed / buildTicks);
        }
    }

    // Call.playerSpawn requires a real core tile. Mirror v160.8 CoreBlock.playerSpawn
    // at the vehicle's current position and leave its controller and cargo alone.
    private static void spawn(Player player, Unit mcv) {
        CoreBlock core = (CoreBlock)McvSystem.coreForUnit(mcv.type);
        Unit unit = core.unitType.create(player.team());
        for (var mount : unit.mounts) mount.reload = mount.weapon.reload;
        player.set(mcv);
        unit.set(mcv);
        unit.rotation(90f);
        unit.impulse(0f, 3f);
        unit.spawnedByCore(true);
        DiveAbility.launchFromMcv(unit, mcv);
        unit.controller(player);
        unit.add();
        McvFx.playEffect(Fx.spawn, mcv.x, mcv.y, Color.white);
        if (Vars.state.isCampaign() && player == Vars.player) core.unitType.unlock();
    }
}
