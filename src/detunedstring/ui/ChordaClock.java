package detunedstring.ui;

import arc.Core;
import arc.math.Mathf;
import arc.scene.Element;
import arc.scene.event.Touchable;
import arc.scene.ui.Button;
import arc.scene.ui.Label;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.util.Align;
import arc.util.Strings;
import detunedstring.content.DetunedPlanets;
import detunedstring.content.DetunedSectors;
import detunedstring.world.planet.TidalEphemeris;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.type.Sector;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.PlanetDialog;

/** Only the compact face is interactive. Choices never cover the globe until opened. */
public final class ChordaClock extends Button {
    private final PlanetDialog dialog;
    private final Element menu;
    private final Label readout = new Label("", Styles.outlineLabel);
    private Sector lastSector;
    private long lastDay;
    private int lastMinute;
    private float lastSpace;

    public static void install() {
        ChordaAchievement.watchClock();
        PlanetDialog dialog = Vars.ui.planet;
        // The native dialog rebuilds its stack on every open, including accelerator launches.
        dialog.shown(() -> dialog.addChild(new ChordaClock(dialog)));
    }

    private ChordaClock(PlanetDialog dialog) {
        super(Styles.black6);
        this.dialog = dialog;
        TextButton difficulty = dialog.find(e -> e instanceof TextButton button
            && Core.bundle.get("campaign.difficulty").contentEquals(button.getText()));
        menu = difficulty == null ? null : difficulty.parent;
        if (dialog.mode == PlanetDialog.Mode.look && menu instanceof Table left) {
            ChordaAchievement.addList(dialog, left);
        }
        name = "detuned-string-chorda-clock";
        readout.touchable = Touchable.disabled;
        clicked(() -> ClockOptions.show(dialog, () -> {
            lastSector = null;
            refresh();
        }));
        readout.setAlignment(Align.center);
        add(readout).pad(7f, 10f, 7f, 4f);
        image(Icon.downOpenSmall).size(14f).padRight(8f).get().touchable = Touchable.disabled;
        visible(() -> !dialog.launching && dialog.state.planet != null
            && dialog.state.planet.solarSystem == DetunedPlanets.barycenter);
        update(this::refresh);
    }

    private void refresh() {
        YesterdayCall.deliver(dialog);
        Sector sector = dialog.hovered != null ? dialog.hovered : dialog.selected;
        if (sector == null || sector.planet != DetunedPlanets.chorda || sector.preset == DetunedSectors.skyRingHub) {
            sector = DetunedPlanets.chorda.getStartSector();
        }

        float gap = Scl.scl(6f);
        float top = gap + (dialog.mode == PlanetDialog.Mode.look ? 0f : readout.getStyle().font.getLineHeight());
        float left = menu != null && menu.visible ? menu.getPrefWidth() : 0f;
        Table list = dialog.expandTable;
        float right = list.visible ? list.getPrefWidth() : 0f;
        float width = dialog.getWidth();
        // Reserve equal margins so the dial stays centred even with asymmetric side panels.
        float space = width - 2f * (Math.max(left, right) + gap);
        if (space < Scl.scl(160f) && right > left && list.getChildren().size > 0
            && list.getChildren().first() instanceof TextButton header && !header.isChecked()) {
            // The closed list also reserves 64 px *below* its button. Only clear the button.
            top = Math.max(top, header.getHeight() + gap);
            right = 0f;
            space = width - 2f * (left + gap);
        }
        if (space < Scl.scl(160f)) space = width - left - right - 2f * gap;
        long day = TidalEphemeris.campaignDay();
        int minute = TidalEphemeris.localMinute(sector);
        if (lastSector != sector || lastDay != day || lastMinute != minute || lastSpace != space) {
            lastSector = sector;
            lastDay = day;
            lastMinute = minute;
            lastSpace = space;
            String date = Core.bundle.format("detuned-string.clock.day", day);
            String place = Strings.stripColors(sector.name()).replace('\n', ' ');
            String time = "  [accent]" + twoDigits(minute / 60) + ":" + twoDigits(minute % 60) + "[]";
            readout.setText(date + "   [lightgray]" + place + "[]" + time);
            if (getPrefWidth() > space) readout.setText(date + "\n[lightgray]" + place + "[]" + time);
            if (getPrefWidth() > space) readout.setText(date + "\n[lightgray]#" + sector.id + "[]" + time);
            pack();
        }
        // If even the compact two-line clock won't fit, use the space below the shorter side panel.
        if (getWidth() > space) {
            if (right > 0f && (left == 0f || list.getPrefHeight() < menu.getPrefHeight())) {
                top = Math.max(top, list.getPrefHeight() + gap);
                right = 0f;
            } else if (left > 0f) {
                top = Math.max(top, menu.getPrefHeight() + gap);
                left = 0f;
            }
        }
        float x = Mathf.clamp((width - getWidth()) / 2f, left + gap, width - right - gap - getWidth());
        setPosition(Math.round(x), Math.round(dialog.getHeight() - top - getHeight()));
    }

    private static String twoDigits(int n) {
        return n < 10 ? "0" + n : Integer.toString(n);
    }
}
