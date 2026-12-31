package detunedstring.entities.units;

import arc.Core;
import arc.struct.ObjectIntMap;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.type.DetunedMcvUnitType;
import mindustry.Vars;
import mindustry.content.Fx;
import mindustry.entities.Effect;
import mindustry.game.Team;
import mindustry.gen.Call;
import mindustry.gen.EntityMapping;
import mindustry.gen.TankUnit;
import mindustry.type.Item;

/**
 * Dedicated entity class for MCV mobile core units.
 * - Carries per-unit overflow items from packed cores (serialized in saves).
 * - Retains the packed core's unit cap bonus while alive.
 * - Triggers a core-grade explosion and localized alert on destruction, losing carried cargo.
 */
public class DetunedMcvUnit extends TankUnit {
    public static int classId = -1;

    public final ObjectIntMap<Item> carriedItems = new ObjectIntMap<>();
    public transient boolean deploying = false;
    private transient boolean unitCapApplied = false;
    private transient Team unitCapTeam = null;

    public static void registerEntity() {
        if (classId < 0) {
            classId = EntityMapping.register("detuned-string-mcv-unit", DetunedMcvUnit::new);
        }
    }

    @Override
    public int classId() {
        return classId;
    }

    public int totalCarriedItems() {
        int total = 0;
        for (ObjectIntMap.Entry<Item> e : carriedItems) {
            if (e.value > 0) total += e.value;
        }
        return total;
    }

    public int coreUnitCapBonus() {
        return type instanceof DetunedMcvUnitType mt ? mt.coreUnitCapBonus : 0;
    }

    private void syncUnitCap(boolean shouldApply) {
        int bonus = coreUnitCapBonus();
        if (!shouldApply) {
            if (unitCapApplied && unitCapTeam != null && bonus > 0) {
                unitCapTeam.data().unitCap = Math.max(0, unitCapTeam.data().unitCap - bonus);
            }
            unitCapApplied = false;
            unitCapTeam = null;
            return;
        }

        if (unitCapApplied && unitCapTeam != team) {
            if (unitCapTeam != null && bonus > 0) {
                unitCapTeam.data().unitCap = Math.max(0, unitCapTeam.data().unitCap - bonus);
            }
            unitCapApplied = false;
            unitCapTeam = null;
        }

        if (!unitCapApplied && team != null && bonus > 0) {
            team.data().unitCap += bonus;
            unitCapApplied = true;
            unitCapTeam = team;
        }
    }

    @Override
    public void add() {
        super.add();
        if (added) {
            syncUnitCap(true);
        }
    }

    @Override
    public void remove() {
        syncUnitCap(false);
        super.remove();
    }

    @Override
    public void update() {
        super.update();
        if (added && unitCapTeam != team) {
            syncUnitCap(true);
        }
    }

    @Override
    public void destroy() {
        if (!deploying && isAdded()) {
            int lost = totalCarriedItems();
            carriedItems.clear();

            Fx.coreExplosion.at(x, y);
            Effect.shake(14f, 24f, x, y);

            String unitName = type != null ? type.localizedName : "MCV";
            String msg = lost > 0
                ? Core.bundle.format("ui.detuned-string-mcv-destroyed-items", unitName, lost)
                : Core.bundle.format("ui.detuned-string-mcv-destroyed", unitName);

            if (!Vars.headless && Vars.ui != null && Vars.ui.hudfrag != null
                && Vars.player != null && Vars.player.team() == team) {
                Vars.ui.hudfrag.showToast(msg);
            }
            if (Vars.net != null && Vars.net.server()) {
                Call.infoToast(msg, 4.5f);
            }
        }
        super.destroy();
    }

    @Override
    public void write(Writes write) {
        super.write(write);
        int count = 0;
        for (ObjectIntMap.Entry<Item> e : carriedItems) {
            if (e.key != null && e.value > 0) count++;
        }
        write.s(count);
        for (ObjectIntMap.Entry<Item> e : carriedItems) {
            if (e.key != null && e.value > 0) {
                write.str(e.key.name);
                write.i(e.value);
            }
        }
    }

    @Override
    public void read(Reads read) {
        super.read(read);
        carriedItems.clear();
        int count = read.s();
        for (int i = 0; i < count; i++) {
            String name = read.str();
            int amount = read.i();
            if (Vars.content != null && amount > 0) {
                Item item = Vars.content.item(name);
                if (item != null) {
                    carriedItems.put(item, amount);
                }
            }
        }
    }
}
