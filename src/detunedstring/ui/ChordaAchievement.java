package detunedstring.ui;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.scene.ui.Label;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.util.Align;
import detunedstring.content.DetunedPlanets;
import detunedstring.world.planet.TidalEphemeris;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.PlanetDialog;

/** Profile-wide, cosmetic achievements. Names are stable storage IDs independent of translation. */
enum ChordaAchievement {
    times(false),
    forecast(true),
    yesterday(true);

    private static final String prefix = "detuned-string.achievement.";
    private static final ClockAdjustment adjustment = new ClockAdjustment();
    private static int revision;
    private final boolean hidden;
    private final String key = prefix + name();

    ChordaAchievement(boolean hidden) {
        this.hidden = hidden;
    }

    static void watchClock() {
        // Trigger.update also runs in a paused star map and while switching desktop windows.
        Events.run(EventType.Trigger.update, () -> {
            if (!yesterday.unlocked()) sampleClock(System.currentTimeMillis(), System.nanoTime());
        });
        Events.on(EventType.WorldLoadEvent.class, e -> adjustment.reset());
    }

    static void clockSwitched(boolean realTime) {
        adjustment.reset();
        if (realTime) {
            sampleClock(System.currentTimeMillis(), System.nanoTime());
            times.unlock();
        }
    }

    static void sampleClock(long wallMillis, long monotonicNanos) {
        boolean enabled = !Vars.net.client() && TidalEphemeris.astronomical();
        if (!adjustment.sample(enabled, wallMillis, monotonicNanos)) return;
        // The first jump gives the clue. The call requires a subsequent clock adjustment.
        if (!forecast.unlocked()) forecast.unlock();
        else if (!yesterday.unlocked() && ClockAdjustment.atTower(wallMillis)) YesterdayCall.queue();
    }

    boolean unlocked() {
        return Core.settings.getBool(key);
    }

    void unlock() {
        if (unlocked()) return;
        Core.settings.put(key, true);
        revision++;
        if (this != yesterday) Vars.ui.showInfoToast(Core.bundle.format(prefix + "unlocked", Core.bundle.get(key)), 4f);
    }

    static void addList(PlanetDialog map, Table menu) {
        // Extend the left column before its reserved space for the native Back button.
        var spacer = menu.getCells().peek();
        if (spacer.get() == null) spacer.height(0f);
        menu.row();
        menu.collapser(panel -> {
            var header = panel.button(b -> {
                b.image(Icon.starSmall).size(20f);
                b.add("").name("chorda-achievement-total").growX().labelAlign(Align.center);
                b.image(Icon.upOpenSmall).size(16f).update(i ->
                    i.setDrawable(b.isChecked() ? Icon.downOpenSmall : Icon.upOpenSmall));
            }, () -> {}).name("chorda-achievements").size(208f, 40f).padTop(6f).get();
            panel.row();
            header.setChecked(map.getHeight() < Scl.scl(570f));
            var rows = new Table(Styles.black6);
            // Leave room for the last wrapped line when the parent collapser clips its rows.
            rows.margin(8f).marginBottom(20f);
            panel.collapser(rows, false, () -> !header.isChecked()).width(208f).row();
            rebuild(rows, header.find("chorda-achievement-total"));
            CommunicationLog.addButton(map, panel);
        }, false, () -> map.state.planet == DetunedPlanets.chorda && !map.launching).row();
        menu.add().height(64f);
    }

    private static void rebuild(Table rows, Label total) {
        int drawn = revision;
        rows.clearChildren();
        int done = 0, visible = 0;
        for (var entry : values()) {
            boolean earned = entry.unlocked();
            if (!earned && entry.hidden) continue;
            visible++;
            if (earned) done++;
            rows.table(row -> {
                row.image(earned ? Icon.starSmall : Icon.lockSmall).size(18f)
                    .color(earned ? Pal.accent : Color.gray).padRight(6f);
                row.add(Core.bundle.get(entry.key)).color(earned ? Pal.accent : Color.white)
                    .width(168f).wrap().left().row();
                row.add(Core.bundle.get(entry.key + ".info")).colspan(2).width(192f).padTop(3f)
                    .fontScale(.86f).color(Color.lightGray).wrap().left();
            }).name("chorda-achievement-" + entry.name()).padTop(visible == 1 ? 0f : 10f).row();
        }
        total.setText(Core.bundle.format(prefix + "title", done, visible));
        total.setFontScale(1f);
        float available = Scl.scl(150f);
        if (total.getPrefWidth() > available) total.setFontScale(available / total.getPrefWidth());
        total.update(() -> {
            if (drawn != revision) rebuild(rows, total);
        });
    }
}
