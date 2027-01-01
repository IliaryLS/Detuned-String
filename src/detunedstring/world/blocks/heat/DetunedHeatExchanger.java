package detunedstring.world.blocks.heat;

import arc.Core;
import arc.util.Strings;
import detunedstring.graphics.MeltdownFx;
import detunedstring.world.heat.OverheatSystem;
import mindustry.gen.Iconc;
import mindustry.graphics.Pal;
import mindustry.ui.Bar;
import mindustry.world.blocks.production.HeatCrafter;
import mindustry.world.meta.Stat;

/** Keep raw heat for sensors, damage and input graphics. Only conversion has diminishing returns. */
public class DetunedHeatExchanger extends HeatCrafter {
    private float meltdownHeat() {
        return OverheatSystem.meltdownHeat(this);
    }

    public DetunedHeatExchanger(String name) {
        super(name);
        maxEfficiency = Float.MAX_VALUE;
        noUpdateDisabled = false;
    }

    @Override
    public void init() {
        float meltdownHeat = meltdownHeat();
        if (!(heatRequirement > 0f && meltdownHeat >= heatRequirement && Float.isFinite(meltdownHeat)))
            throw new IllegalArgumentException("Invalid heat settings for " + name);
        super.init();
    }

    @Override
    public void setStats() {
        super.setStats();
        stats.remove(Stat.maxEfficiency);
    }

    @Override
    public void setBars() {
        super.setBars();
        addBar("heat", (ExchangerBuild b) -> new Bar(
            () -> (b.heat > meltdownHeat() ? Iconc.warning + " " : "") + Core.bundle.format("bar.heatpercent",
                Strings.autoFixed(b.heat, 1) + "/" + Strings.autoFixed(meltdownHeat(), 1),
                Math.round(b.efficiencyScale() * 100f)),
            () -> b.heat > meltdownHeat() ? Pal.remove : Pal.lightOrange,
            () -> b.heat / meltdownHeat()));
    }

    public class ExchangerBuild extends HeatCrafterBuild {
        private boolean sampled;

        public float excess() {
            return OverheatSystem.getOverheatRatio(this);
        }

        @Override
        public float efficiencyScale() {
            // The logarithmic branch starts with the same slope as the linear branch.
            float meltdownHeat = meltdownHeat();
            if (heat <= meltdownHeat) return Math.max(0f, heat) / heatRequirement;
            return (float)(meltdownHeat / heatRequirement * (1d + Math.log1p(excess())));
        }

        @Override
        public void updateConsumption() {
            // v160.8 normally samples heat after paying for this tick's water.
            heat = super.calculateHeat(sideHeat);
            sampled = true;
            super.updateConsumption();
        }

        @Override
        public float calculateHeat(float[] sides) {
            // Reuse the sample in HeatCrafterBuild.updateTile, including conductor inputs.
            return sampled && sides == sideHeat ? heat : super.calculateHeat(sides);
        }

        @Override
        public void updateEfficiencyMultiplier() {
            super.updateEfficiencyMultiplier();
            // Reserve steam capacity before ConsumeLiquid pays for this tick's water.
            float rate = scaleOutput(outputLiquid.amount) * delta();
            if (rate <= 0f) return;
            float room = Math.max(0f, liquidCapacity - liquids.get(outputLiquid.liquid)) / rate;
            efficiency = Math.min(efficiency, room);
            optionalEfficiency = Math.min(optionalEfficiency, room);
        }

        @Override
        public void updateTile() {
            super.updateTile();
            sampled = false;
            OverheatSystem.damage(this, excess());
        }

        @Override
        public void draw() {
            super.draw();
            if (heat > meltdownHeat()) MeltdownFx.draw(this, excess());
        }
    }
}
