package detunedstring.ui;

import arc.Core;
import arc.scene.ui.layout.Scl;
import detunedstring.world.planet.TidalEphemeris;
import mindustry.gen.Icon;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.ui.dialogs.PlanetDialog;

/** Keep PlanetDialog's launch callback, camera zoom and sector selection across a mode change. */
final class ClockOptions {
    private static final String key = "detuned-string.clock.";

    static void show(PlanetDialog map, Runnable refresh) {
        var choices = new BaseDialog(Core.bundle.get(key + "title"));
        choices.name = "chorda-clock-options";
        float width = Math.min(440f, Core.graphics.getWidth() / Scl.scl() - 64f);
        choices.cont.pane(rows -> {
            rows.defaults().width(width).pad(4f);
            for (boolean realTime : new boolean[]{false, true}) {
                String mode = realTime ? "astronomical" : "campaign";
                boolean current = TidalEphemeris.astronomical() == realTime;
                String title = Core.bundle.get(key + mode);
                var button = rows.button(current ? title + "  [accent]" + Core.bundle.get(key + "active") : title,
                    () -> confirm(map, choices, realTime, title, refresh)).height(46f).get();
                button.name = "chorda-clock-" + mode;
                button.setDisabled(current);
                rows.row();
                rows.add(Core.bundle.get(key + mode + ".info")).color(mindustry.graphics.Pal.lightishGray)
                    .wrap().left().padBottom(14f).row();
            }
        }).scrollX(false);
        choices.addCloseButton();
        choices.show();
    }

    private static void confirm(PlanetDialog map, BaseDialog choices, boolean realTime, String title, Runnable refresh) {
        var confirmation = new BaseDialog(Core.bundle.format(key + "switch", title));
        confirmation.cont.add(Core.bundle.get(key + "warning")).wrap()
            .width(Math.min(410f, Core.graphics.getWidth() / Scl.scl() - 64f));
        confirmation.buttons.defaults().height(52f).minWidth(126f).pad(4f);
        confirmation.buttons.button("@cancel", Icon.cancel, confirmation::hide).get().name = "chorda-clock-cancel";
        confirmation.buttons.button(Core.bundle.get(key + "reload"), Icon.ok, () -> {
            confirmation.hide();
            if (!map.isShown() || map.launching || !TidalEphemeris.switchClock(realTime)) return;
            choices.hide();
            // Reposition the observer against the new orbit instead of playing a stale transit.
            map.state.otherCamPos = null;
            map.state.otherCamAlpha = 0f;
            map.hovered = null;
            if (map.selected != null) {
                map.lookAt(map.selected);
                map.selectSector(map.selected);
            }
            map.invalidateHierarchy();
            refresh.run();
            ChordaAchievement.clockSwitched(realTime);
        }).get().name = "chorda-clock-apply";
        confirmation.closeOnBack();
        confirmation.show();
    }

    private ClockOptions() {}
}
