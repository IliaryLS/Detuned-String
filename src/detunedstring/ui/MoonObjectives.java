package detunedstring.ui;

import arc.Core;
import arc.graphics.Color;
import arc.math.geom.Vec2;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.util.Scaling;
import detunedstring.world.campaign.BrokenMoonMission;
import detunedstring.world.campaign.MoonTarget;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;

import static detunedstring.world.campaign.BrokenMoonMission.*;
import static mindustry.Vars.*;

/** A compact entry in the native wave panel. No mission logic depends on this dialog. */
public final class MoonObjectives extends BaseDialog {
    private static final String key = "detuned-string.moon.";

    public static void install() {
        if (!(Core.scene.find("infotable") instanceof Table info)) return;
        info.row();
        info.collapser(t -> t.button(b -> {
            b.image(Icon.list).size(23).padRight(8f);
            b.label(() -> remaining() > 0 ? text("left", remaining()) : text("title"));
        }, Styles.grayt, () -> new MoonObjectives().show()).name("moon-targets").height(42f).growX(),
            false, () -> active() && state.isGame() && !state.gameOver && ui.hudfrag.shown())
            .colspan(2).growX().row();
    }

    private static String text(String name, Object... args) {
        return args.length == 0 ? Core.bundle.get(key + name) : Core.bundle.format(key + name, args);
    }

    private MoonObjectives() {
        super(text("title"));
        var battle = state.rules;
        shouldPause = true;
        addCloseButton();
        rebuild();
        onResize(this::rebuild);
        update(() -> {
            if (!active() || state.rules != battle || state.isMenu() || state.gameOver) hide();
        });
    }

    private void rebuild() {
        cont.clearChildren();
        float width = Math.min(760f, Core.graphics.getWidth() / Scl.scl() - 48f);
        boolean narrow = width < 610f;
        // Reserve the status and coordinate columns before measuring wrapped CJK labels.
        float details = width - (narrow ? 124f : 376f);
        cont.table(Styles.black6, banner -> {
            banner.margin(10f);
            banner.image(carrier().uiIcon).size(40f).scaling(Scaling.fit).padRight(12f);
            banner.table(t -> {
                t.label(() -> text("summary", MoonTarget.all.size() - remaining(),
                    MoonTarget.all.stream().filter(MoonTarget::complete).count())).color(Pal.accent).left().width(width - 72f).wrap().row();
                t.label(() -> text(carrier().unlockedHost() ? "earned" : remaining() == 0 ? "trialHint" :
                    remaining() <= 7 ? "blocked" : "carrier")).color(Color.lightGray).left().width(width - 72f).wrap();
            }).growX();
        }).width(width).padBottom(6f).row();
        cont.pane(Styles.smallPane, rows -> {
            rows.top();
            int i = 0;
            for (MoonTarget target : MoonTarget.all) {
                int id = ++i;
                rows.button(b -> {
                    b.margin(8f);
                    b.add(Integer.toString(id)).width(28f).color(Color.lightGray);
                    b.image(target.reward().uiIcon).size(36f).scaling(Scaling.fit).padRight(12f);
                    b.table(detail -> {
                        detail.left();
                        detail.add(target.reward().localizedName).left().width(details).wrap().row();
                        detail.add(text("supply." + target.supply())).color(Color.lightGray).left().width(details).wrap();
                    }).growX();
                    if (narrow) b.row();
                    b.table(meta -> {
                        meta.table(status -> {
                            status.label(() -> text(destroyed(target) ? "destroyed" : "standing")).left().row();
                            status.label(() -> text(target.complete() ? "known" : "unknown"))
                                .update(l -> l.setColor(target.complete() ? Pal.heal : Color.gray)).left();
                        }).width(94f);
                        meta.add("(" + target.x() + ", " + target.y() + ")").color(Pal.accent).width(108f).padLeft(6f);
                        meta.image(Icon.zoom).size(22f).padLeft(8f);
                    }).colspan(narrow ? 3 : 1).right().padTop(narrow ? 6f : 0f);
                }, Styles.grayt, () -> {
                    hide();
                    control.input.panCamera(new Vec2(target.x() * tilesize, target.y() * tilesize));
                }).name("moon-target-" + id).growX().padBottom(3f).row();
            }
        }).name("moon-list").width(width).growY().get().setScrollingDisabled(true, false);
        if (canTrial()) {
            cont.row();
            cont.button(text("trial"), Icon.units, () -> {
                if (BrokenMoonMission.trial()) rebuild();
                else ui.showInfoFade(text("blocked"));
            }).name("moon-trial").height(50f).width(width).padTop(8f);
        }
    }
}
