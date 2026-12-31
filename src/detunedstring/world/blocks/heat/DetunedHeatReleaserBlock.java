package detunedstring.world.blocks.heat;

import arc.Core;
import arc.math.Mathf;
import arc.scene.ui.Label;
import arc.scene.ui.Slider;
import arc.scene.ui.layout.Table;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.world.heat.OverheatSystem;
import detunedstring.world.meta.DetunedStats;
import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.logic.LAccess;
import mindustry.logic.LExecutor;
import mindustry.logic.LReadable;
import mindustry.logic.LVar;
import mindustry.logic.LWritable;
import mindustry.ui.Styles;
import mindustry.world.blocks.heat.HeatConductor;
import mindustry.world.blocks.heat.HeatProducer;

/**
 * Logic- and UI-configurable heat output point.
 * Defaults to Auto mode ({@link #AUTO_MODE} = -1), which automatically matches
 * the exact heat required for the facing consumer (or downstream through up to
 * 4 heat conductor hops) to reach full efficiency without overheating.
 */
public class DetunedHeatReleaserBlock extends HeatProducer {
    public static final float AUTO_MODE = -1f;
    private static final int MAX_CONDUCTOR_HOPS = 4;

    public DetunedHeatReleaserBlock(String name) {
        super(name);
        configurable = true;
        saveConfig = true;

        config(Float.class, (DetunedHeatReleaserBuild b, Float v) -> b.setConfiguredHeat(v == null ? AUTO_MODE : v));
        config(Integer.class, (DetunedHeatReleaserBuild b, Integer v) -> b.setConfiguredHeat(v == null ? AUTO_MODE : v.floatValue()));
        configClear((DetunedHeatReleaserBuild b) -> b.setConfiguredHeat(AUTO_MODE));
    }

    @Override
    public void setStats() {
        super.setStats();
        stats.add(DetunedStats.heatMode, Core.bundle.get("stat.detuned-string-heat-mode-value", "Auto / Manual"));
        stats.add(DetunedStats.logicPorts, Core.bundle.get("stat.detuned-string-heat-logic-ports", "control config | R:0..3 | W:0 (<0 Auto)"));
    }

    public class DetunedHeatReleaserBuild extends HeatProducerBuild implements LReadable, LWritable {
        public float configuredHeat = AUTO_MODE;

        public void setConfiguredHeat(float value) {
            if (Float.isNaN(value) || value < 0f) {
                configuredHeat = AUTO_MODE;
            } else {
                configuredHeat = Mathf.clamp(value, 0f, heatOutput);
            }
        }

        public float resolveTargetHeat() {
            if (configuredHeat >= 0f) {
                return Mathf.clamp(configuredHeat, 0f, heatOutput);
            }

            Building target = front();
            if (target == null || target.team != team) return 0f;

            // Traverse through up to MAX_CONDUCTOR_HOPS heat conductors to locate the consumer.
            int[] visited = new int[MAX_CONDUCTOR_HOPS + 1];
            int visitedCount = 0;
            for (int hop = 0; hop < MAX_CONDUCTOR_HOPS && target instanceof HeatConductor.HeatConductorBuild; hop++) {
                visited[visitedCount++] = target.id;
                Building next = target.front();
                if (next == null || next.team != team) return 0f;
                for (int i = 0; i < visitedCount; i++) {
                    if (visited[i] == next.id) return 0f;
                }
                target = next;
            }

            if (target == null || target.team != team || target instanceof HeatConductor.HeatConductorBuild) {
                return 0f;
            }

            float full = OverheatSystem.computeFullEfficiencyHeat(target);
            return Mathf.clamp(full, 0f, heatOutput);
        }

        @Override
        public boolean shouldConsume() {
            return enabled && resolveTargetHeat() > 0.001f;
        }

        @Override
        public void updateTile() {
            // Preserve previous heat so HeatProducerBuild.updateTile() does not spike toward heatOutput.
            float prevHeat = heat;
            super.updateTile();
            float target = resolveTargetHeat();
            heat = Mathf.approachDelta(prevHeat, target * efficiency, warmupRate * delta());
        }

        @Override
        public float heatFrac() {
            return heatOutput > 0f ? Mathf.clamp(heat / heatOutput) : 0f;
        }

        @Override
        public Object config() {
            return configuredHeat;
        }

        @Override
        public void control(LAccess type, double p1, double p2, double p3, double p4) {
            if (type == LAccess.config) {
                setConfiguredHeat((float) p1);
                return;
            }
            super.control(type, p1, p2, p3, p4);
        }

        @Override
        public void control(LAccess type, Object p1, double p2, double p3, double p4) {
            if (type == LAccess.config) {
                if (p1 == null) {
                    setConfiguredHeat(AUTO_MODE);
                } else if (p1 instanceof Number n) {
                    setConfiguredHeat(n.floatValue());
                }
                return;
            }
            super.control(type, p1, p2, p3, p4);
        }

        @Override
        public double sense(LAccess sensor) {
            return switch (sensor) {
                case heat -> heat;
                case config -> configuredHeat;
                default -> super.sense(sensor);
            };
        }

        @Override
        public boolean readable(LExecutor exec) {
            return isValid() && (exec.team == team || exec.privileged);
        }

        @Override
        public void read(LVar position, LVar output) {
            int addr = position.numi();
            switch (addr) {
                case 0 -> output.setnum(heat);
                case 1 -> output.setnum(configuredHeat);
                case 2 -> output.setnum(resolveTargetHeat());
                case 3 -> output.setnum(heatOutput);
                default -> output.setnum(0);
            }
        }

        @Override
        public boolean writable(LExecutor exec) {
            return isValid() && (exec.team == team || exec.privileged);
        }

        @Override
        public void write(LVar position, LVar value) {
            if (Vars.net != null && Vars.net.client()) return;
            if (position.numi() == 0) {
                setConfiguredHeat((float) value.num());
            }
        }

        @Override
        public void buildConfiguration(Table table) {
            table.background(Styles.black6);
            table.margin(6f);

            Label statusLabel = new Label("");
            Runnable refreshLabel = () -> {
                float target = resolveTargetHeat();
                if (configuredHeat < 0f) {
                    statusLabel.setText(Core.bundle.format("ui.detuned-string-heat-auto", Math.round(target * 10f) / 10f));
                } else {
                    statusLabel.setText(Core.bundle.format("ui.detuned-string-heat-manual", Math.round(configuredHeat * 10f) / 10f));
                }
            };
            statusLabel.update(refreshLabel);
            refreshLabel.run();

            table.add(statusLabel).colspan(5).center().padBottom(4f).row();

            Slider slider = new Slider(0f, heatOutput, 1f, false);
            slider.setValue(configuredHeat >= 0f ? configuredHeat : resolveTargetHeat());
            slider.moved(val -> configure(val));
            table.add(slider).colspan(5).width(190f).padBottom(4f).row();

            table.button("-10", Styles.defaultt, () -> {
                float base = configuredHeat >= 0f ? configuredHeat : resolveTargetHeat();
                float next = Mathf.clamp(base - 10f, 0f, heatOutput);
                slider.setValue(next);
                configure(next);
            }).size(40f, 32f).pad(2f);

            table.button("-1", Styles.defaultt, () -> {
                float base = configuredHeat >= 0f ? configuredHeat : resolveTargetHeat();
                float next = Mathf.clamp(base - 1f, 0f, heatOutput);
                slider.setValue(next);
                configure(next);
            }).size(36f, 32f).pad(2f);

            table.button(Core.bundle.get("ui.detuned-string-heat-auto-btn", "Auto"), Styles.flatTogglet, () -> {
                configure(AUTO_MODE);
                slider.setValue(resolveTargetHeat());
            }).checked(b -> configuredHeat < 0f).size(50f, 32f).pad(2f);

            table.button("+1", Styles.defaultt, () -> {
                float base = configuredHeat >= 0f ? configuredHeat : resolveTargetHeat();
                float next = Mathf.clamp(base + 1f, 0f, heatOutput);
                slider.setValue(next);
                configure(next);
            }).size(36f, 32f).pad(2f);

            table.button("+10", Styles.defaultt, () -> {
                float base = configuredHeat >= 0f ? configuredHeat : resolveTargetHeat();
                float next = Mathf.clamp(base + 10f, 0f, heatOutput);
                slider.setValue(next);
                configure(next);
            }).size(40f, 32f).pad(2f);
        }

        @Override
        public byte version() {
            return 1;
        }

        @Override
        public void write(Writes write) {
            super.write(write);
            write.f(configuredHeat);
        }

        @Override
        public void read(Reads read, byte revision) {
            super.read(read, revision);
            if (revision >= 1) {
                configuredHeat = read.f();
            } else {
                configuredHeat = AUTO_MODE;
            }
        }
    }
}
