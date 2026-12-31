package detunedstring.world.blocks.defense;

import arc.Core;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import detunedstring.DetunedStringMod;
import detunedstring.world.meta.DetunedStats;
import mindustry.Vars;
import mindustry.content.Items;
import mindustry.entities.bullet.BulletType;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.world.blocks.defense.turrets.ItemTurret;

/**
 * Native Java turret subclass for Peregrine Counterpoint Anti-Missile interception
 * (replacing scathe-antimissile-wp.mlog v2.8).
 * Ammo type, scan cadence, and intercept target list are configurable from JSON,
 * and any DetunedUnitType with interceptableMissile=true is automatically included.
 */
public class PeregrineTurretBlock extends ItemTurret {
    public Item interceptAmmo = Items.titanium;
    public float interceptScanInterval = 3f; // 20 Hz default
    public Seq<String> interceptTargetNames = new Seq<>();
    public final ObjectSet<UnitType> interceptTargets = new ObjectSet<>();

    private boolean targetsResolved = false;

    public PeregrineTurretBlock(String name) {
        super(name);
    }

    @Override
    public void init() {
        super.init();
        resolveInterceptTargets();
    }

    @Override
    public void setStats() {
        super.setStats();
        resolveInterceptTargets();
        if (interceptTargets.size > 0 || interceptAmmo != null) {
            stats.add(DetunedStats.interceptTargets, table -> {
                table.left();
                if (interceptAmmo != null && interceptAmmo.uiIcon != null) {
                    table.image(interceptAmmo.uiIcon).size(Vars.iconMed).padRight(4f);
                    table.add(interceptAmmo.localizedName + "  ").left();
                }
                table.add(Core.bundle.format("stat.detuned-string-intercept-count", interceptTargets.size)).left();
            });
        }
    }

    public void resolveInterceptTargets() {
        interceptTargets.clear();
        if (Vars.content == null) return;

        for (String name : interceptTargetNames) {
            addTargetByName(name);
        }

        // Fallback defaults if a turret instance didn't configure interceptTargetNames
        if (interceptTargets.isEmpty()) {
            addTargetByName("scathe-missile");
            addTargetByName("scathe-missile-phase");
            addTargetByName("scathe-missile-surge");
            addTargetByName(DetunedStringMod.name("meridian-missile-oblivion"));
            addTargetByName(DetunedStringMod.name("peregrine-missile-requiem"));
            addTargetByName(DetunedStringMod.name("peregrine-missile-photolysis"));
            addTargetByName(DetunedStringMod.name("peregrine-missile-fractal"));
        }
        targetsResolved = true;
    }

    private void addTargetByName(String name) {
        if (name == null || name.isEmpty() || Vars.content == null) return;
        UnitType u = Vars.content.unit(name);
        if (u != null) {
            interceptTargets.add(u);
        }
    }

    public boolean isInterceptable(UnitType type) {
        if (type == null) return false;
        if (!targetsResolved && Vars.content != null) {
            resolveInterceptTargets();
        }
        return interceptTargets.contains(type);
    }

    public int interceptableCount() {
        if (!targetsResolved && Vars.content != null) {
            resolveInterceptTargets();
        }
        return interceptTargets.size;
    }

    public class PeregrineTurretBuild extends ItemTurretBuild {
        private float interceptScanTimer = 0f;

        public boolean isCounterpointLoaded() {
            BulletType ammoType = interceptAmmo != null ? ammoTypes.get(interceptAmmo) : null;
            return hasAmmo() && ammoType != null && peekAmmo() == ammoType;
        }

        @Override
        public void updateTile() {
            if (!controlled() && !logicControlled() && isCounterpointLoaded() && target == null) {
                interceptScanTimer += delta();
                if (interceptScanTimer >= interceptScanInterval) {
                    interceptScanTimer = 0f;
                    findTarget();
                }
            }
            super.updateTile();
        }

        @Override
        public void findTarget() {
            if (isCounterpointLoaded()) {
                float r = range();
                float bestD2 = r * r;
                Unit best = null;
                if (Groups.unit != null) {
                    for (Unit u : Groups.unit) {
                        if (u == null || u.dead || !u.isAdded() || u.health <= 0f) continue;
                        if (u.team == team || !isInterceptable(u.type)) continue;
                        float d2 = dst2(u);
                        if (d2 <= bestD2) {
                            bestD2 = d2;
                            best = u;
                        }
                    }
                }
                target = best;
                return;
            }
            super.findTarget();
        }

        @Override
        public boolean validateTarget() {
            if (target instanceof Unit u && isInterceptable(u.type)) {
                return isCounterpointLoaded()
                    && !u.dead
                    && u.isAdded()
                    && u.health > 0f
                    && u.team != team
                    && within(u, range());
            }
            return super.validateTarget();
        }
    }
}
