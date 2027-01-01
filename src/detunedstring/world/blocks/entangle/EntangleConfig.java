package detunedstring.world.blocks.entangle;

import arc.Core;
import arc.graphics.Color;
import arc.scene.ui.layout.Table;
import detunedstring.world.blocks.entangle.EntangleNodeBlock.NodeBuild;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import arc.scene.style.TextureRegionDrawable;
import detunedstring.world.blocks.entangle.EntangleVaultBlock.EntangleVaultBuild;

/** UI-only state. Opening a panel or browsing items never edits the network. */
final class EntangleConfig {
    private static final String prefix = "ui.detuned-string-logistics-";
    private final NodeBuild node;
    private final Table root;
    private final Table details = new Table();
    private boolean confirm;

    EntangleConfig(NodeBuild node, Table root) {
        this.node = node;
        this.root = root;
    }

    private String text(String key) {
        return Core.bundle.get(prefix + key);
    }

    void build() {
        root.table(Styles.grayPanelDark, panel -> {
            panel.margin(8f);
            panel.defaults().width(304f);
            panel.table(header -> {
                header.image(node.block.uiIcon).size(28f).padRight(8f);
                header.add(text(node.sender() ? "send" : "receive")).left();
                header.label(() -> text("state-" + node.displayState().name()))
                    .update(l -> l.setColor(node.displayState().color)).growX().right().get().setAlignment(arc.util.Align.right);
            }).padBottom(7f).row();
            panel.table(routes -> {
                routes.button(text("auto"), Styles.flatTogglet, () -> {
                    node.editingLinks = false;
                    confirm = node.connectionCount() > 0;
                    rebuild();
                }).name("entangle-auto").checked(b -> !node.editingLinks && node.connectionCount() == 0)
                    .size(150f, 42f).padRight(4f);
                routes.button(text("direct"), Styles.flatTogglet, () -> {
                    node.editingLinks = true;
                    confirm = false;
                    rebuild();
                }).name("entangle-direct").update(b -> {
                    int count = node.connectionCount();
                    b.setText(text("direct") + (count == 0 ? "" : "  " + count));
                    b.setChecked(node.editingLinks || count > 0);
                }).size(150f, 42f);
            }).row();
            panel.add(details).row();
            if (node instanceof EntangleVaultBuild v) {
                panel.table(Styles.grayPanel, filter -> {
                    filter.image(Icon.filter).size(18f).padLeft(10f).padRight(6f).color(Pal.accent);
                    filter.add(text("filter")).left();
                    filter.label(() -> v.requested.isEmpty()
                        ? text(v.connectionCount() == 0 ? "demand" : "all")
                        : Core.bundle.format(prefix + "selected", v.requested.size))
                        .padLeft(8f).color(Pal.accent).growX();
                    filter.button(Icon.cancel, Styles.clearNonei, 17f, () -> v.configure(null))
                        .disabled(b -> v.requested.isEmpty()).name("entangle-clear").size(40f);
                }).row();
                panel.pane(grid -> {
                    int count = 0;
                    for (var item : Vars.content.items()) {
                        if (item == EntangleNetwork.getOperatorItem() || item.isHidden() || !item.unlockedNow()) continue;
                        grid.button(new TextureRegionDrawable(item.uiIcon), Styles.selecti, 26f,
                                () -> v.configure(item))
                            .name("entangle-item-" + item.name).size(42f).tooltip(item.localizedName)
                            .checked(b -> v.requested.contains(item));
                        if (++count % 7 == 0) grid.row();
                    }
                }).maxHeight(168f).padTop(3f).get().setScrollingDisabled(true, false);
            }
        });
        rebuild();
    }

    private void rebuild() {
        details.clearChildren();
        if (confirm) {
            details.table(t -> {
                t.label(() -> Core.bundle.format(prefix + "unlink", node.connectionCount())).growX().left();
                t.button(Icon.ok, Styles.clearNonei, () -> {
                    node.editLink(-1);
                    confirm = false;
                    rebuild();
                }).name("entangle-confirm").size(42f);
                t.button(Icon.cancel, Styles.clearNonei, () -> {
                    confirm = false;
                    rebuild();
                }).name("entangle-cancel").size(42f);
            }).growX();
        } else {
            if (node.editingLinks) {
                details.add(text(node.sender() ? "tapVault" : "tapAnchor")).color(Pal.accent).padTop(6f).row();
            }
            details.labelWrap(() -> text(node.connectionCount() > 0 || node.editingLinks ? "priority"
                : node.sender() ? "autoSend" : "autoReceive")).color(Color.lightGray)
                .width(292f).pad(8f, 0f, 8f, 0f).get().setAlignment(arc.util.Align.center);
        }
        root.pack();
    }
}
