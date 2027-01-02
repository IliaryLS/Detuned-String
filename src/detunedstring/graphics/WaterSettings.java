package detunedstring.graphics;

import arc.Core;
import arc.math.Mathf;
import arc.scene.ui.Slider;
import arc.scene.ui.layout.Collapser;
import arc.scene.ui.layout.Scl;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.SettingsMenuDialog.SettingsTable;
import mindustry.ui.dialogs.SettingsMenuDialog.SettingsTable.CheckSetting;
import mindustry.ui.dialogs.SettingsMenuDialog.SettingsTable.Setting;
import mindustry.ui.dialogs.SettingsMenuDialog.SettingsTable.SliderSetting;

/** Presets edit the same values as the native sliders. No saved preset can go stale. */
final class WaterSettings {
    static final String waterReflections = "detuned-string-reflections";
    static final String iceReflections = "detuned-string-ice-reflections";
    static final String iceRefraction = "detuned-string-ice-refraction";
    static final String airCompat = "detuned-string-air-reflection-compat";
    static final String bulletReflections = "detuned-string-bullet-reflections";
    static final String bankLength = "detuned-string-building-reflection-length";
    static final int defaultBankLength = 65;

    private static final String prefix = "detuned-string-water-";
    private static final String master = prefix + "enabled";
    private static final String[] names = {"off", "light", "balanced", "fine", "custom"};
    private static final String[] keys = {prefix + "hull", prefix + "spread", prefix + "dispersion", prefix + "foam",
        prefix + "turbulence", prefix + "lighting", prefix + "rain", prefix + "wind",
        prefix + "ocean", prefix + "breakers", prefix + "spray"};
    private static final int[][] presets = {
        {75, 0, 0, 60, 0, 70, 60, 60, 0, 65, 40},
        {100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100},
        {115, 125, 125, 115, 120, 115, 115, 115, 125, 120, 115}
    };

    static boolean enabled() { return Core.settings.getBool(master, true); }
    static float hull() { return factor(0); }
    static float spread() { return factor(1); }
    static float dispersion() { return factor(2); }
    static float foam() { return factor(3); }
    static float turbulence() { return factor(4); }
    static float lighting() { return factor(5); }
    static float rain() { return factor(6); }
    static float wind() { return factor(7); }
    // Keep ambient swell subtle relative to ship wakes, including in reflections.
    static float ocean() { return factor(8) * 0.20f; }
    static float breakers() { return factor(9); }
    static float spray() { return factor(10); }

    private static float factor(int index) {
        return Mathf.clamp(Core.settings.getInt(keys[index], 100), 0, 150) / 100f;
    }

    private final Slider[] sliders = new Slider[keys.length];
    private SettingsTable details, reflections;
    private Collapser fold, reflectionFold;
    private int current;

    static void add(SettingsTable table) {
        WaterSettings panel = new WaterSettings();
        Core.settings.defaults(master, true);
        table.getSettings().add(new Setting(master) {
            @Override public void add(SettingsTable parent) {
                panel.header(parent, title);
            }
        });
        // Register every key with the outer table for Reset to Defaults.
        // Only the widgets live inside the collapsible sections.
        for (int i = 0; i < keys.length; i++) {
            int index = i;
            Core.settings.defaults(keys[i], 100);
            table.getSettings().add(new SliderSetting(keys[i], 100, 0, 150, 5,
                value -> value + "%", value -> panel.detect()) {
                @Override public void add(SettingsTable parent) {
                    super.add(panel.details);
                    Slider slider = panel.details.find(e -> e instanceof Slider && e.name == null);
                    slider.name = name;
                    panel.sliders[index] = slider;
                }
            });
        }
        panel.reflectionCheck(table, waterReflections, true);
        panel.reflectionCheck(table, iceReflections, true);
        panel.reflectionCheck(table, iceRefraction, false);
        panel.reflectionCheck(table, airCompat, true);
        panel.reflectionCheck(table, bulletReflections, true);
        panel.reflectionCheck(table, WaterLight.setting, false);
        Core.settings.defaults(bankLength, defaultBankLength);
        table.getSettings().add(new SliderSetting(bankLength, defaultBankLength, 0, 100, 5, value -> value + "%", null) {
            @Override public void add(SettingsTable parent) {
                super.add(panel.reflections);
                panel.reflections.find(e -> e instanceof Slider).name = name;
            }
        });
        table.rebuild();
    }

    private void reflectionCheck(SettingsTable table, String key, boolean def) {
        Core.settings.defaults(key, def);
        table.getSettings().add(new CheckSetting(key, def, null) {
            @Override public void add(SettingsTable parent) {
                super.add(reflections);
                reflections.getChildren().peek().name = name;
            }
        });
    }

    private void detect() {
        current = 0;
        if (!enabled()) return;
        outer: for (int p = 0; p < presets.length; p++) {
            for (int i = 0; i < keys.length; i++) {
                if (Core.settings.getInt(keys[i], 100) != presets[p][i]) continue outer;
            }
            current = p + 1;
            return;
        }
        current = names.length - 1;
    }

    private void select(int mode) {
        Core.settings.put(master, mode != 0);
        if (mode == 0) {
            fold.setCollapsed(true, false);
            reflectionFold.setCollapsed(true, false);
        } else {
            for (int i = 0; i < keys.length; i++) sliders[i].setValue(presets[mode - 1][i]);
        }
        detect();
    }

    private static String text(String key) {
        return Core.bundle.get("ui." + prefix + key);
    }

    private void header(SettingsTable table, String title) {
        details = new SettingsTable();
        reflections = new SettingsTable();
        float width = Math.min(500f, Core.graphics.getWidth() / 1.2f / Scl.scl(1f));
        table.table(t -> {
            t.add(title).left().growX();
            t.label(() -> text(names[current])).color(Pal.accent).name(prefix + "mode").right();
        }).width(width).padBottom(6f).row();
        table.table(t -> {
            for (int p = 0; p <= presets.length; p++) {
                int mode = p;
                if (mode == 2 && width < 430f) t.row();
                t.button(text(names[mode]), Styles.togglet, () -> select(mode))
                    .name(prefix + names[mode]).checked(b -> current == mode)
                    .uniformX().growX().height(46f).pad(1f);
            }
        }).width(width).row();
        table.table(t -> {
            t.image(Icon.warningSmall).color(Pal.lightOrange).padRight(6f);
            t.add(text("warning")).color(Pal.lightOrange).name(prefix + "warning").growX().wrap().left();
        }).width(width).padTop(5f).padBottom(5f).row();
        fold = section(table, details, width, "details", "sliders");
        reflectionFold = section(table, reflections, width, "reflections", "reflection-controls");
    }

    private static Collapser section(SettingsTable table, SettingsTable content, float width, String button, String name) {
        Collapser section = new Collapser(content, true);
        table.button(text(button), Styles.flatt, () -> section.toggle(false))
            .name(prefix + button).disabled(b -> !enabled()).width(width).height(44f).get()
            .image(Icon.downOpenSmall).padLeft(6f)
            .update(image -> image.setDrawable(section.isCollapsed() ? Icon.downOpenSmall : Icon.upOpenSmall));
        table.row();
        table.add(section).name(prefix + name).width(width).row();
        return section;
    }
}
