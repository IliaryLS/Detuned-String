package detunedstring.ui;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.scene.event.Touchable;
import arc.scene.ui.layout.Table;
import arc.util.Align;
import arc.util.Scaling;
import arc.util.Strings;
import detunedstring.world.campaign.FleetPlans;
import detunedstring.world.campaign.FleetPlans.Fleet;
import detunedstring.world.campaign.FleetPlans.Ship;
import mindustry.game.EventType;
import mindustry.gen.Icon;
import mindustry.gen.Iconc;
import mindustry.gen.Tex;
import mindustry.gen.Unit;
import mindustry.graphics.Pal;
import mindustry.type.Sector;
import mindustry.ui.Bar;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.ui.dialogs.PlanetDialog;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static mindustry.Vars.*;

/** Single-player campaign preview. Closing the map cancels the current edit. */
public final class FleetDialog extends BaseDialog {
    private static final String key = "detuned-string.fleet.";
    private static FleetPlans plans;
    private final FleetMap map;
    private final Table panel = new Table(Styles.black8);
    private final Set<Ship> selected = new LinkedHashSet<>();
    private Fleet editing;

    public static void install() {
        Events.on(EventType.ResetEvent.class, e -> plans = null);
        Events.on(EventType.WorldLoadEvent.class, e -> plans = null);
        // PlanetDialog rebuilds the full-screen stack every time it opens.
        PlanetDialog dialog = ui.planet;
        dialog.shown(() -> {
            if (dialog.mode != PlanetDialog.Mode.look || FleetPlans.currentBase() == null) return;
            Table entry = new Table();
            entry.touchable = Touchable.childrenOnly;
            entry.top().button("@" + key + "manage", Icon.units, () -> open(false))
                .name("detuned-string-fleets").size(234f, 52f).padTop(6f);
            entry.visible(() -> !dialog.launching && dialog.mode == PlanetDialog.Mode.look
                && dialog.state.planet == state.getPlanet() && FleetPlans.currentBase() != null);
            dialog.buttons.parent.addChild(entry);
        });
    }

    public static void dispatch() {
        open(true);
    }

    private static void open(boolean fromSelection) {
        Sector origin = FleetPlans.currentBase();
        if (origin == null || Core.scene.getDialog() instanceof FleetDialog) return;
        if (plans == null || !plans.active()) plans = new FleetPlans(origin, player.team());
        plans.refresh();
        var units = control.input.selectedUnits;
        var draft = fromSelection ? plans.available(units) : List.<Ship>of();
        var dialog = new FleetDialog();
        if (!draft.isEmpty()) {
            dialog.edit(null, draft, units.size - draft.size());
        } else if (fromSelection) {
            // Reselecting a subset must not silently extend the order to the rest of its fleet.
            Fleet first = null;
            for (Unit unit : units) {
                first = plans.assigned(unit);
                if (first != null) break;
            }
            if (first == null) return;
            int inFleet = 0;
            for (Ship ship : first.members()) if (units.contains(ship.unit(), true)) inFleet++;
            dialog.edit(first, first.members(), units.size - inFleet);
            dialog.selected.removeIf(ship -> !units.contains(ship.unit(), true));
        } else {
            dialog.browse(null);
        }
        dialog.show();
    }

    private FleetDialog() {
        super("", Styles.fullDialog);
        shouldPause = true;
        closeOnBack();
        clearChildren();
        margin(0f);
        map = new FleetMap(plans.chart());
        map.name = "detuned-string-sea-chart";
        var overlay = new Table();
        overlay.touchable = Touchable.childrenOnly;
        panel.touchable = Touchable.enabled;
        overlay.left().add(panel).width(340f).growY().pad(10f);
        overlay.table(right -> {
            right.touchable = Touchable.childrenOnly;
            right.top().right().table(Styles.black8, hint -> {
                hint.margin(12f);
                hint.label(this::mapHint).color(Color.sky);
            }).pad(10f).row();
            right.add().grow().row();
            right.table(Styles.black8, footer -> {
                footer.margin(10f);
                footer.image(Icon.infoSmall).color(Pal.accent).padRight(8f);
                footer.add(text("preview")).color(Color.lightGray).wrap().width(300f);
            }).pad(10f).right();
        }).grow();
        stack(map, overlay).grow();
        update(() -> {
            if (isShown() && (plans == null || !plans.active())) hide();
        });
    }

    private static String text(String suffix, Object... args) {
        return args.length == 0 ? Core.bundle.get(key + suffix) : Core.bundle.format(key + suffix, args);
    }

    private String describe(Sector sector) {
        return text("sector", sector.name(), text(map.chart.kind(sector).name()));
    }

    private String mapHint() {
        if (map.hover != null) return describe(map.hover);
        if (map.path.isEmpty()) return text("pick");
        var line = new StringBuilder();
        for (Sector sector : map.path) {
            if (line.length() > 0) line.append(" [lightgray]").append(Iconc.right).append("[] ");
            if (sector == map.chart.origin || sector == map.stop) line.append("[accent]").append(sector.id).append("[]");
            else line.append(sector.id);
        }
        return line.toString();
    }

    private void browse(Fleet fleet) {
        var fleets = plans.fleets();
        if (fleet == null && !fleets.isEmpty()) fleet = fleets.get(0);
        edit(fleet, fleet == null ? List.of() : fleet.members(), 0);
    }

    private void edit(Fleet fleet, List<Ship> members, int excluded) {
        editing = fleet;
        selected.clear();
        selected.addAll(members);
        map.select(fleet == null ? null : fleet.destination());
        panel.clearChildren();
        panel.top().margin(14f);
        panel.table(header -> {
            header.image(Icon.units).color(Pal.accent).padRight(10f);
            header.add(text("manage")).color(Pal.accent).growX().left();
            header.button(Icon.cancel, Styles.clearNonei, this::hide).name("fleet-close").size(44f).tooltip("@back");
        }).growX().row();
        panel.image().color(Pal.accent).height(3f).growX().padBottom(10f).row();
        if (members.isEmpty()) {
            panel.add(text("empty")).wrap().growX().color(Color.lightGray).padTop(20f);
            return;
        }
        panel.table(row -> {
            var fleets = plans.fleets();
            int index = fleet == null ? -1 : fleets.indexOf(fleet);
            if (fleets.size() > 1 && fleet != null) {
                row.button(Icon.left, Styles.clearNonei, () -> browse(fleets.get(Math.floorMod(index - 1, fleets.size()))))
                    .name("fleet-prev").size(42f);
            }
            row.add(fleet == null ? text("new") : text("number", fleet.number())).growX().labelAlign(Align.center);
            if (fleets.size() > 1 && fleet != null) {
                row.button(Icon.right, Styles.clearNonei, () -> browse(fleets.get((index + 1) % fleets.size())))
                    .name("fleet-next").size(42f);
            }
        }).height(44f).growX().row();
        panel.table(Tex.pane, route -> {
            route.margin(10f);
            route.button(Icon.home, Styles.clearNonei, () -> map.focus(map.chart.origin)).size(42f);
            route.add(text("from", map.chart.origin.name())).color(Pal.accent).growX().wrap().left().row();
            route.button(Icon.map, Styles.clearNonei, () -> map.focus(map.target)).size(42f).disabled(b -> map.target == null);
            route.label(() -> map.target == null ? text("pick") :
                (map.path.isEmpty() ? "[scarlet]" : "[sky]") + describe(map.target) + "[]")
                .name("fleet-target").growX().wrap().color(Color.sky).row();
            route.label(this::summary).name("fleet-route").colspan(2).growX().wrap().color(Color.lightGray).pad(6f);
        }).growX().row();
        if (excluded > 0) panel.add(text("excluded", excluded)).name("fleet-excluded").color(Color.lightGray).padTop(8f).row();
        panel.table(row -> {
            row.label(() -> text("members", selected.size(), members.size())).name("fleet-count")
                .color(Pal.accent).growX().left();
            if (members.size() > 1) {
                row.button(Icon.okSmall, Styles.clearNonei, () -> {
                    if (selected.size() == members.size()) selected.clear();
                    else selected.addAll(members);
                }).size(42f).name("fleet-all").tooltip(text("toggle"));
            }
        }).growX().height(42f).row();
        panel.pane(Styles.smallPane, list -> {
            list.top();
            for (Ship ship : members) addMember(list, ship);
        }).scrollX(false).grow().minHeight(0f).row();
        if (fleet != null) {
            panel.button(text("disband"), Icon.cancelSmall, Styles.flatt, () -> {
                plans.disband(fleet);
                browse(null);
            }).name("fleet-disband").height(44f).growX().row();
        }
        panel.button(text("save"), Icon.ok, this::save).name("fleet-save").height(54f).growX().padTop(6f)
            .update(b -> {
                boolean split = fleet != null && selected.size() < members.size();
                b.setText(text(split ? "split" : "save"));
                b.setDisabled(selected.isEmpty() || map.path.isEmpty() || fleet != null && !split && map.target == fleet.destination());
            });
    }

    private String summary() {
        if (map.target == null) return text("choose");
        if (map.target == map.chart.origin) return text("same");
        if (map.path.isEmpty()) return text("blocked");
        return text("route", map.path.size() - 1, map.stop.name());
    }

    private void addMember(Table list, Ship ship) {
        Unit unit = ship.unit();
        list.button(b -> {
            b.margin(6f);
            b.image(unit.type.uiIcon).size(42f).scaling(Scaling.fit).padRight(10f);
            b.table(details -> {
                details.add(unit.type.localizedName + " [lightgray]#" + ship.id() + "[]").left().minWidth(0f).ellipsis(true).row();
                details.add(new Bar(() -> Strings.autoFixed(unit.health, 1) + " / " + Strings.autoFixed(unit.maxHealth, 1),
                    () -> unit.healthf() < .5f ? Pal.health : Pal.heal, unit::healthf)).growX().height(20f).padTop(4f);
            }).growX();
            b.image(Icon.okSmall).color(Pal.accent).padLeft(8f).visible(() -> selected.contains(ship));
        }, Styles.grayt, () -> {
            if (!selected.remove(ship)) selected.add(ship);
        }).checked(b -> selected.contains(ship)).name("fleet-ship-" + ship.id()).height(66f).growX().padBottom(3f).row();
    }

    private void save() {
        if (plans == null) return;
        Fleet result = plans.plan(editing, List.copyOf(selected), map.target);
        if (result == null) {
            hide();
            ui.showInfoFade("@" + key + "invalid");
        } else {
            browse(result);
        }
    }
}
