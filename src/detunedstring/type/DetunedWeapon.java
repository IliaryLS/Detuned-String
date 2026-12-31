package detunedstring.type;

import arc.Core;
import arc.math.Angles;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
import arc.util.Tmp;
import mindustry.Vars;
import mindustry.entities.Effect;
import mindustry.entities.Mover;
import mindustry.entities.units.WeaponMount;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.type.UnitType;
import mindustry.type.Weapon;

/**
 * Custom Weapon subclass supporting declarative neutral (Team 0 / derelict) damage.
 * When neutralDamage=true, NEUTRAL_TEAM (Team.derelict) is passed directly to bullet.create(...)
 * without ever mutating the firing unit's team. All nested frag/spawn/interval bullets inherit
 * Team 0 automatically, damaging both allies and enemies.
 */
public class DetunedWeapon extends Weapon {
    /** Team 0 (derelict) used for neutral friendly-fire damage. */
    public static final Team NEUTRAL_TEAM = Team.derelict;

    /** When true, emitted projectiles and all nested sub-projectiles belong to Team 0. */
    public boolean neutralDamage = false;

    public DetunedWeapon() {
        super();
    }

    public DetunedWeapon(String name) {
        super(name);
    }

    @Override
    protected void bullet(Unit unit, WeaponMount mount, float xOffset, float yOffset, float angleOffset, Mover mover) {
        if (!neutralDamage || unit == null) {
            super.bullet(unit, mount, xOffset, yOffset, angleOffset, mover);
            return;
        }
        if (!unit.isAdded()) return;

        mount.charging = false;
        float xSpread = Mathf.range(xRand);
        float ySpread = Mathf.range(yRand);
        float weaponRotation = unit.rotation - 90f + (rotate ? mount.rotation : baseRotation);
        float mountX = unit.x + Angles.trnsx(unit.rotation - 90f, x, y);
        float mountY = unit.y + Angles.trnsy(unit.rotation - 90f, x, y);
        float bulletX = mountX + Angles.trnsx(weaponRotation, shootX + xOffset + xSpread, shootY + yOffset + ySpread);
        float bulletY = mountY + Angles.trnsy(weaponRotation, shootX + xOffset + xSpread, shootY + yOffset + ySpread);
        float shootAngle = bulletRotation(unit, mount, bulletX, bulletY) + angleOffset;
        float lifeScl = bullet.scaleLife ? Mathf.clamp(Mathf.dst(bulletX, bulletY, mount.aimX, mount.aimY) / bullet.range) : 1f;
        float angle = shootAngle + Mathf.range(inaccuracy + bullet.inaccuracy);
        float velScl = (1f - velocityRnd) + Mathf.random(velocityRnd) + extraVelocity;

        // Pass NEUTRAL_TEAM (Team 0) directly — never mutate unit.team
        mount.bullet = bullet.create(unit, unit, NEUTRAL_TEAM, bulletX, bulletY, angle, -1f, velScl, lifeScl, null, mover, mount.aimX, mount.aimY, mount.target);
        handleBullet(unit, mount, mount.bullet);

        if (!Vars.headless) {
            if (!continuous) {
                shootSound.at(bulletX, bulletY, Mathf.random(soundPitchMin, soundPitchMax), shootSoundVolume);
            } else {
                initialShootSound.at(bulletX, bulletY, Mathf.random(soundPitchMin, soundPitchMax), shootSoundVolume);
            }
        }

        if (mount.allowShootEffects) {
            ejectEffect.at(mountX, mountY, angle * Mathf.sign(this.x));
            bullet.shootEffect.at(bulletX, bulletY, angle, bullet.hitColor, unit);
            bullet.smokeEffect.at(bulletX, bulletY, angle, bullet.hitColor, unit);
        }

        unit.vel.add(Tmp.v1.trns(shootAngle + 180f, bullet.recoil));
        Effect.shake(shake, shake, bulletX, bulletY);
        mount.recoil = 1f;
        mount.heat = 1f;
    }

    @Override
    public void addStats(UnitType u, Table t) {
        super.addStats(u, t);
        if (neutralDamage) {
            t.row();
            t.add(Core.bundle.get("stat.detuned-string-neutral-damage",
                "[scarlet]Neutral Damage[] (damages both allies and enemies)")).left();
        }
    }
}
