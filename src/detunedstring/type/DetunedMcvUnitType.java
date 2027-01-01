package detunedstring.type;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.util.Strings;
import detunedstring.entities.units.DetunedMcvUnit;
import detunedstring.world.mcv.McvSystem;
import detunedstring.world.meta.DetunedStats;
import mindustry.Vars;
import mindustry.gen.Unit;
import mindustry.type.unit.TankUnitType;
import mindustry.world.Block;
import mindustry.world.meta.StatUnit;

/**
 * Dedicated UnitType for tracked and naval mobile cores.
 * Attribute-izes core deployment, unit cap retention, crush size, cargo behavior,
 * target priority, and fog-of-war vision, and displays them cleanly in the database.
 */
public class DetunedMcvUnitType extends TankUnitType {
    public int coreUnitCapBonus = 8;
    public int crushSize = 1;
    public float crushBuildingDamageMult = 4.0f;
    public float sizedCrushDamage = 0f;
    public float deployHoldSeconds = 1.0f;
    public boolean carryOverflowItems = true;
    public boolean loseCargoOnDestroy = true;
    public boolean coreDestructionBlast = true;
    public Color coreMarkerColor = Color.valueOf("ffd37f");
    private TextureRegion hullTeam;

    public DetunedMcvUnitType(String name) {
        super(name);
        constructor = DetunedMcvUnit::new;
        drawMinimap = true;
        useUnitCap = false;
    }

    @Override
    public void init() {
        // Move crushDamage into sizedCrushDamage so vanilla TankUnit.update()
        // cannot bypass the crushSize cap on larger buildings.
        if (crushSize > 0 && crushDamage > 0f && sizedCrushDamage <= 0f) {
            sizedCrushDamage = crushDamage;
            crushDamage = 0f;
        }
        super.init();
    }

    @Override
    public void load() {
        super.load();
        if (naval) hullTeam = Core.atlas.find(name + "-team");
    }

    @Override
    public void drawBody(Unit unit) {
        super.drawBody(unit);
        if (hullTeam == null || !hullTeam.found()) return;
        // The hull stripe stays in team colour while the native cell pulses with damage.
        applyColor(unit);
        Draw.color(unit.team.color);
        Draw.rect(hullTeam, unit.x, unit.y, unit.rotation - 90f);
        Draw.reset();
    }

    @Override
    public void setStats() {
        super.setStats();
        Block coreBlock = McvSystem.coreForUnit(this);
        if (coreBlock != null) {
            stats.add(DetunedStats.deployCore, table -> {
                table.left();
                if (coreBlock.uiIcon != null) {
                    table.image(coreBlock.uiIcon).size(Vars.iconMed).padRight(4f);
                }
                table.add(coreBlock.localizedName);
            });
        }
        if (deployHoldSeconds > 0f) {
            stats.add(DetunedStats.deployTime, deployHoldSeconds, StatUnit.seconds);
        }
        if (coreUnitCapBonus > 0) {
            stats.add(DetunedStats.coreUnitCap, "+" + coreUnitCapBonus);
        }
        if (crushSize > 0) {
            stats.add(DetunedStats.crushSize, crushSize + "×" + crushSize);
        }
        if (targetPriority != 0f) {
            stats.add(DetunedStats.targetPriority, Strings.autoFixed(targetPriority, 1));
        }
        if (fogRadius > 0f) {
            stats.add(DetunedStats.fogVision, fogRadius, StatUnit.blocks);
        }
        if (carryOverflowItems) {
            String key = loseCargoOnDestroy
                ? "stat.detuned-string-cargo-carried-loss"
                : "stat.detuned-string-cargo-carried";
            stats.add(DetunedStats.mobileCargo, Core.bundle.get(key, loseCargoOnDestroy ? "Carried (lost on death)" : "Carried"));
        }
    }
}
