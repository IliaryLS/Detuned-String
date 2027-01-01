package detunedstring.world.blocks.heat;

import arc.Core;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.world.heat.HeatProduction;
import detunedstring.world.meta.DetunedStats;
import mindustry.gen.Building;
import mindustry.graphics.Pal;
import mindustry.type.Liquid;
import mindustry.ui.Bar;
import mindustry.world.blocks.production.AttributeCrafter;
import mindustry.world.meta.StatUnit;

/** A single powered bore precedes the ordinary steam-to-slag recipe. */
public class MantleDrill extends AttributeCrafter {
    public float drillingTimeMultiplier = 3.5f;

    public MantleDrill(String name) {
        super(name);
        buildType = MantleDrillBuild::new;
    }

    public float drillingTime() {
        // The native build time is in ticks for one builder at standard speed.
        return buildTime * drillingTimeMultiplier;
    }

    @Override
    public void setStats() {
        super.setStats();
        stats.add(DetunedStats.mantleDrillTime, drillingTime() / 60f, StatUnit.seconds);
    }

    @Override
    public void setBars() {
        super.setBars();
        addBar("efficiency", (MantleDrillBuild b) -> new Bar(
            () -> b.drilling()
                ? Core.bundle.format("bar.detuned-string-mantle-drilling", (int)(b.progress() * 100f))
                : Core.bundle.format("bar.efficiency", (int)(b.efficiencyMultiplier() * 100f)),
            () -> Pal.lightOrange, () -> b.drilling() ? b.progress() : b.efficiencyMultiplier()));
    }

    public class MantleDrillBuild extends HeatProduction.CrafterBuild {
        private float drilledTicks;

        public MantleDrillBuild() {
            super(MantleDrill.this);
        }

        private boolean drilling() {
            return drilledTicks < drillingTime();
        }

        @Override
        public float progress() {
            return drilling() ? drilledTicks / drillingTime() : super.progress();
        }

        @Override
        public boolean acceptLiquid(Building source, Liquid liquid) {
            return !drilling() && super.acceptLiquid(source, liquid);
        }

        @Override
        public void displayConsumption(Table table) {
            table.collapser(t -> super.displayConsumption(t), false, () -> !drilling());
        }

        @Override
        public boolean shouldConsume() {
            return drilling() ? enabled : super.shouldConsume();
        }

        @Override
        public void updateConsumption() {
            if (!drilling()) {
                super.updateConsumption();
                return;
            }
            // The normal consumer pass would withhold power until steam arrived.
            shouldConsumePower = enabled;
            efficiency = optionalEfficiency = potentialEfficiency =
                !enabled ? 0f : cheating() ? 1f : Mathf.clamp(power.status);
        }

        @Override
        public void updateTile() {
            if (!drilling()) {
                super.updateTile();
                return;
            }
            drilledTicks = Math.min(drillingTime(), drilledTicks + edelta());
            warmup = Mathf.approachDelta(warmup, efficiency, warmupSpeed);
            totalProgress += warmup * Time.delta;
        }

        @Override
        public byte version() {
            return 1;
        }

        @Override
        public void write(Writes write) {
            super.write(write);
            write.f(drilling() ? drilledTicks / drillingTime() : 1f);
        }

        @Override
        public void read(Reads read, byte revision) {
            super.read(read, revision);
            // Revision 0 paid the entire 4.5x cost during construction.
            float fraction = revision == 0 ? 1f : read.f();
            drilledTicks = Float.isFinite(fraction) ? Mathf.clamp(fraction) * drillingTime() : 0f;
        }
    }
}
