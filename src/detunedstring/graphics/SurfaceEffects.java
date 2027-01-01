package detunedstring.graphics;

import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.gen.Unit;
import mindustry.world.Tile;

/** Native terrain and impact rules shared by the content mod and the client-only effects. */
public final class SurfaceEffects {
    private SurfaceEffects() {}

    public static boolean water(Tile tile) {
        return tile != null && tile.floor().isLiquid && tile.floor().liquidDrop == Liquids.water;
    }

    static boolean ice(Tile tile) {
        if (tile == null) return false;
        var floor = tile.floor();
        return floor == Blocks.ice || floor == Blocks.iceSnow || floor == Blocks.redIce;
    }

    public static boolean impact(Unit unit) {
        // Match UnitComp.killed/update. A ship is destroyed immediately, so apply
        // the same overkill threshold to its hull without delaying its death.
        if (!unit.type.createWreck || unit.health <= -unit.maxHealth * unit.type.wreckHealthMultiplier) return false;
        if (!unit.type.naval && !(unit.type.flying && unit.dead && unit.isGrounded())) return false;
        Tile tile = unit.tileOn();
        return !unit.isMissile() && (unit.type.drawBody || unit.type.drawCell)
            && water(tile) && tile.block() == Blocks.air;
    }
}
