package detunedstring.world.mcv;

import detunedstring.world.campaign.EbbMission;

import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.struct.ObjectIntMap;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Time;
import detunedstring.DetunedStringMod;
import detunedstring.ai.McvDeployCommand;
import detunedstring.entities.units.DetunedMcvUnit;
import detunedstring.graphics.McvFx;
import detunedstring.type.DetunedMcvUnitType;
import detunedstring.world.blocks.entangle.EntangleNetwork;
import detunedstring.world.blocks.storage.MarineCoreBlock.MarineCoreBuild;
import detunedstring.world.command.BuildingCommandSystem;
import detunedstring.world.water.WaterSurface;
import mindustry.Vars;
import mindustry.ai.UnitCommand;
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
import mindustry.io.SaveFileReader;
import mindustry.io.SaveVersion;
import mindustry.net.Administration;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.storage.CoreBlock;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/**
 * Native Java implementation of MCV mobile cores (replacing mcv-core-wp.mlog & mcv-display-wp.mlog).
 * Supports all 256 teams, cross-mod item counts (>64), core overflow reserve/refill,
 * manual hold-fire pack/deploy, and RTS McvDeployCommand integration.
 */
public final class McvSystem {
    public static final float PACK_HOLD_TICKS = 30f;   // 0.5s
    public static final float DEPLOY_HOLD_TICKS = 60f; // 1.0s
    public static final float DEPLOY_AIM_RANGE = 24f;  // manual aim only
    public static final float DEPLOY_CENTER_TOLERANCE = 0.125f; // 1/64 tile, below one screen pixel at normal zoom

    private static final int TEAM_COUNT = 256;
    private static final float REFILL_INTERVAL = 30f;
    @SuppressWarnings("unchecked")
    private static final ObjectIntMap<Item>[] teamReserves = new ObjectIntMap[TEAM_COUNT];

    private static final ObjectMap<Player, HoldState> packHolds = new ObjectMap<>();
    private static final Seq<PackOrder> packOrders = new Seq<>();
    static final Seq<DetunedMcvUnit> vehicles = new Seq<>();
    private static final ObjectMap<Unit, HoldState> deployHolds = new ObjectMap<>();
    private static final ObjectMap<Unit, PreviewState> activePreviews = new ObjectMap<>();

    private static final Rect tmpRect = new Rect();
    private static final Seq<Tile> tmpWaterTiles = new Seq<>();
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

    public static void added(DetunedMcvUnit vehicle) {
        vehicles.addUnique(vehicle);
    }

    public static void removed(DetunedMcvUnit vehicle) {
        vehicles.remove(vehicle, true);
        McvAlert.removed(vehicle);
        clearDeployPreview(vehicle);
    }

    public static void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;

        SaveVersion.addCustomChunk(DetunedStringMod.name("mcv-reserves"), new ReserveChunk());
        Events.on(EventType.SaveWriteEvent.class, e -> MarineQuota.save());
        McvRespawn.registerEvents();
        Events.on(EventType.ClientLoadEvent.class, e -> McvAlert.install());
        Events.on(EventType.ContentInitEvent.class, e -> resolveUnits());
        Events.on(EventType.ContentInitEvent.class, e -> McvAttack.install());
        Events.run(EventType.Trigger.afterGameUpdate, McvAttack::idleSquads);
        Events.on(EventType.ResetEvent.class, e -> clearAll());
        Events.on(EventType.WorldLoadEvent.class, e -> {
            packOrders.clear();
            vehicles.clear();
            for (Unit unit : Groups.unit) if (unit instanceof DetunedMcvUnit vehicle) vehicles.add(vehicle);
        });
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
            updatePackOrders(Time.delta);
            McvRespawn.update(Time.delta);
            if (Vars.net != null && Vars.net.client()) return;
            updateManualControls(Time.delta);
            enforceFogBuildZones();
        });
        Events.run(EventType.Trigger.draw, McvSystem::drawLocalOverlays);
        McvVictory.registerEvents();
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
        Block waterCore = Vars.content.block(DetunedStringMod.name("core-marine"));
        UnitType vessel = Vars.content.unit(DetunedStringMod.name("breeze"));
        if (waterCore instanceof CoreBlock && vessel instanceof DetunedMcvUnitType marine) {
            marine.coreUnitCapBonus = waterCore.unitCapModifier;
            registerPair(waterCore, vessel);
        }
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
        tmpWaterTiles.clear();
        packOrders.clear();
        vehicles.clear();
        McvRespawn.clear();
        McvVictory.clear();
        deployHolds.clear();
        activePreviews.clear();
        refillAccum = 0f;
    }

    public static ObjectIntMap<Item> reserveFor(Team team) {
        return teamReserves[team.id & 0xFF];
    }

    /** Overflow which no longer belongs to an MCV must outlive the current world session. */
    private static final class ReserveChunk implements SaveFileReader.CustomChunk {
        @Override
        public boolean writeNet() {
            return false; // only the server refills cores
        }

        @Override
        public boolean shouldWrite() {
            for (var reserve : teamReserves) {
                for (var entry : reserve) if (entry.value > 0) return true;
            }
            return false;
        }

        @Override
        public void write(DataOutput out) throws IOException {
            out.writeByte(1);
            for (var reserve : teamReserves) {
                int count = 0;
                for (var entry : reserve) if (entry.value > 0) count++;
                out.writeShort(count);
                for (var entry : reserve) {
                    if (entry.value <= 0) continue;
                    out.writeUTF(entry.key.name);
                    out.writeInt(entry.value);
                }
            }
        }

        @Override
        public void read(DataInput in) throws IOException {
            if (in.readUnsignedByte() != 1) throw new IOException("Unsupported MCV reserve version");
            for (var reserve : teamReserves) {
                reserve.clear();
                for (int count = in.readUnsignedShort(); count > 0; count--) {
                    Item item = Vars.content.item(in.readUTF());
                    int amount = in.readInt();
                    if (item != null && amount > 0) reserve.put(item, amount);
                }
            }
        }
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
                if (coreBlock.requiresWater) {
                    // Require clear water, including tiles occupied by non-solid docks.
                    if (!WaterSurface.water(t) || !floor.placeableOn || t.block() != Blocks.air) return false;
                    continue;
                }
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
        if (EbbMission.active()) return EbbMission.open() && coreBlock == Blocks.coreShard;
        if (Vars.state != null && Vars.state.isCampaign() && !uType.unlockedNowHost()) {
            return false;
        }
        return true;
    }

    public static boolean canPackCore(CoreBlock.CoreBuild core) {
        return core != null
            && core.isValid()
            && core.health > 0f
            && core.team != null
            && (!core.block.requiresWater || core.tile.getLinkedTiles(tmpWaterTiles).allMatch(WaterSurface::water))
            && (!EbbMission.active() || EbbMission.canMove(core))
            && isMcvUnlockedForCore(core.block);
    }

    /** Both RTS gestures arrive through the same native building command, including on remote clients. */
    public static boolean commandPack(CoreBlock.CoreBuild core, Vec2 target) {
        return commandPack(core, target, null);
    }

    public static boolean commandPack(CoreBlock.CoreBuild core, Vec2 target, Player issuer) {
        if (target == null || !canPackCore(core)) return false;
        for (PackOrder order : packOrders) {
            if (order.team != core.team || !order.valid()) continue;
            if (order.core == core) {
                // Retarget without restarting the animation or spawning a second vehicle.
                order.target.set(target);
                order.issuer = issuer;
                return true;
            }
        }
        packOrders.add(new PackOrder(core, target, issuer));
        return true;
    }

    private static void updatePackOrders(float delta) {
        for (int i = 0; i < packOrders.size; ) {
            PackOrder order = packOrders.get(i);
            CoreBlock.CoreBuild core = order.core;
            if (!order.valid() || !canPackCore(core)) {
                packOrders.remove(i);
                continue;
            }
            order.elapsed += delta;
            if (order.elapsed < PACK_HOLD_TICKS) {
                i++;
                continue;
            }
            packOrders.remove(i);
            // Clients animate the forwarded order. Only the authority can withdraw stock,
            // replace the building and give the newly created MCV its first waypoint.
            if (Vars.net != null && Vars.net.client()) continue;
            boolean inPlace = Vars.world.buildWorld(order.target.x, order.target.y) == core;
            Unit mcv = packCore(core, inPlace ? 90f : core.angleTo(order.target));
            if (mcv != null && !inPlace && mcv.isCommandable()) {
                mcv.command().command(UnitCommand.moveCommand);
                mcv.command().commandPosition(order.target);
                BuildingCommandSystem.packed(core, mcv, order.issuer);
            }
        }
    }

    public static Unit packCore(CoreBlock.CoreBuild core, float facingRotation) {
        if (!canPackCore(core)) return null;
        UnitType uType = unitForCore(core.block);

        Team team = core.team;
        Tile coreTile = core.tile;
        float coreX = core.x;
        float coreY = core.y;
        // Construct the replacement before touching shared storage or removing the tile.
        Unit u = uType.create(team);
        // The building and its mobile form can have very different maximum health.
        u.health = Mathf.clamp(core.healthf()) * u.maxHealth;

        // Snapshot all non-zero items before removing core
        ObjectIntMap<Item> snapshot = new ObjectIntMap<>();
        for (Item item : Vars.content.items()) {
            int amt = core.items.get(item);
            if (amt > 0) {
                snapshot.put(item, amt);
            }
        }

        // Match mcv-core-wp pack_debit: empty the pool BEFORE onRemoved() distributes
        // stock to detached vaults. Do this on peers too, before the tile change.
        for (var entry : snapshot) EntangleNetwork.setItemSynced(core, entry.key, 0);

        // Remove core tile
        if (Vars.net.server()) {
            Call.setTile(coreTile, Blocks.air, team, 0);
        } else {
            coreTile.setBlock(Blocks.air, team, 0);
        }

        if (coreTile.build == core) {
            for (var entry : snapshot) EntangleNetwork.setItemSynced(core, entry.key, entry.value);
            return null;
        }

        u.set(coreX, coreY);
        u.rotation = facingRotation;
        if (core instanceof MarineCoreBuild marine && u instanceof DetunedMcvUnit ship) marine.seal(ship);

        // Credit the surviving pool up to its new capacity. A separately populated
        // pool belongs to someone else, so keep the withdrawal aboard the vehicle.
        CoreBlock.CoreBuild survivor = team.core();
        int capacity = survivor != null && survivor.items.empty() ? survivor.storageCapacity : 0;
        DetunedMcvUnit mcvUnit = (u instanceof DetunedMcvUnit dm
            && (!(uType instanceof DetunedMcvUnitType mt) || mt.carryOverflowItems)) ? dm : null;
        ObjectIntMap<Item> reserve = reserveFor(team);
        for (ObjectIntMap.Entry<Item> e : snapshot) {
            int credit = Math.min(capacity, e.value);
            if (credit > 0) EntangleNetwork.setItemSynced(survivor, e.key, credit);
            int overflow = e.value - credit;
            if (overflow > 0) {
                var destination = mcvUnit == null ? reserve : mcvUnit.carriedItems;
                destination.increment(e.key, 0, overflow);
            }
        }

        u.add();

        McvFx.playEffect(McvFx.packEffect, coreX, coreY, McvFx.COLOR_ACCENT);
        return u;
    }

    public static CoreBlock.CoreBuild deployMcv(Unit mcv, int anchorX, int anchorY) {
        if (mcv == null || mcv.dead || mcv.health <= 0f || !mcv.isAdded() || mcv.team == null) return null;
        Block coreBlock = coreForUnit(mcv.type);
        if (coreBlock == null) return null;
        if (!canDeployAt(mcv.team, coreBlock, anchorX, anchorY, mcv)) return null;

        Team team = mcv.team;
        float healthFraction = Mathf.clamp(mcv.healthf());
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

        core.health = healthFraction * core.maxHealth;
        if (healthFraction < 1f) core.healthChanged(); // Repair targets and server health snapshots.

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
            if (core instanceof MarineCoreBuild marine) marine.unpack(dm);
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

    public static float deployHoldTicks(Unit unit) {
        return unit.type instanceof DetunedMcvUnitType mt && mt.deployHoldSeconds > 0f
            ? mt.deployHoldSeconds * Time.toSeconds : DEPLOY_HOLD_TICKS;
    }

    public static float deployProgress(Unit unit, int anchorX, int anchorY) {
        PreviewState st = activePreviews.get(unit);
        return st != null && st.valid && st.anchorX == anchorX && st.anchorY == anchorY && Time.time <= st.expireTime
            ? st.progress : 0f;
    }

    // The server runs McvDeployAI. Remote clients can animate the confirmed blueprint
    // from replicated command/position data, but never complete deployment themselves.
    public static void updateClientPreview(Unit unit) {
        var cmd = unit.isCommandable() ? unit.command() : null;
        Block core = coreForUnit(unit.type);
        if (core == null || Vars.player == null || unit.team != Vars.player.team() || cmd == null
            || cmd.currentCommand() != McvDeployCommand.deployCommand || cmd.targetPos == null) {
            clearDeployPreview(unit);
            return;
        }
        int x = anchorTileX(cmd.targetPos.x, core.size), y = anchorTileY(cmd.targetPos.y, core.size);
        if (!unit.within(x * Vars.tilesize + core.offset, y * Vars.tilesize + core.offset, DEPLOY_CENTER_TOLERANCE)
            || !canDeployAt(unit.team, core, x, y, unit)) {
            clearDeployPreview(unit);
            return;
        }
        float progress = deployProgress(unit, x, y) + Time.delta / deployHoldTicks(unit);
        recordDeployPreview(unit, x, y, core.size, true, Mathf.clamp(progress));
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
                        && canPackCore(core) && !packOrders.contains(order -> order.core == core)) {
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

        for (PackOrder order : packOrders) {
            if (order.team == Vars.player.team() && order.valid()) {
                CoreBlock.CoreBuild core = order.core;
                McvFx.drawPackCommand(core.x, core.y, core.block.size, order.elapsed / PACK_HOLD_TICKS);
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

    private static final class PackOrder {
        final CoreBlock.CoreBuild core;
        final Team team;
        final Vec2 target;
        Player issuer;
        float elapsed;

        PackOrder(CoreBlock.CoreBuild core, Vec2 target, Player issuer) {
            this.core = core;
            this.issuer = issuer;
            this.team = core.team;
            this.target = target.cpy();
        }

        boolean valid() {
            return core.team == team && core.isValid() && !core.dead() && Vars.world.build(core.pos()) == core;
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
