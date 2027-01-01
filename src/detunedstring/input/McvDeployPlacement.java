package detunedstring.input;

import arc.Core;
import arc.Events;
import arc.input.InputProcessor;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.struct.Seq;
import detunedstring.ai.McvDeployCommand;
import detunedstring.graphics.McvFx;
import detunedstring.world.blocks.storage.MarineCoreBlock;
import detunedstring.world.mcv.McvSystem;
import mindustry.Vars;
import mindustry.ai.UnitCommand;
import mindustry.ai.types.CommandAI;
import mindustry.game.EventType;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Sounds;
import mindustry.gen.Unit;
import mindustry.world.Block;

/**
 * Building-placement controller for the MCV Deploy command.
 * Selecting "Deploy Core" on one or more MCVs enters placement mode showing a
 * ghost core footprint attached to the cursor. Left-clicking a valid tile orders
 * the nearest pending MCV to pathfind there and unfold; right-click or ESC cancels.
 */
public final class McvDeployPlacement {
    private static boolean eventsRegistered = false;
    private static boolean processorInstalled = false;
    private static boolean active = false;
    private static final Seq<Unit> pendingMcvs = new Seq<>();

    private McvDeployPlacement() {}

    public static Vec2 snapTargetWorld(Block coreBlock, int anchorX, int anchorY) {
        if (coreBlock == null) {
            return new Vec2(anchorX * Vars.tilesize, anchorY * Vars.tilesize);
        }
        return new Vec2(anchorX * Vars.tilesize + coreBlock.offset, anchorY * Vars.tilesize + coreBlock.offset);
    }

    private static CommandAI commandOrNull(Unit u) {
        return (u != null && !u.dead && u.isCommandable()) ? u.command() : null;
    }

    /**
     * Orders the given MCV to pathfind to (anchorX, anchorY) and unfold into its matching core.
     * Safe in both multiplayer client mode (via Call packets) and headless/direct mode.
     */
    public static boolean orderDeploy(Unit mcv, int anchorX, int anchorY) {
        if (mcv == null || mcv.dead || mcv.team == null || !mcv.isCommandable()) return false;
        Block coreBlock = McvSystem.coreForUnit(mcv.type);
        if (coreBlock == null) return false;
        if (!McvSystem.canDeployAt(mcv.team, coreBlock, anchorX, anchorY, mcv)) return false;

        Vec2 dest = snapTargetWorld(coreBlock, anchorX, anchorY);
        if (!Vars.headless && Vars.player != null && Vars.net != null && Vars.net.client()) {
            int[] ids = new int[]{mcv.id};
            Call.setUnitCommand(Vars.player, ids, McvDeployCommand.deployCommand);
            Call.commandUnits(Vars.player, ids, null, null, dest, false, false);
        } else {
            CommandAI cmd = commandOrNull(mcv);
            if (cmd == null) return false;
            cmd.command(McvDeployCommand.deployCommand);
            cmd.commandPosition(dest);
        }
        return true;
    }

    public static boolean isActive() {
        return active;
    }

    /** Use the same candidate as the cursor ghost, including mixed land/naval selections. */
    public static Unit cursorVehicle() {
        return active && Core.input != null ? pickNearestPending(Core.input.mouseWorldX(), Core.input.mouseWorldY()) : null;
    }

    public static void cancelPlacement() {
        if (!pendingMcvs.isEmpty()) {
            for (Unit u : pendingMcvs) {
                if (u == null || u.dead) continue;
                CommandAI cmd = commandOrNull(u);
                if (cmd != null && cmd.currentCommand() == McvDeployCommand.deployCommand && cmd.targetPos == null) {
                    if (!Vars.headless && Vars.player != null && Vars.net != null && Vars.net.client()) {
                        Call.setUnitCommand(Vars.player, new int[]{u.id}, UnitCommand.moveCommand);
                    } else {
                        cmd.command(UnitCommand.moveCommand);
                    }
                }
            }
            pendingMcvs.clear();
        }
        active = false;
    }

    public static void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;

        Events.on(EventType.ClientLoadEvent.class, e -> installInputProcessor());
        Events.on(EventType.ResetEvent.class, e -> {
            pendingMcvs.clear();
            active = false;
        });
        Events.run(EventType.Trigger.unitCommandChange, McvDeployPlacement::syncPendingFromSelection);
        Events.run(EventType.Trigger.update, McvDeployPlacement::updatePlacement);
        Events.run(EventType.Trigger.drawOver, McvDeployPlacement::drawPlacement);
    }

    private static void installInputProcessor() {
        if (processorInstalled || Vars.headless || Core.input == null) return;
        processorInstalled = true;

        InputProcessor processor = new InputProcessor() {
            @Override
            public boolean touchDown(int screenX, int screenY, int pointer, KeyCode button) {
                if (!active || Vars.headless || Vars.state == null || Vars.state.isMenu()) return false;

                if (button == KeyCode.mouseRight) {
                    cancelPlacement();
                    return true;
                }

                if (button == KeyCode.mouseLeft) {
                    if (Core.scene != null && Core.scene.hasMouse()) return false;

                    Vec2 mouse = Core.input.mouseWorld(screenX, screenY);
                    Unit mcv = pickNearestPending(mouse.x, mouse.y);
                    if (mcv == null) {
                        active = false;
                        pendingMcvs.clear();
                        return false;
                    }

                    Block coreBlock = McvSystem.coreForUnit(mcv.type);
                    int ax = McvSystem.anchorTileX(mouse.x, coreBlock.size);
                    int ay = McvSystem.anchorTileY(mouse.y, coreBlock.size);

                    if (McvSystem.canDeployAt(mcv.team, coreBlock, ax, ay, mcv)) {
                        orderDeploy(mcv, ax, ay);
                        if (Sounds.blockPlace1 != null) {
                            Sounds.blockPlace1.play();
                        }
                        pendingMcvs.remove(mcv);
                        if (pendingMcvs.isEmpty()) {
                            active = false;
                        }
                    }
                    return true;
                }

                return false;
            }

            @Override
            public boolean keyDown(KeyCode keycode) {
                if (!active || Vars.headless) return false;
                if (keycode == KeyCode.escape) {
                    cancelPlacement();
                    return true;
                }
                return false;
            }
        };

        Seq<InputProcessor> procs = Core.input.getInputProcessors();
        if (procs != null) {
            procs.insert(Math.min(1, procs.size), processor);
        } else {
            Core.input.addProcessor(processor);
        }
    }

    private static Unit pickNearestPending(float worldX, float worldY) {
        Unit best = null;
        float bestDst2 = Float.MAX_VALUE;
        for (int i = pendingMcvs.size - 1; i >= 0; i--) {
            Unit u = pendingMcvs.get(i);
            if (u == null || u.dead || !u.isAdded() || !McvSystem.isMcv(u.type)) {
                pendingMcvs.remove(i);
                continue;
            }
            float d2 = Mathf.dst2(u.x, u.y, worldX, worldY);
            if (d2 < bestDst2) {
                bestDst2 = d2;
                best = u;
            }
        }
        return best;
    }

    private static void syncPendingFromSelection() {
        if (Vars.headless || Vars.control == null || Vars.control.input == null) return;
        if (!Vars.control.input.commandMode || Vars.control.input.selectedUnits == null) {
            pendingMcvs.clear();
            active = false;
            return;
        }

        Seq<Unit> selected = Vars.control.input.selectedUnits;
        for (Unit u : selected) {
            if (u == null || u.dead || !McvSystem.isMcv(u.type)) continue;
            CommandAI cmd = commandOrNull(u);
            if (cmd != null && cmd.currentCommand() == McvDeployCommand.deployCommand && cmd.targetPos == null) {
                if (!pendingMcvs.contains(u)) {
                    pendingMcvs.add(u);
                }
            }
        }
        if (!pendingMcvs.isEmpty()) {
            active = true;
        }
    }

    private static void updatePlacement() {
        if (Vars.headless || Vars.control == null || Vars.control.input == null) return;

        if (!active) {
            syncPendingFromSelection();
            return;
        }

        if (Vars.state == null || Vars.state.isMenu()
            || !Vars.control.input.commandMode
            || Vars.control.input.block != null) {
            pendingMcvs.clear();
            active = false;
            return;
        }

        Seq<Unit> selected = Vars.control.input.selectedUnits;
        for (int i = pendingMcvs.size - 1; i >= 0; i--) {
            Unit u = pendingMcvs.get(i);
            if (u == null || u.dead || !u.isAdded() || !McvSystem.isMcv(u.type)) {
                pendingMcvs.remove(i);
                continue;
            }
            if (selected == null || !selected.contains(u)) {
                pendingMcvs.remove(i);
                continue;
            }
            CommandAI cmd = commandOrNull(u);
            if (cmd == null || cmd.currentCommand() != McvDeployCommand.deployCommand || cmd.targetPos != null) {
                pendingMcvs.remove(i);
            }
        }
        if (pendingMcvs.isEmpty()) {
            active = false;
        }
    }

    private static void drawPlacement() {
        if (Vars.headless || Vars.state == null || Vars.state.isMenu() || Vars.player == null) return;

        // Draw confirmed pending core deployment blueprints for all friendly MCVs en route.
        if (Groups.unit != null) {
            for (Unit u : Groups.unit) {
                if (u == null || u.dead || u.team != Vars.player.team() || !McvSystem.isMcv(u.type)) continue;
                CommandAI cmd = commandOrNull(u);
                if (cmd != null && cmd.currentCommand() == McvDeployCommand.deployCommand && cmd.targetPos != null) {
                    Block coreBlock = McvSystem.coreForUnit(u.type);
                    int ax = McvSystem.anchorTileX(cmd.targetPos.x, coreBlock.size);
                    int ay = McvSystem.anchorTileY(cmd.targetPos.y, coreBlock.size);
                    boolean valid = McvSystem.canDeployAt(u.team, coreBlock, ax, ay, u);
                    float progress = valid ? McvSystem.deployProgress(u, ax, ay) : 0f;
                    McvFx.drawDeployGhost(coreBlock, ax, ay, valid, false, u.x, u.y, progress);
                }
            }
        }

        // Draw cursor-following core blueprint ghost while in placement mode.
        if (!active || Core.input == null) return;
        if (Core.scene != null && Core.scene.hasMouse()) return;

        float mx = Core.input.mouseWorldX();
        float my = Core.input.mouseWorldY();
        Unit mcv = cursorVehicle();
        if (mcv == null) return;

        Block coreBlock = McvSystem.coreForUnit(mcv.type);
        int ax = McvSystem.anchorTileX(mx, coreBlock.size);
        int ay = McvSystem.anchorTileY(my, coreBlock.size);
        boolean valid = McvSystem.canDeployAt(mcv.team, coreBlock, ax, ay, mcv);
        McvFx.drawDeployGhost(coreBlock, ax, ay, valid, true, mcv.x, mcv.y, 0f);
        if (valid && coreBlock instanceof MarineCoreBlock marine) marine.drawOutput(ax, ay);
    }
}
