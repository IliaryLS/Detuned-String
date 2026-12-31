package detunedstring.entities.abilities;

import arc.Core;
import mindustry.entities.abilities.Ability;

/**
 * Declarative unit ability marking a unit as capable of hover-dissolving
 * nearby activated-doralia nodes into mineable ore-doralia.
 */
public class DoraliaDissolveAbility extends Ability {
    /** Maximum center-to-center distance in world units (default 5 tiles = 40). */
    public float range = 40f;
    /** Maximum unit speed to count as stationary hovering. */
    public float settleSpeed = 0.25f;

    @Override
    public String localized() {
        return Core.bundle.get("ability.detuned-string-doralia-dissolve", "Doralia Dissolve");
    }
}
