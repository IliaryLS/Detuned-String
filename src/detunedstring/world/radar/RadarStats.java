package detunedstring.world.radar;

import arc.Core;
import arc.graphics.Color;
import arc.scene.style.TextureRegionDrawable;
import arc.scene.ui.Image;
import arc.scene.ui.Label;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.layout.Table;
import arc.util.Scaling;
import arc.util.Strings;
import detunedstring.type.StealthAircraftType;
import detunedstring.world.meta.DetunedStats;
import mindustry.ctype.UnlockableContent;
import mindustry.graphics.Pal;
import mindustry.maps.Map;
import mindustry.type.UnitType;
import mindustry.ui.Styles;
import mindustry.world.Block;
import mindustry.world.meta.StatValues;

import static mindustry.Vars.*;

/** Radar entries for both ends of a contact. Never consult live enemy units or buildings. */
public final class RadarStats {
    private RadarStats() {}

    public static void add(UnlockableContent page) {
        float power = AirRadar.strength(page);
        if (power >= 0f) {
            page.stats.add(DetunedStats.radarStrength, power);
            if (power > 0f) page.stats.add(DetunedStats.targetRange, t -> ranges(t, page, false));
        }
        if (page instanceof StealthAircraftType) {
            page.stats.add(DetunedStats.detectionRange, t -> ranges(t, page, true));
        }
    }

    // v160.8 rebuilds Stats on every show. Other mods' and vanilla types have no setStats hook.
    // Use a separate column layout so long radar rows never stretch the preceding stat.
    public static void install() {
        var dialog = ui.content;
        dialog.shown(() -> {
            ScrollPane pane = dialog.cont.find(e -> e instanceof ScrollPane);
            if (pane == null || !(pane.getWidget() instanceof Table root) || root.getChildren().isEmpty()
                || !(root.getChildren().first() instanceof Table title)) return;
            Image icon = title.find(e -> e instanceof Image);
            Label name = title.find(e -> e instanceof Label);
            if (icon == null || name == null || !(icon.getDrawable() instanceof TextureRegionDrawable image)) return;
            var region = image.getRegion();
            String label = Strings.stripColors(name.getText()).split("\\n", 2)[0];
            UnlockableContent page = content.units().find(u -> u.uiIcon == region && Strings.stripColors(u.localizedName).equals(label));
            if (page == null) page = content.blocks().find(b -> b.uiIcon == region && Strings.stripColors(b.localizedName).equals(label));
            if (page == null || page instanceof StealthAircraftType || AirRadar.strength(page) < 0f
                || page.stats.toMap().containsKey(DetunedStats.radar)) return;

            Table last = null;
            for (var child : root.getChildren()) {
                if (child instanceof Table row && row != title) last = row;
            }
            if (last == null) return;
            add(page);
            var fields = page.stats.toMap().get(DetunedStats.radar);
            var section = new Table();
            root.getCell(last).setElement(section).padLeft(0f);
            section.add(last).fillX().padLeft(10f).row();
            section.add(DetunedStats.radar.localized()).color(Pal.accent).left().padTop(4f).row();
            for (var field : fields) {
                section.table(line -> {
                    line.left();
                    line.add("[lightgray]" + field.key.localized() + ":[] ").left().top();
                    for (var value : field.value) value.display(line);
                }).growX().padLeft(10f).row();
            }
        });
    }

    private static void ranges(Table table, UnlockableContent page, boolean incoming) {
        table.row();
        table.table(rows -> {
            rows.left();
            rows.name = incoming ? "detuned-string-observers" : "detuned-string-targets";
            rebuild(rows, page, incoming);
            Map[] previous = {state.isGame() ? state.map : null};
            rows.update(() -> {
                Map current = state.isGame() ? state.map : null;
                if (previous[0] != current) {
                    previous[0] = current;
                    rebuild(rows, page, incoming);
                }
            });
        }).growX().colspan(table.getColumns());
        table.row();
    }

    private static void rebuild(Table rows, UnlockableContent page, boolean incoming) {
        rows.clearChildren();
        if (!state.isGame()) {
            rows.add("@stat.showinmap");
            return;
        }
        var available = new RadarAvailability();
        if (incoming) {
            var target = (StealthAircraftType)page;
            var planes = content.units().select(u -> available.contains(u) && AirRadar.strength(u) > 0f);
            planes.sort(u -> -AirRadar.strength(u));
            for (UnitType plane : planes) {
                row(rows, page, plane, AirRadar.strength(plane), AirRadar.range(plane, target), true);
            }
            for (Block block : content.blocks()) {
                if (available.contains(block) && AirRadar.strength(block) > 0f) {
                    row(rows, page, block, AirRadar.strength(block), AirRadar.range(block, target), true);
                }
            }
        } else {
            for (UnitType type : content.units()) {
                if (type instanceof StealthAircraftType target && available.contains(target)) {
                    row(rows, page, target, target.stealthStrength, AirRadar.range(page, target), false);
                }
            }
        }
        if (rows.getChildren().isEmpty()) rows.add("@none.inmap");
    }

    private static void row(Table rows, UnlockableContent page, UnlockableContent other, float strength, float range, boolean incoming) {
        if (range <= 0f) return;
        rows.table(Styles.grayPanel, row -> {
            row.name = other.name;
            var icon = row.image(other.uiIcon).size(40f).scaling(Scaling.fit).pad(10f);
            if (other != page) StatValues.withTooltip(icon.get(), other, false);
            row.table(info -> {
                info.add(other.localizedName).left().row();
                String key = incoming ? "radar.detuned-string-strength" : "radar.detuned-string-stealth";
                info.add(Core.bundle.format(key, Strings.autoFixed(strength, 2))).color(Color.lightGray).left();
            }).left();
            row.add(Core.bundle.format("radar.detuned-string-range", Strings.autoFixed(range, 2)))
                .expandX().right().pad(10f).padRight(15f);
        }).growX().pad(5f).row();
    }
}
