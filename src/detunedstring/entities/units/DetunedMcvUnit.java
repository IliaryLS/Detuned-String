package detunedstring.entities.units;

import arc.Core;
import arc.struct.IntSet;
import arc.struct.ObjectIntMap;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.type.DetunedMcvUnitType;
import detunedstring.world.mcv.McvSystem;
import mindustry.Vars;
import mindustry.content.Fx;
import mindustry.entities.Effect;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.EntityMapping;
import mindustry.gen.TankUnit;
import mindustry.type.Item;

/**
 * Dedicated entity class for MCV mobile core units.
 * - Carries per-unit overflow items from packed cores (serialized in saves).
 * - Retains the packed core's unit cap bonus while alive.
 * - Enforces crushSize-limited crushing against enemy buildings when moving.
 * - Triggers a core-grade explosion and localized alert on destruction, losing carried cargo.
 */
public class DetunedMcvUnit extends TankUnit {
    public static int classId = -1;

    public final ObjectIntMap<Item> carriedItems = new ObjectIntMap<>();
    public transient boolean deploying = false;
    private transient boolean unitCapApplied = false;
    private transient Team unitCapTeam = null;
    private transient final IntSet crushedThisTick = new IntSet();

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

    /**
     * Crushes enemy buildings overlapped by this MCV's footprint whose block.size <= crushSize.
     */
    public void updateCrushSize() {
        if ((Vars.net != null && Vars.net.client()) || dead || !isAdded() || Vars.world == null || Vars.world.tiles == null) {
            return;
        }
        if (!(type instanceof DetunedMcvUnitType mt)) return;
        float dmgPerTick = mt.sizedCrushDamage > 0f ? mt.sizedCrushDamage : mt.crushDamage;
        if (mt.crushSize <= 0 || dmgPerTick <= 0f) return;

        float half = mt.hitSize * 0.5f;
        int minX = (int) Math.floor((x - half) / Vars.tilesize);
        int maxX = (int) Math.floor((x + half) / Vars.tilesize);
        int minY = (int) Math.floor((y - half) / Vars.tilesize);
        int maxY = (int) Math.floor((y + half) / Vars.tilesize);

        crushedThisTick.clear();
        float dmg = dmgPerTick * mt.crushBuildingDamageMult * Time.delta;
        for (int tx = minX; tx <= maxX; tx++) {
            for (int ty = minY; ty <= maxY; ty++) {
                Building b = Vars.world.build(tx, ty);
                if (b == null || b.dead() || b.team == team) continue;
                if (b.block.size <= mt.crushSize && crushedThisTick.add(b.id)) {
                    b.damage(team, dmg);
                }
            }
        }
    }

    @Override
    public void add() {
        super.add();
        if (added) {
            McvSystem.added(this);
            syncUnitCap(true);
        }
    }

    @Override
    public void remove() {
        McvSystem.removed(this);
        syncUnitCap(false);
        super.remove();
    }

    @Override
    public void update() {
        if (vel.len2() > 0.0025f) {
            updateCrushSize();
        }
        super.update();
        if (added && Vars.net != null && Vars.net.client()) McvSystem.updateClientPreview(this);
        if (added && unitCapTeam != team) {
            syncUnitCap(true);
        }
    }

    @Override
    public void destroy() {
        if (!deploying && isAdded()) {
            DetunedMcvUnitType mt = type instanceof DetunedMcvUnitType m ? m : null;
            boolean loseCargo = mt == null || mt.loseCargoOnDestroy;
            boolean blast = mt == null || mt.coreDestructionBlast;

            int lost = totalCarriedItems();
            if (loseCargo) {
                carriedItems.clear();
            }

            if (blast) {
                Fx.coreExplosion.at(x, y);
                Effect.shake(14f, 24f, x, y);
            }

            String unitName = type != null ? type.localizedName : "MCV";
            String msg = (loseCargo && lost > 0)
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
