package detunedstring.entities.bullet;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Angles;
import arc.math.Interp;
import arc.math.Mathf;
import arc.struct.Seq;
import mindustry.Vars;
import mindustry.entities.Effect;
import mindustry.game.Team;
import mindustry.gen.Bullet;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.TimedKillc;
import mindustry.gen.Unit;

/**
 * Shared anti-missile disarm and ordinary-bullet interception helpers.
 * Despawns defeated missile units via Call.unitDespawn / remove() so shootOnDeath
 * never fires (no accidental nuclear airburst when intercepted).
 */
public final class AntiMissileSupport {
    public static final Color COLOR_DISARM = Color.valueOf("9ad7ff");

    public static final Effect disarmEffect = new Effect(18f, e -> {
        Draw.color(COLOR_DISARM, Color.white, e.fin() * 0.45f);
        Lines.stroke(1.6f * e.fout());
        Lines.circle(e.x, e.y, 4f + e.fin(Interp.pow2Out) * 16f);
        for (int i = 0; i < 6; i++) {
            float ang = i * 60f + e.rotation;
            float r0 = 3f + e.fin(Interp.pow2Out) * 8f;
            float r1 = r0 + 5f * e.fout();
            Lines.lineAngle(e.x + Angles.trnsx(ang, r0), e.y + Angles.trnsy(ang, r0), ang, r1 - r0);
        }
    });

    private static final Seq<Unit> tmpMissiles = new Seq<>();
    private static final Seq<Bullet> tmpBullets = new Seq<>();

    private AntiMissileSupport() {}

    public static boolean isMissileUnit(Unit u) {
        return u != null && !u.dead && u.isAdded() && (u instanceof TimedKillc);
    }

    public static boolean isInterceptableBullet(Bullet enemy, Team friendlyTeam) {
        return enemy != null
            && enemy.isAdded()
            && !enemy.absorbed
            && enemy.team != friendlyTeam
            && enemy.type != null
            && enemy.type.hittable
            && enemy.type.absorbable;
    }

    public static void playDisarmEffect(float x, float y) {
        if (Vars.net.server()) {
            Call.effect(disarmEffect, x, y, Mathf.random(360f), COLOR_DISARM);
        } else if (!Vars.headless) {
            disarmEffect.at(x, y, Mathf.random(360f), COLOR_DISARM);
        }
    }

    /**
     * Applies anti-missile damage to an enemy missile unit. If lethal and disarmMissiles=true,
     * silently despawns the missile without triggering destroy() or shootOnDeath.
     */
    public static boolean applyDisarmDamage(Bullet b, Unit target, float rawDamage,
                                            boolean disarmMissiles, float antiMissileDamageMultiplier) {
        if (b == null || target == null || target.team == b.team || !isMissileUnit(target)) return false;
        float effDamage = rawDamage * antiMissileDamageMultiplier;
        if (effDamage <= 0f) return false;

        if (disarmMissiles && target.health <= effDamage) {
            float tx = target.x;
            float ty = target.y;
            if (Vars.net.server()) {
                Call.unitDespawn(target);
            } else {
                target.remove();
            }
            playDisarmEffect(tx, ty);
            return true;
        }

        target.damage(effDamage);
        return true;
    }

    /**
     * Sweeps both enemy missile units and (optionally) ordinary hittable/absorbable enemy bullets
     * within the given splash radius.
     */
    public static int disarmSplashTargets(Bullet b, float x, float y, float radius, float splashDmg,
                                          boolean disarmMissiles, boolean interceptBullets,
                                          float antiMissileDamageMultiplier, float bulletInterceptDamage) {
        if (b == null || radius <= 0f) return 0;
        int handled = 0;

        if (disarmMissiles && Groups.unit != null) {
            tmpMissiles.clear();
            for (Unit u : Groups.unit) {
                if (!isMissileUnit(u) || u.team == b.team) continue;
                float hitR = radius + u.hitSize * 0.5f;
                if (Mathf.dst2(x, y, u.x, u.y) <= hitR * hitR) {
                    tmpMissiles.add(u);
                }
            }
            float raw = splashDmg * b.damageMultiplier();
            for (Unit u : tmpMissiles) {
                if (applyDisarmDamage(b, u, raw, true, antiMissileDamageMultiplier)) {
                    handled++;
                }
            }
            tmpMissiles.clear();
        }

        if (interceptBullets && Groups.bullet != null) {
            tmpBullets.clear();
            for (Bullet eb : Groups.bullet) {
                if (eb == b || !isInterceptableBullet(eb, b.team)) continue;
                float hitR = radius + eb.hitSize * 0.5f;
                if (Mathf.dst2(x, y, eb.x, eb.y) <= hitR * hitR) {
                    tmpBullets.add(eb);
                }
            }
            float power = bulletInterceptDamage > 0f
                ? bulletInterceptDamage
                : (splashDmg * b.damageMultiplier() * antiMissileDamageMultiplier);
            if (power > 0f) {
                for (Bullet eb : tmpBullets) {
                    if (eb.absorbed || !eb.isAdded()) continue;
                    if (eb.damage <= power) {
                        float ex = eb.x;
                        float ey = eb.y;
                        eb.absorb();
                        playDisarmEffect(ex, ey);
                    } else {
                        eb.damage -= power;
                    }
                    handled++;
                }
            }
            tmpBullets.clear();
        }

        return handled;
    }
}
