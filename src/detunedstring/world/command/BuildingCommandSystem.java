package detunedstring.world.command;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.scene.Element;
import arc.scene.ui.layout.Cell;
import arc.scene.ui.layout.Table;
import arc.struct.IntMap;
import arc.struct.IntSeq;
import arc.struct.IntSet;
import arc.struct.ObjectIntMap;
import arc.struct.Seq;
import arc.util.Log;
import detunedstring.DetunedStringMod;
import detunedstring.world.mcv.McvSystem;
import mindustry.Vars;
import mindustry.ai.UnitCommand;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.ui.fragments.PlacementFragment;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.storage.CoreBlock;

import java.lang.reflect.Field;

/**
 * Native RTS command integration for Cores and Turrets.
 * - Cores (shard, foundation, nucleus): overrides CoreBuild.isCommandable() so friendly cores
 *   can actually be selected in RTS command mode (vanilla hardcodes false during gameplay).
 *   Adds a native "Pack Core" command button inside PlacementFragment.commandTable.
 * - Turrets (all vanilla & mod Turret blocks): selectable in RTS command mode with two explicit
 *   commands inside PlacementFragment.commandTable:
 *   1. Auto / Focus (default): right-clicking enemy unit/building focus-fires it; empty ground clears.
 *   2. Force Attack: right-clicking any coordinate force-fires that exact spot.
 *   Self-tapping a turret clears both force-attack mode and manual target.
 */
public final class BuildingCommandSystem {
    public static final Vec2 CMD_ENABLE_FORCE_ATTACK = new Vec2(-10001f, -10001f);
    public static final Vec2 CMD_DISABLE_FORCE_ATTACK = new Vec2(-10002f, -10002f);

    public enum TurretOrderMode {
        TARGET_UNIT,
        TARGET_BUILDING,
        FORCE_POSITION
    }

    public static final class TurretOrder {
        public final TurretOrderMode mode;
        public final Unit targetUnit;
        public final Building targetBuild;
        public final Vec2 forcePos = new Vec2();

        public TurretOrder(TurretOrderMode mode, Unit targetUnit, Building targetBuild, Vec2 pos) {
            this.mode = mode;
            this.targetUnit = targetUnit;
            this.targetBuild = targetBuild;
            if (pos != null) {
                this.forcePos.set(pos);
            }
        }
    }

    private static final IntMap<TurretOrder> turretOrders = new IntMap<>();
    private static final IntSet forceAttackTurrets = new IntSet();
    private static final IntSeq toRemove = new IntSeq();

    private static boolean eventsRegistered = false;
    private static boolean commandableApplied = false;
    private static boolean panelHooked = false;
    private static Runnable wrappedRebuild = null;
    private static int lastSelectionHash = 0;

    private BuildingCommandSystem() {}

    public static void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;

        Events.on(EventType.ClientLoadEvent.class, e -> hookCommandPanel());
        Events.on(EventType.WorldLoadEvent.class, e -> clearAll());
        Events.on(EventType.ResetEvent.class, e -> clearAll());
        Events.on(EventType.BuildingCommandEvent.class, e -> handleBuildingCommand(e.player, e.building, e.position));
        Events.run(EventType.Trigger.update, () -> {
            if (Vars.state == null || !Vars.state.isPlaying()) return;
            if (!Vars.state.isPaused() && (Vars.net == null || !Vars.net.client())) {
                step();
            }
            if (!Vars.headless) {
                if (!panelHooked) {
                    hookCommandPanel();
                }
                syncCommandPanelIfNeeded();
            }
        });
        Events.run(EventType.Trigger.drawOver, BuildingCommandSystem::drawOrders);
    }

    public static void applyCommandable() {
        if (commandableApplied || Vars.content == null) return;
        commandableApplied = true;
        int turretCount = 0;
        int coreCount = 0;

        for (Block b : Vars.content.blocks()) {
            if (b == null) continue;
            if (b instanceof Turret) {
                b.commandable = true;
                turretCount++;
            }
            if (b instanceof CoreBlock cb && McvSystem.unitForCore(cb) != null) {
                cb.commandable = true;
                cb.buildType = () -> cb.new CoreBuild() {
                    @Override
                    public boolean isCommandable() {
                        if (Vars.state != null && Vars.state.rules != null && Vars.state.rules.editor) {
                            return true;
                        }
                        if (Vars.player != null) {
                            return team == Vars.player.team();
                        }
                        return Vars.state != null && Vars.state.rules != null && team == Vars.state.rules.defaultTeam;
                    }
                };
                coreCount++;
            }
        }
        Log.info("[@] Enabled native RTS commands on @ core(s) and @ turret(s).", DetunedStringMod.MOD_NAME, coreCount, turretCount);
    }

    public static void clearAll() {
        turretOrders.clear();
        forceAttackTurrets.clear();
        toRemove.clear();
        lastSelectionHash = 0;
    }

    public static boolean isForceAttackEnabled(Turret.TurretBuild turret) {
        return turret != null && forceAttackTurrets.contains(turret.pos());
    }

    public static void setForceAttackEnabled(Turret.TurretBuild turret, boolean enabled) {
        if (turret == null) return;
        int pos = turret.pos();
        if (enabled) {
            forceAttackTurrets.add(pos);
        } else {
            forceAttackTurrets.remove(pos);
            clearTurretOrder(turret);
        }
        triggerPanelRefresh();
    }

    public static TurretOrder getTurretOrder(Turret.TurretBuild turret) {
        if (turret == null) return null;
        return turretOrders.get(turret.pos());
    }

    public static void clearTurretOrder(Turret.TurretBuild turret) {
        if (turret == null) return;
        turretOrders.remove(turret.pos());
        turret.logicControlTime = 0f;
        turret.logicShooting = false;
    }

    public static void handleBuildingCommand(Player player, Building building, Vec2 pos) {
        if (building == null || !building.isValid() || pos == null) return;

        // Core pack command
        if (building instanceof CoreBlock.CoreBuild core) {
            if (Vars.net != null && Vars.net.client()) return;
            if (McvSystem.unitForCore(core.block) == null) return;

            if (!McvSystem.canPackCore(core)) {
                if (!Vars.headless && Vars.ui != null && Vars.ui.hudfrag != null
                    && Vars.player != null && Vars.player.team() == core.team) {
                    String key = !McvSystem.isMcvUnlockedForCore(core.block)
                        ? "ui.detuned-string-core-pack-locked"
                        : "ui.detuned-string-core-pack-last";
                    Vars.ui.hudfrag.showToast(Core.bundle.get(key));
                }
                return;
            }

            boolean inPlace = Mathf.within(core.x, core.y, pos.x, pos.y, core.block.size * Vars.tilesize * 0.65f);
            float facing = inPlace ? 90f : core.angleTo(pos);
            Unit mcv = McvSystem.packCore(core, facing);
            if (!inPlace && mcv != null && mcv.isCommandable()) {
                mcv.command().command(UnitCommand.moveCommand);
                mcv.command().commandPosition(pos.cpy());
            }
            return;
        }

        // Turret explicit command mode sentinels & targeting
        if (building instanceof Turret.TurretBuild turret) {
            if (pos.within(CMD_ENABLE_FORCE_ATTACK, 0.5f)) {
                forceAttackTurrets.add(turret.pos());
                triggerPanelRefresh();
                return;
            }
            if (pos.within(CMD_DISABLE_FORCE_ATTACK, 0.5f)) {
                forceAttackTurrets.remove(turret.pos());
                clearTurretOrder(turret);
                triggerPanelRefresh();
                return;
            }

            // Self-tap clears both force-attack mode and manual target
            if (Mathf.within(turret.x, turret.y, pos.x, pos.y, turret.block.size * Vars.tilesize * 0.6f)) {
                forceAttackTurrets.remove(turret.pos());
                clearTurretOrder(turret);
                triggerPanelRefresh();
                return;
            }

            // Force-fire is ONLY active when the Force Attack command is explicitly enabled on this turret.
            if (forceAttackTurrets.contains(turret.pos())) {
                TurretOrder order = new TurretOrder(TurretOrderMode.FORCE_POSITION, null, null, pos);
                turretOrders.put(turret.pos(), order);
                applySingleOrder(turret, order);
                return;
            }

            // Default Auto / Focus mode: focus enemy unit or building; empty ground clears to auto-targeting.
            TurretOrder order = resolveEnemyTargetOrder(turret, pos);
            if (order != null) {
                turretOrders.put(turret.pos(), order);
                applySingleOrder(turret, order);
            } else {
                clearTurretOrder(turret);
            }
        }
    }

    private static TurretOrder resolveEnemyTargetOrder(Turret.TurretBuild turret, Vec2 pos) {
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
            return new TurretOrder(TurretOrderMode.TARGET_UNIT, bestUnit, null, null);
        }

        // 2. Enemy building under cursor
        if (block.targetGround && Vars.world != null) {
            Building targetBuild = Vars.world.buildWorld(pos.x, pos.y);
            if (targetBuild != null && targetBuild.isValid() && !targetBuild.dead() && targetBuild.team != team) {
                return new TurretOrder(TurretOrderMode.TARGET_BUILDING, null, targetBuild, null);
            }
        }

        return null;
    }

    private static boolean applySingleOrder(Turret.TurretBuild turret, TurretOrder order) {
        if (turret.controlled()) return true;
        float range = turret.range();

        switch (order.mode) {
            case TARGET_UNIT -> {
                Unit u = order.targetUnit;
                if (u == null || u.dead || !u.isAdded() || u.team == turret.team) {
                    turret.logicControlTime = 0f;
                    turret.logicShooting = false;
                    return false;
                }
                boolean inRange = turret.within(u, range + u.hitSize * 0.5f);
                turret.target = u;
                if (turret.hasAmmo()) {
                    turret.targetPosition(u);
                } else {
                    turret.targetPos.set(u.x, u.y);
                }
                turret.logicControlTime = 20f;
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
                boolean inRange = turret.within(b, range + b.block.size * Vars.tilesize * 0.5f);
                turret.target = b;
                if (turret.hasAmmo()) {
                    turret.targetPosition(b);
                } else {
                    turret.targetPos.set(b.x, b.y);
                }
                turret.logicControlTime = 20f;
                turret.logicShooting = inRange;
                return true;
            }
            case FORCE_POSITION -> {
                boolean inRange = turret.within(order.forcePos, range);
                turret.target = null;
                turret.targetPos.set(order.forcePos);
                turret.logicControlTime = 20f;
                turret.logicShooting = inRange;
                return true;
            }
        }
        return false;
    }

    public static void step() {
        if (Vars.world == null || Vars.world.tiles == null) return;

        if (!turretOrders.isEmpty()) {
            toRemove.clear();
            for (IntMap.Entry<TurretOrder> entry : turretOrders.entries()) {
                Building raw = Vars.world.build(entry.key);
                if (!(raw instanceof Turret.TurretBuild turret) || !turret.isValid() || turret.dead()) {
                    toRemove.add(entry.key);
                    continue;
                }
                if (!applySingleOrder(turret, entry.value)) {
                    toRemove.add(entry.key);
                }
            }
            for (int i = 0; i < toRemove.size; i++) {
                turretOrders.remove(toRemove.get(i));
            }
        }

        if (!forceAttackTurrets.isEmpty()) {
            toRemove.clear();
            IntSet.IntSetIterator it = forceAttackTurrets.iterator();
            while (it.hasNext) {
                int pos = it.next();
                Building raw = Vars.world.build(pos);
                if (!(raw instanceof Turret.TurretBuild turret) || !turret.isValid() || turret.dead()) {
                    toRemove.add(pos);
                }
            }
            for (int i = 0; i < toRemove.size; i++) {
                forceAttackTurrets.remove(toRemove.get(i));
            }
        }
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
            if (turret.team != playerTeam) continue;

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

    private static void triggerPanelRefresh() {
        if (!Vars.headless && wrappedRebuild != null) {
            lastSelectionHash = -1;
            wrappedRebuild.run();
        }
    }

    private static void hookCommandPanel() {
        if (panelHooked || Vars.headless || Vars.ui == null || Vars.ui.hudfrag == null || Vars.ui.hudfrag.blockfrag == null) {
            return;
        }
        PlacementFragment blockfrag = Vars.ui.hudfrag.blockfrag;
        try {
            Field tableField = PlacementFragment.class.getDeclaredField("commandTable");
            Field rebuildField = PlacementFragment.class.getDeclaredField("rebuildCommand");
            tableField.setAccessible(true);
            rebuildField.setAccessible(true);

            Table commandTable = (Table) tableField.get(blockfrag);
            Runnable origRebuild = (Runnable) rebuildField.get(blockfrag);
            if (commandTable == null || origRebuild == null) return;

            wrappedRebuild = () -> {
                origRebuild.run();
                appendBuildingCommandUI(commandTable);
            };
            rebuildField.set(blockfrag, wrappedRebuild);
            panelHooked = true;
            wrappedRebuild.run();
        } catch (Throwable t) {
            Log.warn("[@] Could not hook native PlacementFragment.commandTable: @", DetunedStringMod.MOD_NAME, t.getMessage());
        }
    }

    private static void syncCommandPanelIfNeeded() {
        if (!panelHooked || wrappedRebuild == null || Vars.control == null || Vars.control.input == null) return;
        if (!Vars.control.input.commandMode) {
            lastSelectionHash = 0;
            return;
        }

        Seq<Building> selected = Vars.control.input.commandBuildings;
        int hash = selected != null ? selected.size * 31 : 0;
        if (selected != null) {
            for (Building b : selected) {
                if (b == null) continue;
                hash = hash * 31 + b.pos();
                if (b instanceof Turret.TurretBuild t && isForceAttackEnabled(t)) {
                    hash ^= 0x5A5A5A;
                }
            }
        }
        if (hash != lastSelectionHash) {
            lastSelectionHash = hash;
            wrappedRebuild.run();
        }
    }

    private static void appendBuildingCommandUI(Table commandTable) {
        if (Vars.control == null || Vars.control.input == null || Vars.player == null) return;
        Seq<Building> selected = Vars.control.input.commandBuildings;
        if (selected == null || selected.isEmpty()) return;

        Team playerTeam = Vars.player.team();
        Seq<CoreBlock.CoreBuild> cores = new Seq<>();
        Seq<Turret.TurretBuild> turrets = new Seq<>();
        for (Building b : selected) {
            if (b == null || !b.isValid() || b.team != playerTeam) continue;
            if (b instanceof CoreBlock.CoreBuild c && McvSystem.unitForCore(c.block) != null) {
                cores.add(c);
            } else if (b instanceof Turret.TurretBuild t) {
                turrets.add(t);
            }
        }
        if (cores.isEmpty() && turrets.isEmpty()) return;

        Seq<Cell> cells = commandTable.getCells();
        if (cells.isEmpty()) return;
        Element last = cells.peek().get();
        if (!(last instanceof Table inner)) return;

        boolean hasUnits = Vars.control.input.selectedUnits != null && !Vars.control.input.selectedUnits.isEmpty();
        if (!hasUnits) {
            inner.clearChildren();
        } else {
            inner.row();
            inner.image().color(Pal.accent).growX().height(2f).pad(4f).row();
        }

        // Native-styled building count icons (clicking filters commandBuildings)
        ObjectIntMap<Block> counts = new ObjectIntMap<>();
        for (CoreBlock.CoreBuild c : cores) counts.increment(c.block, 0, 1);
        for (Turret.TurretBuild t : turrets) counts.increment(t.block, 0, 1);

        inner.table(icons -> {
            icons.left();
            int col = 0;
            for (ObjectIntMap.Entry<Block> e : counts) {
                Block blk = e.key;
                int count = e.value;
                icons.button(btn -> {
                    btn.image(blk.uiIcon).size(26f).padRight(3f);
                    btn.add(String.valueOf(count)).color(Color.lightGray);
                }, Styles.clearNonei, () -> {
                    selected.retainAll(b -> b != null && b.block == blk);
                    Events.fire(EventType.Trigger.unitCommandChange);
                    triggerPanelRefresh();
                }).size(54f, 36f).pad(1f).tooltip(blk.localizedName);
                if (++col % 4 == 0) icons.row();
            }
        }).growX().left().pad(2f).row();

        // Native 50x50 Styles.clearNoneTogglei command buttons
        inner.table(cmds -> {
            cmds.left();
            if (!cores.isEmpty()) {
                cmds.button(Icon.upload, Styles.clearNoneTogglei, () -> {
                    for (CoreBlock.CoreBuild c : cores.copy()) {
                        Call.commandBuilding(Vars.player, new int[]{c.pos()}, new Vec2(c.x, c.y));
                    }
                    triggerPanelRefresh();
                }).size(50f).tooltip(Core.bundle.get("ui.detuned-string-cmd-pack-core", "Pack Core"));
            }

            if (!turrets.isEmpty()) {
                int[] turretPositions = turrets.mapInt(Building::pos).toArray();

                cmds.button(Icon.defense, Styles.clearNoneTogglei, () -> {
                    Call.commandBuilding(Vars.player, turretPositions, CMD_DISABLE_FORCE_ATTACK);
                    triggerPanelRefresh();
                }).checked(btn -> {
                    for (Turret.TurretBuild t : turrets) {
                        if (!isForceAttackEnabled(t)) return true;
                    }
                    return false;
                }).size(50f).tooltip(Core.bundle.get("ui.detuned-string-cmd-auto-focus", "Auto / Focus"));

                cmds.button(Icon.turret, Styles.clearNoneTogglei, () -> {
                    Call.commandBuilding(Vars.player, turretPositions, CMD_ENABLE_FORCE_ATTACK);
                    triggerPanelRefresh();
                }).checked(btn -> {
                    for (Turret.TurretBuild t : turrets) {
                        if (isForceAttackEnabled(t)) return true;
                    }
                    return false;
                }).size(50f).tooltip(Core.bundle.get("ui.detuned-string-cmd-force-attack", "Force Attack"));
            }
        }).growX().left().pad(2f).row();
    }
}
