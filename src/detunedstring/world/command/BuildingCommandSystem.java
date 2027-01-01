package detunedstring.world.command;

import arc.Core;
import arc.Events;
import arc.func.Intf;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.struct.IntMap;
import arc.struct.IntSeq;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Time;
import detunedstring.DetunedStringMod;
import detunedstring.world.blocks.payloads.WarpGateBlock.WarpGateBuild;
import detunedstring.world.blocks.storage.MarineCoreBlock;
import detunedstring.world.mcv.McvCoreBuild;
import detunedstring.world.mcv.McvSystem;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.input.InputHandler;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.storage.CoreBlock;

import java.nio.ByteBuffer;

/**
 * Native RTS command integration for Cores and Turrets.
 * - Cores (shard, foundation, nucleus): overrides CoreBuild.isCommandable() so friendly cores
 *   can actually be selected in RTS command mode (vanilla hardcodes false during gameplay).
 *   Adds a native "Pack Core" command button inside PlacementFragment.commandTable.
 * - Turrets (all vanilla & mod Turret blocks): selectable in RTS command mode with three explicit
 *   commands inside PlacementFragment.commandTable:
 *   1. Focus: right-clicking an enemy locks the target. Empty ground clears the lock.
 *   2. Force Attack: right-clicking any coordinate force-fires that exact spot.
 *   3. Hold Fire: suppress autonomous fire until a mode button or self-tap releases it.
 *   Automatic targeting has no active button. Pressing the selected button restores it.
 */
public final class BuildingCommandSystem {
    public static final Vec2 CMD_ENABLE_FORCE_ATTACK = new Vec2(-10001f, -10001f);
    public static final Vec2 CMD_AUTO = new Vec2(-10002f, -10002f);
    public static final Vec2 CMD_DISABLE_FORCE_ATTACK = CMD_AUTO; // Original public name for the same order.
    public static final Vec2 CMD_HOLD_FIRE = new Vec2(-10003f, -10003f);
    public static final Vec2 CMD_FOCUS_TARGET = new Vec2(-10004f, -10004f);

    public enum TurretOrderMode {
        FOCUS_READY,
        TARGET_UNIT,
        TARGET_BUILDING,
        FORCE_READY,
        FORCE_POSITION,
        HOLD_FIRE
    }

    public static final class TurretOrder {
        private final Turret.TurretBuild source;
        private final Team team;
        public final TurretOrderMode mode;
        public final Player issuer;
        public final Unit targetUnit;
        public final Building targetBuild;
        public final Vec2 forcePos = new Vec2();

        private TurretOrder(Player issuer, Turret.TurretBuild source, TurretOrderMode mode, Unit targetUnit, Building targetBuild, Vec2 pos) {
            this.issuer = issuer;
            this.source = source;
            this.team = source.team;
            this.mode = mode;
            this.targetUnit = targetUnit;
            this.targetBuild = targetBuild;
            if (pos != null) {
                this.forcePos.set(pos);
            }
        }

        private boolean belongsTo(Turret.TurretBuild turret) {
            return source == turret && team == turret.team;
        }
    }

    // Native shoot/shootp writes 120 ticks. RTS renews its own short control
    // window each step. Once a processor takes over, drop the order permanently.
    private static final float orderTicks = 20f;

    static boolean selectable(Building b) {
        if (!(b instanceof Turret.TurretBuild t)) return true;
        if (!((Turret)t.block).playerControllable || !t.canControl()) return false;
        if (!t.logicControlled()) return true;
        TurretOrder order = getTurretOrder(t);
        return t.logicControlTime <= orderTicks && order != null
            && order.mode != TurretOrderMode.FOCUS_READY && order.mode != TurretOrderMode.FORCE_READY;
    }

    private static final IntMap<TurretOrder> turretOrders = new IntMap<>();
    private static final IntSeq toRemove = new IntSeq();
    private static final String packPacket = "detuned-string-packed-core";

    private static boolean eventsRegistered = false;
    private static boolean commandableApplied = false;

    private BuildingCommandSystem() {}

    public static void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;

        Events.on(EventType.WorldLoadEvent.class, e -> clearAll());
        Events.on(EventType.ResetEvent.class, e -> clearAll());
        Events.on(EventType.ClientLoadEvent.class, e -> {
            if (Vars.headless) return;
            Vars.netClient.addBinaryPacketHandler(packPacket, data -> {
                if (!Vars.net.client() || data.length != 8) return;
                var in = ByteBuffer.wrap(data);
                confirmPack(in.getInt(), in.getInt());
            });
        });
        Events.on(EventType.PlayerLeave.class, e -> {
            toRemove.clear();
            for (var entry : turretOrders.entries()) {
                if (entry.value.issuer == e.player) toRemove.add(entry.key);
            }
            for (int i = 0; i < toRemove.size; i++) clearTurretOrder(turretOrders.get(toRemove.get(i)).source);
        });
        Events.on(EventType.BuildingCommandEvent.class, e -> handleBuildingCommand(e.player, e.building, e.position));
        Events.run(EventType.Trigger.update, () -> {
            if (Vars.state == null || !Vars.state.isGame()) return;
            if (!Vars.state.isPaused()) step();
            if (!Vars.headless && Vars.control != null && Vars.control.input != null) {
                InputHandler input = Vars.control.input;
                if (!(input.commandBuildings instanceof CommandSelection)) {
                    input.commandBuildings = new CommandSelection(input);
                }
                input.commandBuildings.removeAll(b -> !selectable(b));
                ((CommandSelection)input.commandBuildings).updatePacks();
                BuildingCommandPanel.ensureAttached();
            }
        });
        Events.run(EventType.Trigger.drawOver, BuildingCommandSystem::drawOrders);
    }

    /** Only the authority knows which unit actually replaced this particular core. */
    public static void packed(CoreBlock.CoreBuild core, Unit mcv, Player issuer) {
        if (issuer == null || issuer.team() != mcv.team) return;
        if (!Vars.headless && issuer == Vars.player) {
            confirmPack(core.pos(), mcv.id);
        } else if (Vars.net.server() && issuer.con != null) {
            byte[] data = ByteBuffer.allocate(8).putInt(core.pos()).putInt(mcv.id).array();
            Call.clientBinaryPacketReliable(issuer.con, packPacket, data);
        }
    }

    private static void confirmPack(int pos, int id) {
        if (Vars.control == null || Vars.control.input == null) return;
        if (Vars.control.input.commandBuildings instanceof CommandSelection selection) {
            var order = selection.packing.get(pos);
            if (order != null) order.unitId = id;
        }
    }

    /**
     * Desktop and mobile v160.8 both call commandBuildings.mapInt(Building::pos) in
     * InputHandler.commandTap. Filter only that outbound list. BuildingCommandEvent is
     * per-building and the server cannot reconstruct the issuing player's selection.
     * Explicit pack buttons send their own positions and never touch this projection.
     */
    private static final class CommandSelection extends Seq<Building> {
        private final InputHandler input;
        private final IntMap<Pack> packing = new IntMap<>();
        private final Seq<Unit> transferred = new Seq<>();
        private float remaining;

        private static final class Pack {
            final Building core;
            int unitId = -1;

            Pack(Building core) {
                this.core = core;
            }
        }

        CommandSelection(InputHandler input) {
            super(input.commandBuildings);
            this.input = input;
        }

        private void cancelPacks() {
            packing.clear();
            transferred.clear();
        }

        @Override
        public Seq<Building> clear() {
            // Explicit deselection can arrive after setTile, before the unit snapshot.
            cancelPacks();
            return super.clear();
        }

        private void updatePacks() {
            if (packing.isEmpty()) return;
            if (!Vars.state.isPaused()) remaining -= Time.delta;
            // Releasing the command key hides the panel but preserves native selection.
            // Allow invalid buildings to be pruned while waiting for the unit snapshot.
            if (remaining <= 0f || Vars.player == null
                || input.selectedUnits.size != transferred.size || !input.selectedUnits.containsAll(transferred, true)
                || contains(b -> !packing.containsKey(b.pos()))) {
                cancelPacks();
                return;
            }
            for (var order : packing.values()) {
                if (order.core.team != Vars.player.team() || order.core.isValid() && !contains(order.core, true)) {
                    cancelPacks();
                    return;
                }
            }
            boolean changed = false;
            var entries = packing.entries();
            while (entries.hasNext()) {
                var order = entries.next().value;
                if (order.unitId == -1 || order.core.isValid()) continue;
                Unit unit = Groups.unit.getByID(order.unitId);
                if (unit == null) continue; // reliable confirmation may precede the entity snapshot
                entries.remove();
                if (unit.team != Vars.player.team() || unit.type != McvSystem.unitForCore(order.core.block)
                    || !unit.isValid() || !unit.allowCommand()) continue;
                remove(order.core, true);
                input.selectedUnits.add(unit);
                transferred.add(unit);
                changed = true;
            }
            if (packing.isEmpty()) transferred.clear();
            if (changed) Events.fire(EventType.Trigger.unitCommandChange);
        }

        @Override
        public Seq<Building> add(Building b) {
            return selectable(b) ? super.add(b) : this;
        }

        @Override
        public Seq<Building> addAll(Seq<? extends Building> buildings) {
            for (int i = 0, n = buildings.size; i < n; i++) add(buildings.get(i));
            return this;
        }

        @Override
        public IntSeq mapInt(Intf<Building> mapper) {
            removeAll(b -> !selectable(b));
            if (input.commandMode && (input.selectedUnits.any()
                || contains(b -> !(b instanceof CoreBlock.CoreBuild)) && contains(b -> !(b instanceof WarpGateBuild)))) {
                return super.mapInt(mapper, b -> !(b instanceof CoreBlock.CoreBuild) && !(b instanceof WarpGateBuild));
            }
            if (input.commandMode && any() && allMatch(b -> b instanceof CoreBlock.CoreBuild)) {
                // Snapshot the exact gesture now. A remote command echo may arrive after a new selection.
                cancelPacks();
                remaining = McvSystem.PACK_HOLD_TICKS + 5f * Time.toSeconds;
                for (Building core : this) packing.put(core.pos(), new Pack(core));
            }
            return super.mapInt(mapper);
        }
    }

    public static void applyCommandable() {
        if (commandableApplied || Vars.content == null) return;
        commandableApplied = true;
        int turretCount = 0;
        int coreCount = 0;

        for (Block b : Vars.content.blocks()) {
            if (b == null) continue;
            if (b instanceof Turret turret) {
                b.commandable = turret.playerControllable;
                if (b.commandable) {
                    TurretSensors.install(turret);
                    turretCount++;
                }
            }
            if (b instanceof CoreBlock cb && McvSystem.unitForCore(cb) != null) {
                cb.commandable = true;
                if (!(cb instanceof MarineCoreBlock)) cb.buildType = () -> new McvCoreBuild(cb);
                coreCount++;
            }
        }
        Log.info("[@] Enabled native RTS commands on @ core(s) and @ turret(s).", DetunedStringMod.MOD_NAME, coreCount, turretCount);
    }

    public static void clearAll() {
        turretOrders.clear();
        toRemove.clear();
        if (!Vars.headless && Vars.control != null && Vars.control.input != null
            && Vars.control.input.commandBuildings instanceof CommandSelection selection) selection.cancelPacks();
    }

    public static boolean isForceAttackEnabled(Turret.TurretBuild turret) {
        TurretOrder order = getTurretOrder(turret);
        return order != null && (order.mode == TurretOrderMode.FORCE_READY || order.mode == TurretOrderMode.FORCE_POSITION);
    }

    public static boolean isFocusing(Turret.TurretBuild turret) {
        TurretOrder order = getTurretOrder(turret);
        return order != null && (order.mode == TurretOrderMode.FOCUS_READY
            || order.mode == TurretOrderMode.TARGET_UNIT || order.mode == TurretOrderMode.TARGET_BUILDING);
    }

    public static boolean isHoldingFire(Turret.TurretBuild turret) {
        TurretOrder order = getTurretOrder(turret);
        return order != null && order.mode == TurretOrderMode.HOLD_FIRE;
    }

    private static void setForceAttackEnabled(Player player, Turret.TurretBuild turret, boolean enabled) {
        if (turret == null || !selectable(turret) || (enabled && isForceAttackEnabled(turret))) return;
        clearTurretOrder(turret);
        if (enabled) {
            turretOrders.put(turret.pos(), new TurretOrder(player, turret, TurretOrderMode.FORCE_READY, null, null, null));
        }
    }

    public static TurretOrder getTurretOrder(Turret.TurretBuild turret) {
        if (turret == null) return null;
        TurretOrder order = turretOrders.get(turret.pos());
        return order != null && order.belongsTo(turret) ? order : null;
    }

    public static void clearTurretOrder(Turret.TurretBuild turret) {
        if (turret == null) return;
        if (!selectable(turret)) {
            turretOrders.remove(turret.pos());
            return;
        }
        if (isFocusing(turret)) turret.target = null;
        turretOrders.remove(turret.pos());
        turret.logicControlTime = 0f;
        turret.logicShooting = false;
    }

    public static void handleBuildingCommand(Player player, Building building, Vec2 pos) {
        if (building == null || !building.isValid() || pos == null) return;
        if (player != null && player.team() != building.team) return;

        // Core pack command
        if (building instanceof CoreBlock.CoreBuild core) {
            if (McvSystem.unitForCore(core.block) == null) return;
            Player issuer = Vars.world.buildWorld(pos.x, pos.y) == null ? player : null;
            if (!McvSystem.commandPack(core, pos, issuer) && !Vars.headless && Vars.ui != null && Vars.ui.hudfrag != null
                && Vars.player != null && player == Vars.player) {
                Vars.ui.hudfrag.showToast(Core.bundle.get("ui.detuned-string-core-pack-locked"));
            }
            return;
        }

        // Turret explicit command mode sentinels & targeting
        if (building instanceof Turret.TurretBuild turret) {
            if (!selectable(turret)) {
                turretOrders.remove(turret.pos());
                return;
            }
            if (pos.within(CMD_FOCUS_TARGET, 0.5f)) {
                if (!isFocusing(turret)) {
                    clearTurretOrder(turret);
                    turretOrders.put(turret.pos(), new TurretOrder(player, turret, TurretOrderMode.FOCUS_READY, null, null, null));
                }
                return;
            }
            if (pos.within(CMD_HOLD_FIRE, 0.5f)) {
                TurretOrder order = new TurretOrder(player, turret, TurretOrderMode.HOLD_FIRE, null, null, null);
                turretOrders.put(turret.pos(), order);
                applySingleOrder(turret, order);
                return;
            }
            if (pos.within(CMD_ENABLE_FORCE_ATTACK, 0.5f)) {
                setForceAttackEnabled(player, turret, true);
                return;
            }
            if (pos.within(CMD_AUTO, 0.5f)
                || Mathf.within(turret.x, turret.y, pos.x, pos.y, turret.block.size * Vars.tilesize * 0.6f)) {
                clearTurretOrder(turret);
                return;
            }
            // Group movement and target clicks must not accidentally release a held turret.
            if (isHoldingFire(turret)) return;

            // Force-fire is ONLY active when the Force Attack command is explicitly enabled on this turret.
            if (isForceAttackEnabled(turret)) {
                TurretOrder order = new TurretOrder(player, turret, TurretOrderMode.FORCE_POSITION, null, null, pos);
                turretOrders.put(turret.pos(), order);
                applySingleOrder(turret, order);
                return;
            }

            // Default Auto / Focus mode: focus enemy unit or building; empty ground clears to auto-targeting.
            TurretOrder order = resolveEnemyTargetOrder(player, turret, pos);
            if (order != null) {
                turretOrders.put(turret.pos(), order);
                applySingleOrder(turret, order);
            } else {
                clearTurretOrder(turret);
            }
        }
    }

    private static TurretOrder resolveEnemyTargetOrder(Player player, Turret.TurretBuild turret, Vec2 pos) {
        Turret block = (Turret) turret.block;
        Team team = turret.team;

        // 1. Nearest live enemy unit under cursor
        Unit bestUnit = null;
        float bestDst2 = Float.MAX_VALUE;
        if (Groups.unit != null) {
            for (Unit u : Groups.unit) {
                if (u == null || u.dead || !u.isAdded() || u.team == team) continue;
                if (u.isFlying() ? !block.targetAir : !block.targetGround) continue;
                float pickRadius = Math.max(u.hitSize * 0.75f, 16f);
                float d2 = Mathf.dst2(u.x, u.y, pos.x, pos.y);
                if (d2 <= pickRadius * pickRadius && d2 < bestDst2) {
                    bestDst2 = d2;
                    bestUnit = u;
                }
            }
        }
        if (bestUnit != null) {
            return new TurretOrder(player, turret, TurretOrderMode.TARGET_UNIT, bestUnit, null, null);
        }

        // 2. Enemy building under cursor
        if (block.targetGround && Vars.world != null) {
            Building targetBuild = Vars.world.buildWorld(pos.x, pos.y);
            if (targetBuild != null && targetBuild.isValid() && !targetBuild.dead() && targetBuild.team != team) {
                return new TurretOrder(player, turret, TurretOrderMode.TARGET_BUILDING, null, targetBuild, null);
            }
        }

        return null;
    }

    private static boolean applySingleOrder(Turret.TurretBuild turret, TurretOrder order) {
        if (turret.controlled()) return true;

        switch (order.mode) {
            case FOCUS_READY, FORCE_READY -> {
                return true;
            }
            case HOLD_FIRE -> {
                // Merely clearing the target lets native AI reacquire on the next tick.
                // Renew the same no-shoot input as logic control without disabling the block.
                turret.target = null;
                turret.targetPos.trns(turret.rotation, Vars.tilesize).add(turret.x, turret.y);
                turret.logicControlTime = orderTicks;
                turret.logicShooting = false;
                turret.isShooting = false;
                return true;
            }
            case TARGET_UNIT -> {
                Unit u = order.targetUnit;
                if (u == null || u.dead || !u.isAdded() || u.team == turret.team) {
                    turret.logicControlTime = 0f;
                    turret.logicShooting = false;
                    return false;
                }
                boolean inRange = turret.within(u, turret.range() + u.hitSize * 0.5f);
                turret.target = u;
                if (turret.hasAmmo()) {
                    turret.targetPosition(u);
                } else {
                    turret.targetPos.set(u.x, u.y);
                }
                turret.logicControlTime = orderTicks;
                turret.logicShooting = inRange;
                return true;
            }
            case TARGET_BUILDING -> {
                Building b = order.targetBuild;
                if (b == null || b.dead() || !b.isValid() || b.team == turret.team) {
                    turret.logicControlTime = 0f;
                    turret.logicShooting = false;
                    return false;
                }
                boolean inRange = turret.within(b, turret.range() + b.block.size * Vars.tilesize * 0.5f);
                turret.target = b;
                if (turret.hasAmmo()) {
                    turret.targetPosition(b);
                } else {
                    turret.targetPos.set(b.x, b.y);
                }
                turret.logicControlTime = orderTicks;
                turret.logicShooting = inRange;
                return true;
            }
            case FORCE_POSITION -> {
                boolean inRange = turret.within(order.forcePos, turret.range());
                turret.target = null;
                turret.targetPos.set(order.forcePos);
                turret.logicControlTime = orderTicks;
                turret.logicShooting = inRange;
                return true;
            }
        }
        return false;
    }

    public static void step() {
        if (turretOrders.isEmpty() || Vars.world == null || Vars.world.tiles == null) return;

        boolean client = Vars.net != null && Vars.net.client();
        toRemove.clear();
        for (IntMap.Entry<TurretOrder> entry : turretOrders.entries()) {
            Building raw = Vars.world.build(entry.key);
            if (!(raw instanceof Turret.TurretBuild turret) || !turret.isValid() || turret.dead()
                || !entry.value.belongsTo(turret) || !selectable(turret)) {
                toRemove.add(entry.key);
            } else if (entry.value.issuer != null && entry.value.issuer.team() != turret.team) {
                turret.target = null;
                turret.logicControlTime = 0f;
                turret.logicShooting = false;
                toRemove.add(entry.key);
            } else if ((!client || entry.value.mode == TurretOrderMode.HOLD_FIRE) && !applySingleOrder(turret, entry.value)) {
                toRemove.add(entry.key);
            }
        }
        for (int i = 0; i < toRemove.size; i++) turretOrders.remove(toRemove.get(i));
    }

    private static void drawOrders() {
        if (Vars.headless || Vars.state == null || !Vars.state.isPlaying() || Vars.player == null) return;
        if (Vars.control == null || Vars.control.input == null || !Vars.control.input.commandMode) return;
        if (turretOrders.isEmpty() || Vars.world == null || Vars.world.tiles == null) return;

        Team playerTeam = Vars.player.team();
        Seq<Building> selected = Vars.control.input.commandBuildings;

        float prevZ = Draw.z();
        Draw.z(Layer.overlayUI - 0.5f);

        for (IntMap.Entry<TurretOrder> entry : turretOrders.entries()) {
            Building raw = Vars.world.build(entry.key);
            if (!(raw instanceof Turret.TurretBuild turret) || !turret.isValid() || turret.dead()) continue;
            if (turret.team != playerTeam || !entry.value.belongsTo(turret)) continue;

            TurretOrder order = entry.value;
            float tx;
            float ty;
            Color col;
            if (order.mode == TurretOrderMode.TARGET_UNIT && order.targetUnit != null && !order.targetUnit.dead) {
                tx = order.targetUnit.x;
                ty = order.targetUnit.y;
                col = Pal.remove;
            } else if (order.mode == TurretOrderMode.TARGET_BUILDING && order.targetBuild != null && order.targetBuild.isValid()) {
                tx = order.targetBuild.x;
                ty = order.targetBuild.y;
                col = Pal.remove;
            } else if (order.mode == TurretOrderMode.FORCE_POSITION) {
                tx = order.forcePos.x;
                ty = order.forcePos.y;
                col = Pal.accent;
            } else {
                continue;
            }

            boolean isSelected = selected != null && selected.contains(turret);
            float alpha = isSelected ? 0.88f : 0.40f;
            float dist = Mathf.dst(turret.x, turret.y, tx, ty);

            Draw.color(col, alpha);
            Lines.stroke(isSelected ? 1.4f : 1.0f);
            Lines.dashLine(turret.x, turret.y, tx, ty, Math.max(4, (int)(dist / 10f)));

            float r = isSelected ? 7f : 5.5f;
            Lines.circle(tx, ty, r);
            Lines.line(tx - r - 2.5f, ty, tx + r + 2.5f, ty);
            Lines.line(tx, ty - r - 2.5f, tx, ty + r + 2.5f);
        }

        Draw.reset();
        Draw.z(prevZ);
    }
}
