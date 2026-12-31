package detunedstring.world.mcv;

import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.struct.ObjectIntMap;
import arc.struct.ObjectMap;
import arc.util.Time;
import detunedstring.DetunedStringMod;
import detunedstring.entities.units.DetunedMcvUnit;
import detunedstring.graphics.McvFx;
import detunedstring.type.DetunedMcvUnitType;
import detunedstring.world.blocks.entangle.EntangleNetwork;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.entities.units.BuildPlan;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.game.Teams;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.net.Administration;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.storage.CoreBlock;

/**
 * Native Java implementation of MCV mobile cores (replacing mcv-core-wp.mlog & mcv-display-wp.mlog).
 * Supports all 256 teams, cross-mod item counts (>64), core overflow reserve/refill,
 * manual hold-fire pack/deploy, and RTS McvDeployCommand integration.
 */
public final class McvSystem {
    public static final float PACK_HOLD_TICKS = 30f;   // 0.5s
    public static final float DEPLOY_HOLD_TICKS = 60f; // 1.0s
    public static final float DEPLOY_AIM_RANGE = 24f;  // 3 tiles
    public static int keepLastCores = 1;

    private static final int TEAM_COUNT = 256;
    private static final float REFILL_INTERVAL = 30f;
    @SuppressWarnings("unchecked")
    private static final ObjectIntMap<Item>[] teamReserves = new ObjectIntMap[TEAM_COUNT];

    private static final ObjectMap<Player, HoldState> packHolds = new ObjectMap<>();
    private static final ObjectMap<Unit, HoldState> deployHolds = new ObjectMap<>();
    private static final ObjectMap<Unit, PreviewState> activePreviews = new ObjectMap<>();

    private static final Rect tmpRect = new Rect();
    private static final boolean[] tmpBlocked = new boolean[1];

    private static final ObjectMap<Block, UnitType> coreToUnit = new ObjectMap<>();
    private static final ObjectMap<UnitType, Block> unitToCore = new ObjectMap<>();
    private static boolean defaultsRegistered = false;
    private static float refillAccum = 0f;
    private static boolean eventsRegistered = false;
    private static boolean actionFilterInstalled = false;

    static {
        for (int i = 0; i < TEAM_COUNT; i++) {
            teamReserves[i] = new ObjectIntMap<>();
        }
    }

    private McvSystem() {}

    public static void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;

        Events.on(EventType.ContentInitEvent.class, e -> resolveUnits());
        Events.on(EventType.ResetEvent.class, e -> clearAll());
        Events.on(EventType.ServerLoadEvent.class, e -> installActionFilter());
        Events.on(EventType.BuildSelectEvent.class, e -> {
            if (e.breaking || e.tile == null || e.team == null) return;
            if (Vars.state == null || Vars.state.rules == null || !Vars.state.rules.fog) return;
            if (isWithinFogBuildZone(e.team, e.tile.worldx(), e.tile.worldy())) return;

            if ((Vars.net == null || !Vars.net.client())
                && e.tile.build instanceof ConstructBlock.ConstructBuild) {
                e.tile.setAir();
            }
            if (e.builder != null && e.builder.plans != null) {
                pruneUnitPlans(e.builder);
            }
        });
        Events.run(EventType.Trigger.update, () -> {
            if (Vars.state == null || !Vars.state.isPlaying() || Vars.state.isPaused()) return;
            if (Vars.net != null && Vars.net.client()) return;
            updateManualControls(Time.delta);
            enforceFogBuildZones();
        });
        Events.run(EventType.Trigger.draw, McvSystem::drawLocalOverlays);
        installActionFilter();
    }

    private static void installActionFilter() {
        if (actionFilterInstalled || Vars.netServer == null || Vars.netServer.admins == null) return;
        actionFilterInstalled = true;
        Vars.netServer.admins.addActionFilter(action -> {
            if (action.type == Administration.ActionType.placeBlock
                && Vars.state != null && Vars.state.rules != null && Vars.state.rules.fog
                && action.tile != null && action.player != null) {
                return isWithinFogBuildZone(action.player.team(), action.tile.worldx(), action.tile.worldy());
            }
            return true;
        });
    }

    public static void resolveUnits() {
        if (Vars.content == null) return;
        registerPair(Blocks.coreShard, Vars.content.unit(DetunedStringMod.name("aleph")));
        registerPair(Blocks.coreFoundation, Vars.content.unit(DetunedStringMod.name("bet")));
        registerPair(Blocks.coreNucleus, Vars.content.unit(DetunedStringMod.name("gimel")));
        defaultsRegistered = !coreToUnit.isEmpty();
    }

    public static void registerPair(Block core, UnitType unit) {
        if (core == null || unit == null) return;
        coreToUnit.put(core, unit);
        unitToCore.put(unit, core);
    }

    private static void ensureResolved() {
        if (!defaultsRegistered && Vars.content != null) {
            resolveUnits();
        }
    }

    public static void clearAll() {
        for (int i = 0; i < TEAM_COUNT; i++) {
            teamReserves[i].clear();
        }
        packHolds.clear();
        deployHolds.clear();
        activePreviews.clear();
        refillAccum = 0f;
    }

    public static ObjectIntMap<Item> reserveFor(Team team) {
        return teamReserves[team.id & 0xFF];
    }

    public static UnitType unitForCore(Block coreBlock) {
        ensureResolved();
        return coreBlock != null ? coreToUnit.get(coreBlock) : null;
    }

    public static Block coreForUnit(UnitType unitType) {
        ensureResolved();
        return unitType != null ? unitToCore.get(unitType) : null;
    }

    public static boolean isMcv(UnitType unitType) {
        return coreForUnit(unitType) != null;
    }

    public static int anchorTileX(float worldX, int size) {
        return (size % 2 == 1)
            ? Math.round(worldX / Vars.tilesize)
            : (int) Math.floor(worldX / Vars.tilesize);
    }

    public static int anchorTileY(float worldY, int size) {
        return (size % 2 == 1)
            ? Math.round(worldY / Vars.tilesize)
            : (int) Math.floor(worldY / Vars.tilesize);
    }

    public static boolean isInsideEnemyCoreNoBuildZone(Team team, float worldX, float worldY) {
        if (team == null || Vars.state == null || Vars.state.rules == null || Vars.state.teams == null) {
            return false;
        }
        if (Vars.state.rules.polygonCoreProtection) {
            float nearestDst2 = Float.MAX_VALUE;
            CoreBlock.CoreBuild nearest = null;
            for (Teams.TeamData td : Vars.state.teams.present) {
                if (td == null || td.cores == null) continue;
                for (CoreBlock.CoreBuild c : td.cores) {
                    if (c == null || !c.isValid()) continue;
                    float d2 = c.dst2(worldX, worldY);
                    if (d2 < nearestDst2) {
                        nearestDst2 = d2;
                        nearest = c;
                    }
                }
            }
            return nearest != null && nearest.team != team;
        }

        float radius = Vars.state.rules.enemyCoreBuildRadius;
        if (radius <= 0f) return false;
        for (Teams.TeamData td : Vars.state.teams.present) {
            if (td == null || td.team == team || td.cores == null) continue;
            for (CoreBlock.CoreBuild c : td.cores) {
                if (c == null || !c.isValid()) continue;
                if (Mathf.within(c.x, c.y, worldX, worldY, radius)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean isWithinFogBuildZone(Team team, float worldX, float worldY) {
        if (Vars.state == null || Vars.state.rules == null || !Vars.state.rules.fog) return true;
        if (team == null) return false;
        float radius = Vars.state.rules.enemyCoreBuildRadius;
        if (radius <= 0f) return true;
        if (isInsideEnemyCoreNoBuildZone(team, worldX, worldY)) return false;

        for (CoreBlock.CoreBuild c : team.cores()) {
            if (c != null && c.isValid() && Mathf.within(c.x, c.y, worldX, worldY, radius)) {
                return true;
            }
        }
        if (Groups.unit != null) {
            for (Unit u : Groups.unit) {
                if (u == null || u.dead || u.team != team || !isMcv(u.type)) continue;
                if (Mathf.within(u.x, u.y, worldX, worldY, radius)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void pruneUnitPlans(Unit u) {
        if (u == null || u.plans == null || u.plans.isEmpty()) return;
        for (int i = u.plans.size - 1; i >= 0; i--) {
            BuildPlan plan = u.plans.get(i);
            if (plan == null || plan.breaking) continue;
            if (!isWithinFogBuildZone(u.team, plan.drawx(), plan.drawy())) {
                u.plans.removeIndex(i);
            }
        }
    }

    public static void enforceFogBuildZones() {
        if (Vars.state == null || Vars.state.rules == null || !Vars.state.rules.fog) return;
        if (Vars.net != null && Vars.net.client()) return;
        if (Groups.unit == null) return;
        for (Unit u : Groups.unit) {
            if (u == null || u.plans == null || u.plans.isEmpty()) continue;
            pruneUnitPlans(u);
        }
    }

    public static boolean canDeployAt(Team team, Block coreBlock, int anchorX, int anchorY, Unit ignoreUnit) {
        if (team == null || coreBlock == null || Vars.world == null || Vars.world.tiles == null) return false;
        float centerX = anchorX * Vars.tilesize + coreBlock.offset;
        float centerY = anchorY * Vars.tilesize + coreBlock.offset;
        if (isInsideEnemyCoreNoBuildZone(team, centerX, centerY)) {
            return false;
        }
        int size = coreBlock.size;
        int offset = -(size - 1) / 2;
        int minX = anchorX + offset;
        int minY = anchorY + offset;
        int maxX = minX + size - 1;
        int maxY = minY + size - 1;

        if (minX < 0 || minY < 0 || maxX >= Vars.world.width() || maxY >= Vars.world.height()) {
            return false;
        }

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                Tile t = Vars.world.tile(x, y);
                if (t == null) return false;
                Floor floor = t.floor();
                if (floor == null
                    || !floor.placeableOn
                    || floor.isDeep()
                    || floor == Blocks.space
                    || floor == Blocks.empty
                    || floor == Blocks.tar
                    || floor == Blocks.cryofluid
                    || floor == Blocks.slag
                    || floor == Blocks.arkyciteFloor) {
                    return false;
                }
                Block blk = t.block();
                if (blk != Blocks.air) {
                    if (blk.solid) return false;
                    if (t.build != null && t.build.team != team) return false;
                }
            }
        }

        // Check ground unit clearance across full footprint world bounds
        tmpRect.set(
            (minX - 0.5f) * Vars.tilesize,
            (minY - 0.5f) * Vars.tilesize,
            size * Vars.tilesize,
            size * Vars.tilesize
        );
        tmpBlocked[0] = false;
        if (Groups.unit != null) {
            for (Unit u : Groups.unit) {
                if (u == null || u == ignoreUnit || u.dead || u.isFlying()) continue;
                float r = u.hitSize * 0.5f;
                if (tmpRect.overlaps(u.x - r, u.y - r, r * 2f, r * 2f)) {
                    tmpBlocked[0] = true;
                    break;
                }
            }
        }
        return !tmpBlocked[0];
    }

    public static boolean isMcvUnlockedForCore(Block coreBlock) {
        UnitType uType = unitForCore(coreBlock);
        if (uType == null || uType.isBanned()) return false;
        if (Vars.state != null && Vars.state.isCampaign() && !uType.unlockedNowHost()) {
            return false;
        }
        return true;
    }

    public static boolean canPackCore(CoreBlock.CoreBuild core) {
        return core != null
            && core.isValid()
            && core.team != null
            && core.team.cores().size > keepLastCores
            && isMcvUnlockedForCore(core.block);
    }

    public static Unit packCore(CoreBlock.CoreBuild core, float facingRotation) {
        if (!canPackCore(core)) return null;
        UnitType uType = unitForCore(core.block);

        Team team = core.team;
        Tile coreTile = core.tile;
        float coreX = core.x;
        float coreY = core.y;
        float coreHp = core.health;

        // Snapshot all non-zero items before removing core
        ObjectIntMap<Item> snapshot = new ObjectIntMap<>();
        for (Item item : Vars.content.items()) {
            int amt = core.items.get(item);
            if (amt > 0) {
                snapshot.put(item, amt);
            }
        }

        // Remove core tile
        if (Vars.net.server()) {
            Call.setTile(coreTile, Blocks.air, team, 0);
        } else {
            coreTile.setBlock(Blocks.air, team, 0);
        }

        // Spawn matching MCV unit preserving health
        Unit u = uType.create(team);
        u.set(coreX, coreY);
        u.rotation = facingRotation;
        u.health = Math.min(coreHp, u.maxHealth);

        // Preserve any overflow lost when team storage capacity shrank (prefer per-unit cargo)
        CoreBlock.CoreBuild survivor = team.core();
        DetunedMcvUnit mcvUnit = (u instanceof DetunedMcvUnit dm
            && (!(uType instanceof DetunedMcvUnitType mt) || mt.carryOverflowItems)) ? dm : null;
        ObjectIntMap<Item> reserve = reserveFor(team);
        for (ObjectIntMap.Entry<Item> e : snapshot) {
            int remaining = survivor != null ? survivor.items.get(e.key) : 0;
            int lost = e.value - remaining;
            if (lost > 0) {
                if (mcvUnit != null) {
                    mcvUnit.carriedItems.increment(e.key, 0, lost);
                } else {
                    reserve.increment(e.key, 0, lost);
                }
            }
        }

        u.add();

        McvFx.playEffect(McvFx.packEffect, coreX, coreY, McvFx.COLOR_ACCENT);
        return u;
    }

    public static CoreBlock.CoreBuild deployMcv(Unit mcv, int anchorX, int anchorY) {
        if (mcv == null || mcv.dead || !mcv.isAdded() || mcv.team == null) return null;
        Block coreBlock = coreForUnit(mcv.type);
        if (coreBlock == null) return null;
        if (!canDeployAt(mcv.team, coreBlock, anchorX, anchorY, mcv)) return null;

        Team team = mcv.team;
        float hp = mcv.health;
        Tile anchorTile = Vars.world.tile(anchorX, anchorY);
        if (anchorTile == null) return null;

        if (Vars.net.server()) {
            Call.setTile(anchorTile, coreBlock, team, 0);
        } else {
            anchorTile.setBlock(coreBlock, team, 0);
        }

        if (!(anchorTile.build instanceof CoreBlock.CoreBuild core)
            || core.block != coreBlock
            || core.team != team) {
            return null;
        }

        core.health = Math.min(hp, core.maxHealth);

        // Transfer per-unit carried cargo back into the deployed core (overflow falls back to team reserve)
        if (mcv instanceof DetunedMcvUnit dm) {
            dm.deploying = true;
            ObjectIntMap<Item> reserve = reserveFor(team);
            int cap = core.storageCapacity;
            for (ObjectIntMap.Entry<Item> e : dm.carriedItems) {
                int amt = e.value;
                if (e.key == null || amt <= 0) continue;
                int cur = core.items.get(e.key);
                int free = Math.max(0, cap - cur);
                int give = Math.min(amt, free);
                if (give > 0) {
                    EntangleNetwork.setItemSynced(core, e.key, cur + give);
                }
                int rem = amt - give;
                if (rem > 0) {
                    reserve.increment(e.key, 0, rem);
                }
            }
            dm.carriedItems.clear();
        }

        // Cleanly despawn MCV without death explosion
        if (Vars.net.server()) {
            Call.unitDespawn(mcv);
        } else {
            mcv.remove();
        }

        clearDeployPreview(mcv);
        deployHolds.remove(mcv);

        refillTeamReserve(team);
        McvFx.playEffect(McvFx.deployEffect, core.x, core.y, McvFx.COLOR_VALID);
        return core;
    }

    public static void refillTeamReserve(Team team) {
        if (team == null) return;
        CoreBlock.CoreBuild core = team.core();
        if (core == null || !core.isValid()) return;
        ObjectIntMap<Item> reserve = reserveFor(team);
        if (reserve.size == 0) return;

        int cap = core.storageCapacity;
        if (cap <= 0) return;

        for (ObjectIntMap.Entry<Item> e : reserve) {
            int held = e.value;
            if (held <= 0) continue;
            int cur = core.items.get(e.key);
            int free = cap - cur;
            if (free <= 0) continue;
            int give = Math.min(held, free);
            EntangleNetwork.setItemSynced(core, e.key, cur + give);
            reserve.put(e.key, held - give);
        }
    }

    public static void recordDeployPreview(Unit unit, int anchorX, int anchorY, int size, boolean valid, float progress) {
        if (unit == null) return;
        PreviewState st = activePreviews.get(unit);
        if (st == null) {
            st = new PreviewState();
            activePreviews.put(unit, st);
        }
        st.anchorX = anchorX;
        st.anchorY = anchorY;
        st.size = size;
        st.valid = valid;
        st.progress = progress;
        st.expireTime = Time.time + 6f;
    }

    public static void clearDeployPreview(Unit unit) {
        if (unit != null) activePreviews.remove(unit);
    }

    public static void updateManualControls(float delta) {
        ensureResolved();
        if (Groups.player != null) {
            for (Player player : Groups.player) {
                if (player == null) continue;
                Unit u = player.unit();
                if (u == null || u.dead || !player.shooting) {
                    packHolds.remove(player);
                    if (u != null) deployHolds.remove(u);
                    continue;
                }

                if (isMcv(u.type)) {
                    packHolds.remove(player);
                    Block coreBlock = coreForUnit(u.type);
                    float aimX = Mathf.dst(u.x, u.y, u.aimX, u.aimY) <= DEPLOY_AIM_RANGE ? u.aimX : u.x;
                    float aimY = Mathf.dst(u.x, u.y, u.aimX, u.aimY) <= DEPLOY_AIM_RANGE ? u.aimY : u.y;
                    int tx = anchorTileX(aimX, coreBlock.size);
                    int ty = anchorTileY(aimY, coreBlock.size);

                    if (canDeployAt(u.team, coreBlock, tx, ty, u)) {
                        HoldState hs = deployHolds.get(u);
                        if (hs == null || hs.anchorX != tx || hs.anchorY != ty) {
                            hs = new HoldState(null, tx, ty, 0f);
                            deployHolds.put(u, hs);
                        }
                        hs.progress += delta;
                        recordDeployPreview(u, tx, ty, coreBlock.size, true, Mathf.clamp(hs.progress / DEPLOY_HOLD_TICKS));
                        if (hs.progress >= DEPLOY_HOLD_TICKS) {
                            deployHolds.remove(u);
                            deployMcv(u, tx, ty);
                        }
                    } else {
                        deployHolds.remove(u);
                        recordDeployPreview(u, tx, ty, coreBlock.size, false, 0f);
                    }
                } else {
                    deployHolds.remove(u);
                    Building b = Vars.world.buildWorld(player.mouseX, player.mouseY);
                    if (b instanceof CoreBlock.CoreBuild core
                        && core.team == player.team()
                        && canPackCore(core)) {
                        HoldState hs = packHolds.get(player);
                        if (hs == null || hs.targetCore != core) {
                            hs = new HoldState(core, core.tileX(), core.tileY(), 0f);
                            packHolds.put(player, hs);
                        }
                        hs.progress += delta;
                        if (hs.progress >= PACK_HOLD_TICKS) {
                            packHolds.remove(player);
                            packCore(core, u.rotation + 180f);
                        }
                    } else {
                        packHolds.remove(player);
                    }
                }
            }
        }

        // Periodic reserve refill for teams with held overflow items
        refillAccum += delta;
        if (refillAccum >= REFILL_INTERVAL) {
            refillAccum -= REFILL_INTERVAL;
            for (int id = 0; id < TEAM_COUNT; id++) {
                if (teamReserves[id].size > 0) {
                    refillTeamReserve(Team.get(id));
                }
            }
        }
    }

    public static void drawLocalOverlays() {
        if (Vars.headless || Vars.player == null) return;
        Unit u = Vars.player.unit();
        if (u != null && !u.dead && isMcv(u.type)) {
            PreviewState st = activePreviews.get(u);
            if (st != null && Time.time <= st.expireTime) {
                McvFx.drawFootprintPreview(st.anchorX, st.anchorY, st.size, st.valid, st.progress);
            } else {
                Block coreBlock = coreForUnit(u.type);
                float aimX = Mathf.dst(u.x, u.y, u.aimX, u.aimY) <= DEPLOY_AIM_RANGE ? u.aimX : u.x;
                float aimY = Mathf.dst(u.x, u.y, u.aimX, u.aimY) <= DEPLOY_AIM_RANGE ? u.aimY : u.y;
                int tx = anchorTileX(aimX, coreBlock.size);
                int ty = anchorTileY(aimY, coreBlock.size);
                boolean valid = canDeployAt(u.team, coreBlock, tx, ty, u);
                McvFx.drawFootprintPreview(tx, ty, coreBlock.size, valid, 0f);
            }
        }

        HoldState pack = packHolds.get(Vars.player);
        if (pack != null && pack.targetCore != null && pack.targetCore.isValid()) {
            McvFx.drawPackProgress(
                pack.targetCore.x,
                pack.targetCore.y,
                pack.targetCore.block.size,
                Mathf.clamp(pack.progress / PACK_HOLD_TICKS)
            );
        }

        // Fog-of-war buildable radius rings around friendly cores and MCVs
        if (Vars.state != null && Vars.state.rules != null && Vars.state.rules.fog) {
            float radius = Vars.state.rules.enemyCoreBuildRadius;
            if (radius > 0f) {
                Team team = Vars.player.team();
                boolean placing = Vars.control != null && Vars.control.input != null && Vars.control.input.block != null;
                float alpha = placing ? 0.55f : 0.18f;
                float prevZ = Draw.z();
                Draw.z(Layer.overlayUI - 1f);
                Lines.stroke(placing ? 1.5f : 1.0f);
                Draw.color(team != null ? team.color : Color.gold, alpha);

                if (team != null) {
                    for (CoreBlock.CoreBuild c : team.cores()) {
                        if (c != null && c.isValid()) {
                            Lines.dashCircle(c.x, c.y, radius);
                        }
                    }
                    if (Groups.unit != null) {
                        for (Unit unit : Groups.unit) {
                            if (unit != null && !unit.dead && unit.team == team && isMcv(unit.type)) {
                                Lines.dashCircle(unit.x, unit.y, radius);
                            }
                        }
                    }
                }
                Draw.reset();
                Draw.z(prevZ);
            }
        }
    }

    private static final class HoldState {
        final CoreBlock.CoreBuild targetCore;
        final int anchorX;
        final int anchorY;
        float progress;

        HoldState(CoreBlock.CoreBuild targetCore, int anchorX, int anchorY, float progress) {
            this.targetCore = targetCore;
            this.anchorX = anchorX;
            this.anchorY = anchorY;
            this.progress = progress;
        }
    }

    private static final class PreviewState {
        int anchorX;
        int anchorY;
        int size;
        boolean valid;
        float progress;
        float expireTime;
    }
}
