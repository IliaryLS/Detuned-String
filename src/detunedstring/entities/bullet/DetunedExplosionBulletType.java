package detunedstring.entities.bullet;

import mindustry.entities.bullet.ExplosionBulletType;
import mindustry.gen.Bullet;

/**
 * ExplosionBulletType extension supporting silent anti-missile disarming and ordinary-bullet interception.
 */
public class DetunedExplosionBulletType extends ExplosionBulletType {
    /** When true, lethal splash hits on enemy missile units despawn them without triggering shootOnDeath. */
    public boolean disarmMissiles = false;
    /** When true (and disarmMissiles=true), splash sweeps also intercept ordinary hittable/absorbable enemy bullets. */
    public boolean interceptBullets = true;
    /** Damage multiplier applied specifically against enemy missile units (and bullets if bulletInterceptDamage <= 0). */
    public float antiMissileDamageMultiplier = 1f;
    /** Custom splash radius for disarming/interception; falls back to splashDamageRadius when <= 0. */
    public float disarmRadius = 0f;
    /** Explicit power for absorbing/damaging ordinary enemy bullets; auto-calculated when <= 0. */
    public float bulletInterceptDamage = 0f;

    public DetunedExplosionBulletType() {
        super();
    }

    public DetunedExplosionBulletType(float splashDamage, float splashDamageRadius) {
        super(splashDamage, splashDamageRadius);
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
