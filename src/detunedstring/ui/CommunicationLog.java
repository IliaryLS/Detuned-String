package detunedstring.ui;

import arc.Core;
import arc.func.Boolp;
import arc.func.Cons;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.ui.dialogs.PlanetDialog;

/** Story entries read existing progression. Replay callbacks only present the scene. */
enum CommunicationLog {
    yesterday("202601012204", ChordaAchievement.yesterday::unlocked, YesterdayCall::replay);

    private static final CommunicationLog[] entries = values();
    private final String label;
    private final Boolp unlocked;
    private final Cons<PlanetDialog> replay;

    CommunicationLog(String label, Boolp unlocked, Cons<PlanetDialog> replay) {
        this.label = label;
        this.unlocked = unlocked;
        this.replay = replay;
    }

    static void addButton(PlanetDialog map, Table menu) {
        menu.collapser(history -> history.button("@detuned-string.call.log", Icon.chat, () -> show(map))
            .name("chorda-call-log").size(208f, 40f).padTop(6f), false, () -> {
                for (var entry : entries) if (entry.unlocked.get()) return true;
                return false;
            }).row();
    }

    private static void show(PlanetDialog map) {
        var dialog = new BaseDialog("@detuned-string.call.log");
        dialog.name = "chorda-call-history";
        dialog.setFillParent(false);
        float width = Math.min(380f, Core.graphics.getWidth() / Scl.scl() - 48f);
        dialog.cont.pane(rows -> {
            for (var entry : entries) {
                if (!entry.unlocked.get()) continue;
                rows.button(button -> {
                    button.add(entry.label).color(Pal.accent).growX().left().padLeft(14f);
                    button.image(Icon.play).size(24f).padRight(14f);
                }, () -> {
                    dialog.hide(null);
                    entry.replay.get(map);
                }).name("chorda-replay-" + entry.name()).size(width, 56f).pad(4f).row();
            }
        }).scrollX(false).maxHeight(Math.max(68f, Core.graphics.getHeight() / Scl.scl() - 180f)).pad(12f);
        dialog.addCloseButton(Math.min(210f, width));
        dialog.show();
    }
}
