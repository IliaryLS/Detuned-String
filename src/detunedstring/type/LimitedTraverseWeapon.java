package detunedstring.type;

import arc.math.Angles;
import arc.math.Mathf;
import arc.util.Time;
import mindustry.entities.units.WeaponMount;
import mindustry.gen.Unit;
import mindustry.type.Weapon;

/** A ship's main battery must go around the superstructure when changing broadsides. */
public class LimitedTraverseWeapon extends Weapon {
    private static float signed(float angle) {
        return Mathf.mod(angle + 180f, 360f) - 180f;
    }

    @Override
    public void update(Unit unit, WeaponMount mount) {
        if (!rotate || rotationLimit >= 360f || !(mount.rotate || mount.shoot) || !unit.canShoot()) {
            super.update(unit, mount);
            return;
        }

        float pivotX = unit.x + Angles.trnsx(unit.rotation - 90f, x, y);
        float pivotY = unit.y + Angles.trnsy(unit.rotation - 90f, x, y);
        float aim = Angles.angle(pivotX, pivotY, mount.aimX, mount.aimY) - unit.rotation;
        float current = signed(mount.rotation - baseRotation);
        float target = signed(aim - baseRotation);
        float limit = rotationLimit * .5f;
        // Keep vanilla aiming, shot timing and spread whenever its shortest arc is legal.
        if (Math.abs(target) <= limit + .001f && Math.abs(target - current) < 179.999f) {
            super.update(unit, mount);
            return;
        }

        // Stay on the current side when the aim jitters across the blind sector's midpoint.
        if (Math.abs(target) > Math.max(179f, limit)) target = current < 0f ? -limit : limit;
        mount.targetRotation = aim;
        mount.rotation = baseRotation + Mathf.approach(current, Mathf.clamp(target, -limit, limit),
            rotateSpeed * Time.delta);

        // Skip a second turn and firing at the stop. Reload, recoil and heat still advance.
        boolean turn = mount.rotate, fire = mount.shoot;
        mount.rotate = mount.shoot = false;
        try {
            super.update(unit, mount);
        } finally {
            mount.rotate = turn;
            mount.shoot = fire;
        }
    }
}
