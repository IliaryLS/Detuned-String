package detunedstring.world.command;

import arc.Core;
import arc.Events;
import arc.func.Boolf;
import arc.math.geom.Vec2;
import arc.scene.event.HandCursorListener;
import arc.scene.style.Drawable;
import arc.scene.ui.layout.Cell;
import arc.scene.ui.layout.Table;
import arc.struct.ObjectIntMap;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Reflect;
import detunedstring.DetunedStringMod;
import detunedstring.ai.McvDeployCommand;
import detunedstring.ui.FleetDialog;
import detunedstring.world.campaign.FleetPlans;
import detunedstring.world.mcv.McvSystem;
import detunedstring.world.blocks.payloads.WarpGateBlock;
import detunedstring.world.blocks.payloads.WarpGateBlock.WarpGateBuild;
import mindustry.ai.UnitCommand;
import mindustry.Vars;
import mindustry.ai.UnitStance;
import mindustry.game.EventType;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.ui.fragments.PlacementFragment;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.meta.StatValues;

import java.lang.reflect.Field;

/** A separate building row below v160.8's independently rebuilt unit controls. */
final class BuildingCommandPanel extends Table {
    private static Field commandTable;
    private static boolean unavailable;

    private final Table units;
    private boolean groundOrder, dispatch;
    private final Seq<Building> selection = new Seq<>();
    private final Seq<Building> next = new Seq<>();

    private BuildingCommandPanel(Table units) {
        this.units = units;
        update(this::refresh);
    }

    static void ensureAttached() {
        if (unavailable || Vars.control == null || Vars.control.input == null || !Vars.control.input.commandMode
            || Vars.ui == null || Vars.ui.hudfrag == null || Vars.ui.hudfrag.blockfrag == null) return;

        // World loads and unlocks replace both commandTable and rebuildCommand. Cache only
        // the field and wrap each live table once, leaving the native callback untouched.
        PlacementFragment fragment = Vars.ui.hudfrag.blockfrag;
        try {
            if (commandTable == null) {
                commandTable = PlacementFragment.class.getDeclaredField("commandTable");
                commandTable.setAccessible(true);
            }
            Table panel = (Table)commandTable.get(fragment);
            if (panel == null || panel.getCells().isEmpty()) return;
            Cell<?> slot = panel.getCells().peek();
            if (!(slot.get() instanceof Table units) || units instanceof BuildingCommandPanel) return;
            // A rebuild during command mode leaves the new stack showing the block palette.
            // Let PlacementFragment switch in the new command table and size its last cell.
            if (panel.parent == null) Reflect.set(PlacementFragment.class, fragment, "wasCommandMode", false);
            slot.setElement(new BuildingCommandPanel(units));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            unavailable = true;
            Log.warn("[@] Could not attach building commands: @", DetunedStringMod.MOD_NAME, ex);
        }
    }

    private void refresh() {
        var input = Vars.control.input;
        if (Vars.player == null || !input.commandMode) return;
        next.clear();
        for (Building b : input.commandBuildings) {
            if (b == null || !b.isValid() || b.team != Vars.player.team()) continue;
            if (b instanceof WarpGateBuild || b instanceof TurretBuild || (b instanceof CoreBuild && McvSystem.unitForCore(b.block) != null)) {
                next.add(b);
            }
        }
        // Keep the native "No units" placeholder only for a completely empty selection.
        boolean showUnits = next.isEmpty() || input.selectedUnits.any();
        boolean canBatch = next.contains(b -> b instanceof WarpGateBuild gate && gate.ground);
        boolean canDispatch = input.selectedUnits.any() && FleetPlans.currentBase() != null
            && input.selectedUnits.contains(u -> FleetPlans.eligible(u, Vars.player.team()));
        if (selection.equals(next) && showUnits == (units.parent == this) && groundOrder == canBatch
            && dispatch == canDispatch) return;
        groundOrder = canBatch;
        dispatch = canDispatch;
        selection.set(next);
        clearChildren();
        if (showUnits) add(units).grow().row();
        if (dispatch) {
            button("@detuned-string.fleet.dispatch", Icon.planet, Styles.flatt, FleetDialog::dispatch)
                .name("detuned-string-dispatch").height(48f).growX().row();
        }
        if (selection.isEmpty()) return;
        if (showUnits) image().color(Pal.gray).height(3f).growX().pad(7f).row();
        table(this::buildRow).growX().left();
    }

    private void buildRow(Table row) {
        row.left();
        var counts = new ObjectIntMap<Block>();
        var cores = new Seq<CoreBuild>();
        var turrets = new Seq<TurretBuild>();
        var gates = new Seq<WarpGateBuild>();
        for (Building b : selection) {
            counts.increment(b.block, 0, 1);
            if (b instanceof CoreBuild core) cores.add(core);
            if (b instanceof TurretBuild turret) turrets.add(turret);
            if (b instanceof WarpGateBuild gate) gates.add(gate);
        }

        Table icons = row.table().left().get().left();
        for (Block block : Seq.with(counts.keys()).sort(b -> b.id)) {
            var stack = StatValues.stack(block, counts.get(block, 0));
            stack.clearListeners();
            stack.addListener(new HandCursorListener());
            stack.clicked(() -> {
                Vars.control.input.commandBuildings.retainAll(b -> b != null && b.block == block);
                Events.fire(EventType.Trigger.unitCommandChange);
            });
            icons.add(stack).name("detuned-string-count-" + block.name).pad(4f).tooltip(block.localizedName);
            if (icons.getCells().size % 7 == 0) icons.row();
        }

        // Fit into the native six-button width. Large selections wrap the counters first.
        int buttons = (cores.any() ? 1 : 0) + (turrets.any() ? 3 : 0) + (gates.any() ? 1 : 0) + (groundOrder ? 1 : 0);
        int counterWidth = counts.size * (32 + 2 * 4);
        int separatorWidth = 3 + 2 * 7;
        if (counterWidth + separatorWidth + buttons * 50 <= 6 * 50) {
            row.image().width(3f).height(32f).color(Pal.gray).pad(7f);
        } else {
            row.row();
        }
        Table commands = row.table().left().get();
        if (groundOrder) {
            commands.button(UnitCommand.enterPayloadCommand.getIcon(), Styles.clearNonei, () -> {
                int[] active = gates.mapInt(Building::pos, gate -> gate.ground && gate.previewReady()).toArray();
                if (active.length > 0) Call.commandBuilding(Vars.player, active, WarpGateBlock.batchOrder);
            }).name("detuned-string-warp-batch").size(50f)
                .disabled(b -> !gates.contains(g -> g.ground && g.previewReady() && g.windup == 0f))
                .tooltip(Core.bundle.get("ui.detuned-string-warp-batch"));
        }
        if (gates.any()) {
            commands.button(Icon.cancel, Styles.clearNonei, () -> {
                for (var gate : gates) {
                    Call.commandBuilding(Vars.player, new int[]{gate.pos()}, new Vec2(gate.x, gate.y));
                }
            }).name("detuned-string-warp-clear").size(50f).disabled(b -> !gates.contains(g -> g.destination != -1))
                .tooltip(Core.bundle.get("ui.detuned-string-warp-clear"));
        }
        if (cores.any()) {
            commands.button(Icon.icons.get(McvDeployCommand.PACK_ICON), Styles.clearNoneTogglei, () -> {
                for (CoreBuild core : cores) {
                    Call.commandBuilding(Vars.player, new int[]{core.pos()}, new Vec2(core.x, core.y));
                }
            }).name("detuned-string-pack-core").size(50f).checked(b -> false)
                .tooltip(Core.bundle.get("ui.detuned-string-cmd-pack-core"));
        }
        if (turrets.any()) {
            int[] positions = turrets.mapInt(Building::pos).toArray();
            modeButton(commands, turrets, positions, Icon.defense, "auto-focus",
                Core.bundle.get("ui.detuned-string-cmd-auto-focus"), BuildingCommandSystem.CMD_FOCUS_TARGET, BuildingCommandSystem::isFocusing);
            modeButton(commands, turrets, positions, Icon.turret, "force-attack",
                Core.bundle.get("ui.detuned-string-cmd-force-attack"), BuildingCommandSystem.CMD_ENABLE_FORCE_ATTACK, BuildingCommandSystem::isForceAttackEnabled);
            modeButton(commands, turrets, positions, UnitStance.holdFire.getIcon(), "hold-fire",
                UnitStance.holdFire.localized(), BuildingCommandSystem.CMD_HOLD_FIRE, BuildingCommandSystem::isHoldingFire);
        }
    }

    private static void modeButton(Table row, Seq<TurretBuild> turrets, int[] positions, Drawable icon,
                                   String id, String tooltip, Vec2 command, Boolf<TurretBuild> active) {
        row.button(icon, Styles.clearNoneTogglei, () -> {
            // Resolve mixed selections locally, then send an explicit, idempotent order.
            Vec2 order = turrets.allMatch(active) ? BuildingCommandSystem.CMD_AUTO : command;
            Call.commandBuilding(Vars.player, positions, order);
        }).name("detuned-string-" + id).size(50f).tooltip(tooltip).checked(b -> turrets.allMatch(active));
    }
}
