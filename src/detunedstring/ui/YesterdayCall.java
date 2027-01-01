package detunedstring.ui;

import arc.Core;
import arc.graphics.Color;
import arc.scene.actions.Actions;
import arc.scene.event.Touchable;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import detunedstring.content.DetunedPlanets;
import detunedstring.graphics.g3d.SkyRingMesh;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.PlanetDialog;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Deliver the call once, even when the pilot adjusted the clock away from the star map. */
final class YesterdayCall {
    private static final String pending = "detuned-string.call.pending";
    private static final String sender = "@block.detuned-string-Yumu.name";
    private static final String message = "@detuned-string.call.message";
    private static final String sent = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm 'UTC'", Locale.ROOT)
        .withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(ClockAdjustment.towerMillis).plusSeconds(86400));

    static void queue() {
        Core.settings.put(pending, true);
    }

    static void deliver(PlanetDialog map) {
        if (!Core.settings.getBool(pending) || map.mode != PlanetDialog.Mode.look || map.launching
            || map.state.planet != DetunedPlanets.chorda || Core.scene.getDialog() != map) return;
        Core.settings.remove(pending);
        ChordaAchievement.yesterday.unlock();
        play(map, false);
    }

    static void replay(PlanetDialog map) {
        play(map, true);
    }

    private static void play(PlanetDialog map, boolean replay) {
        var previous = map.find("chorda-call");
        if (previous != null) previous.remove();
        SkyRingMesh.pulseCall();

        var link = new Table();
        link.name = "chorda-call";
        link.touchable = Touchable.disabled;
        link.setFillParent(true);
        link.bottom().marginBottom(68f);
        link.table(Styles.black8, card -> {
            card.margin(10f);
            card.image(Core.atlas.find("detuned-string-Yumu-confused")).size(64f).padRight(12f);
            card.table(text -> {
                text.left();
                text.table(head -> {
                    head.image(Icon.chatSmall).size(18f).color(Pal.accent).padRight(6f);
                    head.add(sender).color(Pal.accent);
                }).left().row();
                text.add(message).name("chorda-call-message").wrap().left().padTop(5f)
                    .width(Math.min(380f, map.getWidth() / Scl.scl() - 132f));
                if (replay) {
                    text.row();
                    var stamp = text.add(Core.bundle.get("detuned-string.call.missed") + "  "
                        + Core.bundle.format("detuned-string.call.sent", sent)).name("chorda-call-sent")
                        .color(Color.lightGray).fontScale(.84f).left().wrap().growX().padTop(5f).get();
                    stamp.color.a = 0f;
                    stamp.actions(Actions.delay(2f), Actions.fadeIn(.4f));
                }
            });
        });
        link.visible(() -> map.state.planet == DetunedPlanets.chorda && !map.launching);
        link.color.a = 0f;
        link.actions(Actions.delay(.5f), Actions.fadeIn(.3f), Actions.delay(5.2f), Actions.fadeOut(.45f), Actions.remove());
        map.addChild(link);
    }

    private YesterdayCall() {}
}
