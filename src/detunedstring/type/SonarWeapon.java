package detunedstring.type;

import arc.math.Angles;
import arc.util.Time;
import detunedstring.entities.abilities.DiveAbility;
import mindustry.Vars;
import mindustry.ai.UnitStance;
import mindustry.ai.types.CommandAI;
import mindustry.ai.types.LogicAI;
import mindustry.entities.Units;
import mindustry.entities.units.WeaponMount;
import mindustry.gen.Unit;
import mindustry.type.Weapon;

/** Ping even if there is no lockable target. Keep the original weapon, reload,
 * range, sound and splash status for both automatic and manual pings. */
public class SonarWeapon extends Weapon {
    @Override
    public void update(Unit unit, WeaponMount mount) {
        if (!Vars.net.client() && !mount.shoot && mount.reload <= 0f && unit.canShoot()
            && !unit.isPlayer() && !(unit.controller() instanceof LogicAI)
            && !(unit.controller() instanceof CommandAI ai && ai.hasStance(UnitStance.holdFire))
            && (mount.retarget -= Time.delta) <= 0f) {
            mount.retarget = targetInterval;
            float r = bullet.splashDamageRadius;
            float sx = unit.x + Angles.trnsx(unit.rotation - 90, x, y);
            float sy = unit.y + Angles.trnsy(unit.rotation - 90, x, y);
            mount.shoot = Units.nearbyCheck(sx - r, sy - r, r * 2f, r * 2f, other ->
                other.isValid() && DiveAbility.hidden(other, unit.team) && other.within(sx, sy, r)
                && (!Vars.state.rules.fog || Vars.fogControl.isVisible(unit.team, other.x, other.y)));
        }
        super.update(unit, mount);
    }
}
