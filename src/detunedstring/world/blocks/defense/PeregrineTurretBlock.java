package detunedstring.world.blocks.defense;

import arc.struct.ObjectSet;
import detunedstring.DetunedStringMod;
import mindustry.Vars;
import mindustry.content.Items;
import mindustry.entities.bullet.BulletType;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.UnitType;
import mindustry.world.blocks.defense.turrets.ItemTurret;

/**
 * Native Java turret subclass for Peregrine Counterpoint Anti-Missile interception
 * (replacing scathe-antimissile-wp.mlog v2.8).
 * When loaded with titanium (counterpoint interceptor ammo), natively locks onto
 * incoming enemy strategic missiles at 20 Hz without world-processor control claims.
 */
public class PeregrineTurretBlock extends ItemTurret {
    private static final float INTERCEPT_SCAN_INTERVAL = 3f; // 20 Hz

    private static final ObjectSet<UnitType> interceptableMissiles = new ObjectSet<>();
    private static boolean missilesResolved = false;

    public PeregrineTurretBlock(String name) {
        super(name);
    }

    public static void resolveMissiles() {
        interceptableMissiles.clear();
        if (Vars.content == null) return;

        addIfPresent("scathe-missile");
        addIfPresent("scathe-missile-phase");
        addIfPresent("scathe-missile-surge");
        addIfPresent(DetunedStringMod.name("meridian-missile-oblivion"));
        addIfPresent(DetunedStringMod.name("peregrine-missile-requiem"));
        addIfPresent(DetunedStringMod.name("peregrine-missile-photolysis"));
        addIfPresent(DetunedStringMod.name("peregrine-missile-fractal"));
        missilesResolved = true;
    }

    private static void addIfPresent(String name) {
        UnitType u = Vars.content.unit(name);
        if (u != null) {
            interceptableMissiles.add(u);
        }
    }

    public static boolean isInterceptableMissile(UnitType type) {
        if (type == null) return false;
        if (!missilesResolved && Vars.content != null) {
            resolveMissiles();
        }
        return interceptableMissiles.contains(type);
    }

    public static int interceptableCount() {
        if (!missilesResolved && Vars.content != null) {
            resolveMissiles();
        }
        return interceptableMissiles.size;
    }

    public class PeregrineTurretBuild extends ItemTurretBuild {
        private float interceptScanTimer = 0f;

        public boolean isCounterpointLoaded() {
            BulletType titaniumAmmo = ammoTypes.get(Items.titanium);
            return hasAmmo() && titaniumAmmo != null && peekAmmo() == titaniumAmmo;
        }

        @Override
        public void updateTile() {
            if (!controlled() && !logicControlled() && isCounterpointLoaded() && target == null) {
                interceptScanTimer += delta();
                if (interceptScanTimer >= INTERCEPT_SCAN_INTERVAL) {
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
                        if (u.team == team || !isInterceptableMissile(u.type)) continue;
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
            if (target instanceof Unit u && isInterceptableMissile(u.type)) {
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
