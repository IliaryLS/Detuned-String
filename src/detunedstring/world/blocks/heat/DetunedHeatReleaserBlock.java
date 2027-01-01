package detunedstring.world.blocks.heat;

import arc.Core;
import arc.math.Mathf;
import arc.graphics.Color;
import arc.input.KeyCode;
import arc.scene.ui.TextField;
import arc.util.Align;
import arc.util.Strings;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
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
 * 4 heat conductor hops) to reach its safe operating point.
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
            table.table(Styles.grayPanelDark, panel -> {
                panel.margin(8f);
                panel.defaults().width(304f);
                panel.table(header -> {
                    header.add(Core.bundle.get("ui.detuned-string-heat-current")).color(Color.lightGray);
                    header.label(() -> Strings.autoFixed(heat, 2)).growX().padLeft(8f).color(Pal.accent);
                    header.add(Core.bundle.get("ui.detuned-string-heat-target")).color(Color.lightGray);
                    header.label(() -> Strings.autoFixed(resolveTargetHeat(), 3)).padLeft(8f).color(Pal.accent);
                }).pad(3f, 3f, 10f, 3f).row();
                panel.table(modes -> {
                    modes.button(Core.bundle.get("ui.detuned-string-heat-auto-btn"), Styles.flatTogglet, () -> {
                        if (configuredHeat >= 0) configure(AUTO_MODE);
                    }).name("heat-auto").checked(b -> configuredHeat < 0f).size(150f, 42f).padRight(4f);
                    modes.button(Core.bundle.get("ui.detuned-string-heat-manual-btn"), Styles.flatTogglet, () -> {
                        if (configuredHeat < 0) configure(resolveTargetHeat());
                    }).name("heat-manual").checked(b -> configuredHeat >= 0f).size(150f, 42f);
                }).row();

                Table controls = new Table();
                panel.add(controls).padTop(6f);
                // Follow the authoritative value, including logic writes and changes from other players.
                controls.update(new Runnable() {
                    Boolean manual;
                    @Override public void run() {
                        if (manual != null && manual == (configuredHeat >= 0)) return;
                        manual = configuredHeat >= 0;
                        controls.clearChildren();
                        if (manual) {
                            manualControls(controls);
                        } else {
                            controls.labelWrap(() -> Core.bundle.get(resolveTargetHeat() > 0f
                                ? "ui.detuned-string-heat-follow" : "ui.detuned-string-heat-idle"))
                                .color(Color.lightGray).width(294f).pad(5f).get().setAlignment(Align.center);
                        }
                        table.pack();
                    }
                });
            });
        }

        private boolean validNumber(String text) {
            if (text.isEmpty()) return false;
            try {
                float value = Float.parseFloat(text);
                return Float.isFinite(value) && value >= 0f && value <= heatOutput;
            } catch (NumberFormatException ignored) {
                return false;
            }
        }

        private void manualControls(Table controls) {
            TextField field = new TextField();
            field.setAlignment(Align.center);
            field.setMaxLength(12);
            field.setFilter((f, c) -> c >= '0' && c <= '9' || c == '.');
            field.setValidator(this::validNumber);
            Slider slider = new Slider(0f, heatOutput, 0.1f, false);
            slider.moved(value -> configure(Math.round(value * 10f) / 10f));
            slider.update(new Runnable() {
                float seen = Float.NaN;
                @Override public void run() {
                    if (configuredHeat < 0f || slider.isDragging()) return;
                    slider.setValue(configuredHeat, false);
                    if (seen != configuredHeat && !field.hasKeyboard()) {
                        seen = configuredHeat;
                        field.setText(heatNumber(seen));
                    }
                }
            });
            Runnable commit = () -> {
                if (!field.isValid()) return;
                float value = Float.parseFloat(field.getText());
                configure(value);
                field.setText(heatNumber(value));
                Core.scene.setKeyboardFocus(null);
            };
            field.keyDown(KeyCode.enter, commit);
            controls.table(row -> {
                row.add(field).name("heat-input").growX().height(42f);
                row.button(Icon.ok, Styles.grayi, 20f, commit).name("heat-apply")
                    .disabled(b -> !field.isValid()).size(46f, 42f).padLeft(4f);
            }).growX().row();
            controls.add(slider).name("heat-slider").growX().height(36f).row();
            controls.table(steps -> {
                for (int step : new int[]{-10, -1, 1, 10}) {
                    steps.button((step > 0 ? "+" : "") + step, Styles.grayt, () -> {
                        float value = Mathf.clamp(configuredHeat + step, 0f, heatOutput);
                        configure(value);
                        field.setText(heatNumber(value));
                    }).name("heat-step-" + step).size(72f, 38f).pad(2f);
                }
            }).row();
            controls.add(Core.bundle.format("ui.detuned-string-heat-range", heatNumber(heatOutput)))
                .update(l -> l.setColor(field.isValid() ? Color.lightGray : Pal.remove)).padTop(5f);
        }

        private String heatNumber(float value) {
            return value == (int)value ? Integer.toString((int)value) : Float.toString(value);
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
