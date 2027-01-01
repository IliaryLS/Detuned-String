package detunedstring.entities.units;

import arc.struct.IntSet;
import arc.struct.ObjectFloatMap;
import arc.struct.ObjectIntMap;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.type.DetunedMcvUnitType;
import detunedstring.world.mcv.McvAlert;
import detunedstring.world.mcv.McvSystem;
import detunedstring.world.water.WaterSurface;
import mindustry.Vars;
import mindustry.content.Fx;
import mindustry.entities.Effect;
import mindustry.entities.EntityCollisions.SolidPred;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.EntityMapping;
import mindustry.gen.TankUnit;
import mindustry.type.Item;
import mindustry.type.Liquid;
import mindustry.world.Tile;

/**
 * Dedicated entity class for MCV mobile core units.
 * - Carries per-unit overflow items from packed cores (serialized in saves).
 * - Retains the packed core's unit cap bonus while alive.
 * - Enforces crushSize-limited crushing against enemy buildings when moving.
 * - Triggers a core-grade explosion and localized alert on destruction, losing carried cargo.
 */
public class DetunedMcvUnit extends TankUnit {
    public static int classId = -1;
    private static final int powerFlag = 1, liquidsFlag = 2;

    public final ObjectIntMap<Item> carriedItems = new ObjectIntMap<>();
    public final ObjectFloatMap<Liquid> carriedLiquids = new ObjectFloatMap<>();
    /** Energy withdrawn from the core's battery. A moving vessel neither generates nor spends it. */
    public float storedPower;
    public transient boolean deploying = false;
    private transient float alertCooldown;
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

    // Keep the same entity ID, cargo and lifecycle as the tracked MCVs. Naval pathfinding
    // comes from UnitType.naval, but manual movement uses the entity's collision predicate.
    @Override
    public SolidPred solidity() {
        if (!type.naval) return super.solidity();
        return isFlying() || ignoreSolids() ? null : DetunedMcvUnit::shore;
    }

    private static boolean shore(int x, int y) {
        Tile tile = Vars.world.tile(x, y);
        return !WaterSurface.water(tile) || tile.solid();
    }

    @Override
    public float floorSpeedMultiplier() {
        if (!type.naval) return super.floorSpeedMultiplier();
        return (floorOn().shallow ? 1f : 1.3f) * speedMultiplier;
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
        if (alertCooldown > 0f) alertCooldown -= Time.delta;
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
    public void rawDamage(float amount) {
        float before = health;
        super.rawDamage(amount);
        // The lethal hit already sent a destruction notice. Coalesce rapid fire.
        if (added && !dead && !deploying && health < before && alertCooldown <= 0f) {
            McvAlert.hit(this);
            alertCooldown = 15f;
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
            carriedLiquids.clear();
            storedPower = 0f;

            if (blast) {
                Fx.coreExplosion.at(x, y);
                Effect.shake(14f, 24f, x, y);
            }

            McvAlert.destroyed(this, loseCargo ? lost : 0);
        }
        super.destroy();
    }

    private static boolean validAmount(float value) {
        return value > 0f && Float.isFinite(value);
    }

    @Override
    public void write(Writes write) {
        super.write(write);
        int count = 0;
        for (ObjectIntMap.Entry<Item> e : carriedItems) {
            if (e.key != null && e.value > 0) count++;
        }
        // Legacy units start with a non-negative cargo count. Complement it only when
        // extra fields follow, so even an empty hold is unambiguous in a nested payload.
        int flags = 0, liquids = 0;
        if (type.naval) {
            if (validAmount(storedPower)) flags |= powerFlag;
            for (var e : carriedLiquids) {
                if (e.key != null && validAmount(e.value)) liquids++;
            }
            if (liquids > 0) flags |= liquidsFlag;
        }
        write.s(flags == 0 ? count : ~count);
        if (flags != 0) write.b(flags);
        if ((flags & powerFlag) != 0) write.f(storedPower);
        if ((flags & liquidsFlag) != 0) {
            write.s(liquids);
            for (var e : carriedLiquids) {
                if (e.key == null || !validAmount(e.value)) continue;
                write.str(e.key.name);
                write.f(e.value);
            }
        }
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
        carriedLiquids.clear();
        storedPower = 0f;
        int count = read.s();
        if (count < 0) {
            count = ~count;
            int flags = read.ub();
            if ((flags & ~(powerFlag | liquidsFlag)) != 0) throw new IllegalArgumentException("Unknown MCV cargo flags: " + flags);
            if ((flags & powerFlag) != 0) {
                float charge = read.f();
                if (type.naval && validAmount(charge)) storedPower = charge;
            }
            if ((flags & liquidsFlag) != 0) {
                int liquids = read.us();
                for (int i = 0; i < liquids; i++) {
                    String name = read.str();
                    float amount = read.f();
                    if (!type.naval || Vars.content == null || !validAmount(amount)) continue;
                    Liquid liquid = Vars.content.liquid(name);
                    if (liquid != null) carriedLiquids.put(liquid, amount);
                }
            }
        }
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
