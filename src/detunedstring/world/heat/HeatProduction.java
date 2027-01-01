package detunedstring.world.heat;

import detunedstring.DetunedStringMod;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.world.Block;
import mindustry.world.blocks.power.ThermalGenerator;
import mindustry.world.blocks.production.AttributeCrafter;
import mindustry.world.meta.Attribute;

/** Apply the block's production floor after terrain, base efficiency and signed weather heat. */
public final class HeatProduction {
    private HeatProduction() {}

    public static float minimum(Block block) {
        float value = block.attributes.get(OverheatSystem.minProductionMultiplier);
        return Float.isFinite(value) ? Math.max(0f, value) : 0f;
    }

    public static void install() {
        if (Blocks.thermalGenerator instanceof ThermalGenerator generator && generator.attribute == Attribute.heat
            && generator.buildType.get().getClass() == ThermalGenerator.ThermalGeneratorBuild.class) {
            generator.buildType = () -> generator.new ThermalGeneratorBuild() {
                @Override
                public void updateTile() {
                    super.updateTile();
                    productionEfficiency = Math.max(minimum(generator), productionEfficiency);
                }

                @Override
                public float getPowerProduction() {
                    // An older save can contain a negative rate before the first update.
                    return Math.max(0f, super.getPowerProduction());
                }
            };
        }

        protect(Blocks.siliconCrucible);
        protect(Vars.content.block(DetunedStringMod.name("mantle-drill")));
    }

    private static void protect(Block block) {
        if (!(block instanceof AttributeCrafter crafter) || crafter.attribute != Attribute.heat
            || crafter.buildType.get().getClass() != AttributeCrafter.AttributeCrafterBuild.class) return;

        crafter.buildType = () -> crafter.new AttributeCrafterBuild() {
            @Override
            public float efficiencyMultiplier() {
                return Math.max(minimum(crafter), super.efficiencyMultiplier());
            }

            @Override
            public float outputMultiplier() {
                return Math.max(minimum(crafter), super.outputMultiplier());
            }

            @Override
            public boolean shouldConsume() {
                // Without this gate a stopped crafter can still request power or consume liquid.
                return efficiencyMultiplier() > 0f && (crafter.outputScale <= 0f || outputMultiplier() > 0f)
                    && super.shouldConsume();
            }
        };
    }
}
