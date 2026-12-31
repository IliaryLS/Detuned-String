package detunedstring.entities.bullet;

import mindustry.entities.bullet.BasicBulletType;
import mindustry.gen.Bullet;
import mindustry.gen.Hitboxc;
import mindustry.gen.Unit;

/**
 * BasicBulletType extension supporting silent anti-missile disarming and ordinary-bullet interception.
 */
public class DetunedBulletType extends BasicBulletType {
    /** When true, lethal hits on enemy missile units despawn them without triggering shootOnDeath. */
    public boolean disarmMissiles = false;
    /** When true (and disarmMissiles=true), splash sweeps also intercept ordinary hittable/absorbable enemy bullets. */
    public boolean interceptBullets = true;
    /** Damage multiplier applied specifically against enemy missile units (and bullets if bulletInterceptDamage <= 0). */
    public float antiMissileDamageMultiplier = 1f;
    /** Custom splash radius for disarming/interception; falls back to splashDamageRadius when <= 0. */
    public float disarmRadius = 0f;
    /** Explicit power for absorbing/damaging ordinary enemy bullets; auto-calculated when <= 0. */
    public float bulletInterceptDamage = 0f;

    public DetunedBulletType() {
        super();
    }

    public DetunedBulletType(float speed, float damage) {
        super(speed, damage);
    }

    @Override
    public void hitEntity(Bullet b, Hitboxc entity, float health) {
        if (disarmMissiles && entity instanceof Unit u && u.team != b.team && AntiMissileSupport.isMissileUnit(u)) {
            AntiMissileSupport.applyDisarmDamage(b, u, b.damage, true, antiMissileDamageMultiplier);
            return;
        }
        super.hitEntity(b, entity, health);
    }

    @Override
    public void createSplashDamage(Bullet b, float x, float y) {
        if (disarmMissiles) {
            float rad = disarmRadius > 0f ? disarmRadius : splashDamageRadius;
            float dmg = splashDamage > 0f ? splashDamage : b.damage;
            AntiMissileSupport.disarmSplashTargets(
                b, x, y, rad, dmg, true, interceptBullets, antiMissileDamageMultiplier, bulletInterceptDamage
            );
        }
        super.createSplashDamage(b, x, y);
    }
}
