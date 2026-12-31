package detunedstring.world.command;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.scene.ui.layout.Table;
import arc.struct.IntMap;
import arc.struct.IntSeq;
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
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.storage.CoreBlock;

/**
 * RTS command system for Cores and Turrets.
 * - Cores (shard, foundation, nucleus): commandable=true. Issuing a command on the core itself
 *   packs it into its matching MCV in place; issuing a command at a remote tile packs and orders
 *   the spawned MCV to move there. Respects keep-last and campaign MCV unlock gates.
 * - Turrets (all vanilla & mod Turret blocks): commandable=true. Commanding on an enemy unit or
 *   building focus-fires it until destroyed; commanding on empty ground (or with forceGroundMode)
 *   force-fires that exact coordinate; commanding on the turret itself clears the manual order.
 */
public final class BuildingCommandSystem {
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
    private static final IntSeq toRemove = new IntSeq();
    public static boolean forceGroundMode = false;

    private static boolean eventsRegistered = false;
    private static boolean hudBuilt = false;

    private BuildingCommandSystem() {}

    public static void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;

        Events.on(EventType.ClientLoadEvent.class, e -> buildHud());
        Events.on(EventType.WorldLoadEvent.class, e -> clearAll());
        Events.on(EventType.ResetEvent.class, e -> clearAll());
        Events.on(EventType.BuildingCommandEvent.class, e -> handleBuildingCommand(e.player, e.building, e.position));
        Events.run(EventType.Trigger.update, () -> {
            if (Vars.state == null || !Vars.state.isPlaying() || Vars.state.isPaused()) return;
            if (Vars.net != null && Vars.net.client()) return;
            step();
        });
        Events.run(EventType.Trigger.drawOver, BuildingCommandSystem::drawOrders);
    }

    public static void applyCommandable() {
        if (Vars.content == null) return;
        int turretCount = 0;
        int coreCount = 0;
        for (Block b : Vars.content.blocks()) {
            if (b == null) continue;
            if (b instanceof Turret) {
                b.commandable = true;
                turretCount++;
            }
            if (McvSystem.unitForCore(b) != null) {
                b.commandable = true;
                coreCount++;
            }
        }
        Log.info("[@] Enabled RTS commands on @ core(s) and @ turret(s).", DetunedStringMod.MOD_NAME, coreCount, turretCount);
    }

    public static void clearAll() {
        turretOrders.clear();
        toRemove.clear();
        forceGroundMode = false;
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

        // Turret focus / force-fire / clear command
        if (building instanceof Turret.TurretBuild turret) {
            // Self-tap clears manual order and restores auto-targeting
            if (Mathf.within(turret.x, turret.y, pos.x, pos.y, turret.block.size * Vars.tilesize * 0.6f)) {
                clearTurretOrder(turret);
                return;
            }

            boolean forcePosOnly = forceGroundMode && (player == null || player == Vars.player);
            TurretOrder order = resolveTurretOrder(turret, pos, forcePosOnly);
            turretOrders.put(turret.pos(), order);
            applySingleOrder(turret, order);
        }
    }

    private static TurretOrder resolveTurretOrder(Turret.TurretBuild turret, Vec2 pos, boolean forcePosOnly) {
        if (!forcePosOnly) {
            Turret block = (Turret) turret.block;
            Team team = turret.team;

            // 1. Prefer nearest live enemy unit near the clicked point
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

            // 2. Otherwise check enemy building under cursor
            if (block.targetGround && Vars.world != null) {
                Building targetBuild = Vars.world.buildWorld(pos.x, pos.y);
                if (targetBuild != null && targetBuild.isValid() && !targetBuild.dead() && targetBuild.team != team) {
                    return new TurretOrder(TurretOrderMode.TARGET_BUILDING, null, targetBuild, null);
                }
            }
        }

        // 3. Fallback: force-fire ground coordinate
        return new TurretOrder(TurretOrderMode.FORCE_POSITION, null, null, pos);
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
        if (turretOrders.isEmpty() || Vars.world == null || Vars.world.tiles == null) return;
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

    private static void buildHud() {
        if (hudBuilt || Vars.headless || Vars.ui == null || Vars.ui.hudGroup == null) return;
        hudBuilt = true;

        Vars.ui.hudGroup.fill(root -> {
            root.name = "detuned-string-building-cmd-bar";
            root.bottom().marginBottom(74f);
            root.visible(() -> hasCommandableSelection());

            Table bar = root.table(Styles.black6).margin(6f).get();
            bar.button(Core.bundle.get("ui.detuned-string-cmd-pack-core", "Pack Core"), Styles.flatBordert, () -> {
                Seq<Building> selected = Vars.control.input.commandBuildings;
                if (selected == null || Vars.player == null) return;
                for (Building b : selected.copy()) {
                    if (b instanceof CoreBlock.CoreBuild core && core.team == Vars.player.team()) {
                        Call.commandBuilding(Vars.player, new int[]{core.pos()}, new Vec2(core.x, core.y));
                    }
                }
            }).visible(() -> hasSelectedCore()).size(106f, 34f).pad(2f);

            bar.button(Core.bundle.get("ui.detuned-string-cmd-force-ground", "Force Ground"), Styles.flatTogglet, () -> {
                forceGroundMode = !forceGroundMode;
            }).checked(btn -> forceGroundMode).visible(() -> hasSelectedTurret()).size(116f, 34f).pad(2f);

            bar.button(Core.bundle.get("ui.detuned-string-cmd-clear-target", "Auto Target"), Styles.flatBordert, () -> {
                Seq<Building> selected = Vars.control.input.commandBuildings;
                if (selected == null || Vars.player == null) return;
                for (Building b : selected.copy()) {
                    if (b instanceof Turret.TurretBuild turret && turret.team == Vars.player.team()) {
                        Call.commandBuilding(Vars.player, new int[]{turret.pos()}, new Vec2(turret.x, turret.y));
                    }
                }
            }).visible(() -> hasSelectedTurret()).size(106f, 34f).pad(2f);
        });
    }

    private static boolean hasCommandableSelection() {
        return Vars.state != null && Vars.state.isPlaying()
            && Vars.control != null && Vars.control.input != null
            && Vars.control.input.commandMode
            && (hasSelectedCore() || hasSelectedTurret());
    }

    private static boolean hasSelectedCore() {
        if (Vars.control == null || Vars.control.input == null || Vars.player == null) return false;
        Seq<Building> selected = Vars.control.input.commandBuildings;
        if (selected == null || selected.isEmpty()) return false;
        for (Building b : selected) {
            if (b instanceof CoreBlock.CoreBuild core && core.team == Vars.player.team() && McvSystem.unitForCore(core.block) != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasSelectedTurret() {
        if (Vars.control == null || Vars.control.input == null || Vars.player == null) return false;
        Seq<Building> selected = Vars.control.input.commandBuildings;
        if (selected == null || selected.isEmpty()) return false;
        for (Building b : selected) {
            if (b instanceof Turret.TurretBuild turret && turret.team == Vars.player.team()) {
                return true;
            }
        }
        return false;
    }
}
