package detunedstring.ui;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.scene.event.Touchable;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Cell;
import arc.scene.ui.layout.Table;
import arc.util.Align;
import arc.util.Reflect;
import arc.util.Scaling;
import arc.util.Strings;
import detunedstring.content.DetunedPlanets;
import detunedstring.world.campaign.FleetPlans;
import detunedstring.world.campaign.FleetPlans.Fleet;
import detunedstring.world.campaign.FleetPlans.Ship;
import detunedstring.world.campaign.FleetSea;
import detunedstring.world.campaign.FleetVoyages;
import detunedstring.world.campaign.SeaExit;
import detunedstring.world.campaign.SeaRaids;
import detunedstring.world.campaign.StoryLanding;
import detunedstring.world.campaign.Voyage;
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
import mindustry.ui.dialogs.CampaignRulesDialog;
import mindustry.ui.dialogs.LaunchLoadoutDialog;
import mindustry.ui.dialogs.PlanetDialog;
import mindustry.world.blocks.storage.CoreBlock;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static mindustry.Vars.*;

/** Edits live plans and inspects committed orders without changing native core-launch state. */
public final class FleetDialog extends BaseDialog {
    private static final String key = "detuned-string.fleet.";
    private final FleetVoyages campaign;
    private final FleetPlans plans;
    private final FleetMap map;
    private final Table panel = new Table(Styles.black8);
    private final Set<Ship> selected = new LinkedHashSet<>();
    private Fleet editing;
    private String hint;
    private Sector bearing;
    private SeaExit gate;

    public static void install() {
        Events.run(EventType.Trigger.drawOver, FleetDialog::drawExits);
        ui.paused.shown(FleetDialog::replaceAbandon);
        ui.campaignRules.shown(FleetDialog::addRaidRule);
        Events.on(EventType.ResizeEvent.class, e -> {
            if (ui.campaignRules.isShown()) addRaidRule();
        });
        // PlanetDialog rebuilds the full-screen stack every time it opens.
        PlanetDialog dialog = ui.planet;
        dialog.update(() -> landingButton(dialog));
        // Double-clicking a sector bypasses its action button. Stop the native launch
        // before the dialog can charge its source or regenerate a coreless save.
        dialog.loadouts.shown(() -> {
            Sector target = dialog.selected;
            if (!redirect(dialog, target)) return;
            Core.app.post(() -> {
                if (!dialog.loadouts.isShown() || dialog.selected != target) return;
                dialog.loadouts.hide(null);
                if (StoryLanding.prerequisite(target)) FleetSea.enter(target);
            });
        });
        dialog.shown(() -> {
            if (dialog.mode != PlanetDialog.Mode.look || FleetPlans.currentBase() == null) return;
            TextButton difficulty = dialog.find(e -> e instanceof TextButton b
                && Core.bundle.get("campaign.difficulty").contentEquals(b.getText()));
            if (difficulty == null || !(difficulty.parent instanceof Table menu)) return;
            // Keep the native close-button clearance after the two menu entries.
            Cell<?> spacer = menu.getCells().peek();
            if (spacer.get() == null) spacer.height(0f);
            menu.row();
            menu.collapser(t -> t.button("@" + key + "manage", Icon.unitsSmall, () -> open(false))
                .name("detuned-string-fleets").margin(12f).size(208f, 40f).padTop(6f),
                false, () -> !dialog.launching && dialog.mode == PlanetDialog.Mode.look
                    && dialog.state.planet == state.getPlanet() && FleetPlans.currentBase() != null).row();
            menu.add().height(64f);
        });
    }

    private static boolean redirect(PlanetDialog dialog, Sector target) {
        return dialog.mode == PlanetDialog.Mode.look && target != null && !target.hasBase()
            && !target.isBeingPlayed() && (StoryLanding.saved(target) || !StoryLanding.prerequisite(target));
    }

    private static void landingButton(PlanetDialog dialog) {
        Sector target = dialog.selected;
        if (!redirect(dialog, target) || dialog.sectorTop.getCells().isEmpty()) return;
        var cell = dialog.sectorTop.getCells().peek();
        if (!(cell.get() instanceof TextButton original) || "fleet-resume".equals(original.name)) return;
        boolean allowed = StoryLanding.prerequisite(target);
        var button = new TextButton(text(allowed ? "resume" : "prerequisite"), original.getStyle());
        button.name = "fleet-resume";
        button.setDisabled(!allowed || net.active());
        button.clicked(() -> FleetSea.enter(target));
        cell.setElement(button);
    }

    private static void addRaidRule() {
        // CampaignRulesDialog rebuilds its scrollable table on show and resize,
        // including when opened directly from the defeat dialog.
        var dialog = ui.campaignRules;
        if (Reflect.get(CampaignRulesDialog.class, dialog, "planet") != DetunedPlanets.chorda) return;
        Table rows = Reflect.get(CampaignRulesDialog.class, dialog, "current");
        if (rows.find("detuned-string-sea-raids") != null) return;
        rows.check("@" + key + "raids", SeaRaids::setEnabled).name("detuned-string-sea-raids")
            .checked(SeaRaids.enabled()).tooltip("@" + key + "raids.info").get().left();
        rows.row();
    }

    // PausedDialog rebuilds this cell on every open. Native abandonment kills
    // cores, which cannot resolve a coreless encounter or protect its voyages.
    private static void replaceAbandon() {
        if (!FleetSea.active()) return;
        var data = FleetVoyages.current();
        if (data == null) return;
        for (Cell<?> cell : ui.paused.cont.getCells()) {
            if (!(cell.get() instanceof TextButton original)
                || !Core.bundle.get("abandon").contentEquals(original.getText())) continue;
            var button = new TextButton(text("abandon"), original.getStyle());
            button.name = "fleet-pause-abandon";
            button.setDisabled(!data.fighting());
            button.clicked(() -> confirmAbandon(data, ui.paused));
            cell.setElement(button);
            break;
        }
    }

    private static void confirmAbandon(FleetVoyages data, BaseDialog owner) {
        if (!data.fighting()) return;
        var confirm = new BaseDialog(text("abandon"));
        confirm.cont.add(text("losses", data.plans.origin.id, data.inBattle(), data.evacuated()))
            .width(420f).wrap().pad(16f).row();
        confirm.addCloseListener();
        confirm.buttons.button("@cancel", Icon.left, confirm::hide).name("fleet-keep").size(190f, 54f);
        confirm.buttons.button(text("abandon"), Icon.cancel, () -> {
            if (!data.abandon()) {
                ui.showInfoFade(text("busy"));
                return;
            }
            confirm.hide();
            owner.hide();
            if (!ui.planet.isShown()) ui.planet.show();
        }).name("fleet-confirm-abandon").size(210f, 54f);
        confirm.show();
    }

    private static void drawExits() {
        if (state.isMenu() || !ui.hudfrag.shown || FleetPlans.currentBase() == null) return;
        for (var v : FleetVoyages.current().voyages()) {
            if (!v.assembling()) continue;
            float x = v.exit.wx(), y = v.exit.wy();
            mindustry.graphics.Drawf.dashCircle(x, y, 24f, Pal.accent);
            mindustry.graphics.Drawf.square(x, y, 7f, Pal.accent);
        }
    }

    public static void dispatch() {
        open(true);
    }

    private static void open(boolean fromSelection) {
        Sector origin = FleetPlans.currentBase();
        if (origin == null || Core.scene.getDialog() instanceof FleetDialog) return;
        var campaign = FleetVoyages.current();
        var plans = campaign.plans;
        plans.refresh();
        var units = control.input.selectedUnits;
        var draft = fromSelection ? plans.available(units) : List.<Ship>of();
        var dialog = new FleetDialog(campaign);
        if (!draft.isEmpty()) {
            dialog.edit(null, draft, units.size - draft.size());
        } else if (fromSelection) {
            // Reselecting a subset must not silently extend the order to the rest of its fleet.
            Fleet first = null;
            for (Unit unit : units) {
                first = plans.assigned(unit);
                if (first != null) break;
            }
            if (first == null) {
                for (Unit unit : units) {
                    var order = campaign.assigned(unit);
                    if (order != null) {
                        dialog.inspect(order);
                        dialog.show();
                        return;
                    }
                }
                return;
            }
            int inFleet = 0;
            for (Ship ship : first.members()) if (units.contains(ship.unit(), true)) inFleet++;
            dialog.edit(first, first.members(), units.size - inFleet);
            dialog.selected.removeIf(ship -> !units.contains(ship.unit(), true));
        } else {
            dialog.browse(null);
        }
        dialog.show();
    }

    private FleetDialog(FleetVoyages campaign) {
        super("", Styles.fullDialog);
        this.campaign = campaign;
        plans = campaign.plans;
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
            if (FleetSea.active() || StoryLanding.active() && state.rules.mission != null) {
                right.table(Styles.black8, status -> {
                    status.margin(12f);
                    var mission = status.label(() -> state.rules.mission).name("fleet-encounter")
                        .color(FleetSea.cleared(plans.origin) ? Pal.heal : Pal.accent);
                    if (StoryLanding.active()) mission.wrap().width(300f);
                }).right().padRight(10f).row();
            }
            right.add().grow().row();
            if (StoryLanding.canLaunch()) {
                right.button(text("launch-core"), Icon.upOpen, this::chooseBase).name("fleet-launch-core")
                    .right().height(50f).padRight(10f).padBottom(6f).row();
            }
            if (campaign.fighting()) {
                right.button(text("abandon"), Icon.cancel, Styles.flatt,
                    () -> confirmAbandon(campaign, this)).name("fleet-abandon")
                    .right().height(48f).padRight(10f).row();
            }
            var seas = plans.origin.planet.sectors.select(s -> s != plans.origin && (FleetSea.saved(s)
                || StoryLanding.saved(s) && !s.hasBase()));
            if (seas.any()) {
                right.button(text("seas"), Icon.map, () -> {
                    var list = new BaseDialog(text("seas"));
                    list.cont.pane(rows -> seas.each(s -> {
                        rows.button(describe(s), Icon.map, () -> {
                            list.hide();
                            hide();
                            FleetSea.enter(s);
                        }).name("fleet-sea-" + s.id).size(320f, 54f);
                        if (!map.fixed && !selected.isEmpty() && ("fighting".equals(FleetSea.status(s)) || StoryLanding.saved(s))
                            && map.chart.firstStop(map.chart.route(s)) == s) {
                            rows.button(text("reinforce"), Icon.units, () -> {
                                list.hide();
                                map.select(s);
                                map.focus(s);
                            }).name("fleet-reinforce-" + s.id).size(170f, 54f);
                        }
                        rows.row();
                    }));
                    list.addCloseButton();
                    list.show();
                }).name("fleet-seas").right().height(48f).padRight(10f).row();
            }
            right.table(Styles.black8, footer -> {
                footer.margin(10f);
                footer.image(Icon.infoSmall).color(Pal.accent).padRight(8f);
                footer.label(() -> text(hint)).color(Color.lightGray).wrap().width(300f);
            }).pad(10f).right();
        }).grow();
        stack(map, overlay).grow();
        update(() -> {
            if (isShown() && !plans.active()) hide();
        });
    }

    private void chooseBase() {
        var picker = new BaseDialog(text("source"));
        var sources = plans.origin.planet.sectors.select(StoryLanding::launcher);
        if (sources.isEmpty()) picker.cont.add(text("no-source")).wrap().width(340f);
        else picker.cont.pane(rows -> sources.each(from -> {
            rows.button(from.name(), Icon.home, () -> {
                picker.hide();
                if (!plans.active() || !StoryLanding.canLaunch() || !StoryLanding.launcher(from)) return;
                new LaunchLoadoutDialog().show((CoreBlock)from.info.bestCoreType, from, plans.origin, () -> {
                    if (plans.active() && StoryLanding.launch(from, universe.getLastLoadout(), universe.getLaunchResources())) {
                        hide();
                        ui.planet.hide();
                        Core.camera.position.set(player.team().core());
                    } else {
                        ui.showInfo(text("launch-failed"));
                    }
                });
            }).name("fleet-source-" + from.id).size(320f, 54f).row();
        }));
        picker.addCloseButton();
        picker.show();
    }

    private static String text(String suffix, Object... args) {
        return args.length == 0 ? Core.bundle.get(key + suffix) : Core.bundle.format(key + suffix, args);
    }

    private String describe(Sector sector) {
        if (SeaRaids.threatened(sector)) return text("sector", sector.name(), "[scarlet]" + text("raids") + "[]");
        if (StoryLanding.saved(sector) && !sector.hasBase()) return text("sector", sector.name(), text("ashore"));
        String status = switch (FleetSea.status(sector)) {
            case "fighting" -> "[accent]" + text("fighting") + "[]";
            case "lost", "abandoned" -> "[scarlet]" + text("lost") + "[]";
            case "passage" -> "[green]" + text("passage") + "[]";
            default -> text(map.chart.kind(sector).name());
        };
        return text("sector", sector.name(), status);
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
        if (fleet == null && !campaign.voyages().isEmpty()) {
            inspect(campaign.voyages().get(0));
            return;
        }
        edit(fleet, fleet == null ? List.of() : fleet.members(), 0);
    }

    private void page(int index) {
        var fleets = plans.fleets();
        var voyages = campaign.voyages();
        index = Math.floorMod(index, fleets.size() + voyages.size());
        if (index < fleets.size()) browse(fleets.get(index));
        else inspect(voyages.get(index - fleets.size()));
    }

    private void header(int index, int number) {
        panel.clearChildren();
        panel.top().margin(14f);
        panel.table(header -> {
            header.image(Icon.units).color(Pal.accent).padRight(10f);
            header.add(text("manage")).color(Pal.accent).growX().left();
            header.button(Icon.cancel, Styles.clearNonei, this::hide).name("fleet-close").size(44f).tooltip("@back");
        }).growX().row();
        panel.image().color(Pal.accent).height(3f).growX().padBottom(10f).row();
        if (number < 0) {
            panel.add(text(FleetSea.active() ? "emptysea" : "empty")).wrap().growX().color(Color.lightGray).padTop(20f);
            return;
        }
        panel.table(row -> {
            boolean cycle = index >= 0 && plans.fleets().size() + campaign.voyages().size() > 1;
            if (cycle) {
                row.button(Icon.left, Styles.clearNonei, () -> page(index - 1))
                    .name("fleet-prev").size(42f);
            }
            row.add(number == 0 ? text("new") : text("number", number)).growX().labelAlign(Align.center);
            if (cycle) {
                row.button(Icon.right, Styles.clearNonei, () -> page(index + 1))
                    .name("fleet-next").size(42f);
            }
        }).height(44f).growX().row();
    }

    private void edit(Fleet fleet, List<Ship> members, int excluded) {
        hint = FleetSea.cleared(plans.origin) ? "openwater" : FleetSea.active() ? "atsea" : "preview";
        editing = fleet;
        selected.clear();
        selected.addAll(members);
        boolean retreat = campaign.fighting();
        map.fixed = retreat;
        map.select(retreat ? campaign.retreatVia(selected) : fleet == null ? null : fleet.destination());
        header(fleet == null ? -1 : plans.fleets().indexOf(fleet), members.isEmpty() ? -1 : fleet == null ? 0 : fleet.number());
        if (members.isEmpty()) return;
        panel.table(Tex.pane, route -> {
            route.margin(10f);
            route.button(Icon.home, Styles.clearNonei, () -> map.focus(map.chart.origin)).size(42f);
            route.add(text("from", map.chart.origin.name())).color(Pal.accent).growX().wrap().left().row();
            if (!retreat && fleet != null && fleet.via() != null) {
                route.add(text("via", fleet.via().name())).colspan(2).color(Color.lightGray).growX().wrap().row();
            }
            route.button(Icon.map, Styles.clearNonei, () -> map.focus(map.target)).size(42f).disabled(b -> map.target == null);
            route.label(() -> retreat ? map.target == null ? text("onevia") : text("via", map.target.name()) :
                map.target == null ? text("pick") :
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
        if (retreat) {
            panel.button(text("retreat"), Icon.left, () -> {
                if (campaign.retreat(fleet, List.copyOf(selected)) == null) ui.showInfoFade(text("noexit"));
                else {
                    hide();
                    ui.planet.hide();
                }
            }).name("fleet-retreat").height(54f).growX().padTop(6f).update(b -> {
                Sector via = campaign.retreatVia(selected);
                if (via != map.target) map.select(via);
                b.setDisabled(map.path.isEmpty() || exit() == null);
            });
            return;
        }
        panel.button(text("save"), Icon.ok, this::save).name("fleet-save").height(54f).growX().padTop(6f)
            .update(b -> {
                boolean split = fleet != null && selected.size() < members.size();
                b.setText(text(split ? "split" : fleet != null && map.target == fleet.destination() && map.target != null ? "start" : "save"));
                b.setDisabled(selected.isEmpty() || map.path.isEmpty() ||
                    fleet != null && !split && map.target == fleet.destination() && exit() == null);
            });
    }

    private void inspect(Voyage v) {
        map.fixed = true;
        map.path = v.path;
        map.target = v.destination;
        map.stop = v.stop();
        header(plans.fleets().size() + campaign.voyages().indexOf(v), v.number);
        int count = v.crossed().size(), total = count + v.waiting().size();
        boolean local = plans.origin == v.origin();
        Sector to = v.returning() ? v.origin() : v.stop();
        boolean enter = local && !v.returning() && !v.assembling() && v.remaining() == 0 &&
            (v.stop().hasBase() || campaign.canEnter(v.stop()));
        hint = v.assembling() ? "waiting" : v.remaining() > 0 || enter ? "transit" :
            v.returning() || !local ? "landing" : "noentry";
        panel.table(Tex.pane, route -> {
            route.margin(12f);
            route.add(text("from", v.origin().name())).left().growX().wrap().color(Color.lightGray).row();
            route.add(text("to", v.destination.name())).left().growX().wrap().padTop(5f).row();
            if (v.assembling()) {
                route.add(text("gate", text("dir" + v.exit.side()), v.exit.x(), v.exit.y()))
                    .left().color(Color.sky).padTop(5f).row();
            } else {
                route.add(text(v.returning() ? "returning" : "stop", to.name())).left().growX().wrap().color(Color.sky).padTop(5f).row();
            }
            String status = v.assembling() ? text("crossed", count, total) : v.remaining() > 0 ?
                text("sailing", v.remaining()) : text(local && !v.returning() ? "arrived" : "landing");
            route.add(status).name("fleet-status").color(Pal.accent).wrap().growX().padTop(12f).row();
            if (v.assembling()) {
                route.add(new Bar(() -> "", () -> Pal.accent, () -> (float)count / total)).growX().height(8f).padTop(6f);
            }
        }).growX().padBottom(8f).row();
        panel.pane(Styles.smallPane, list -> {
            list.top();
            for (var u : v.crossed()) {
                if (u.type() == null) list.add(u.name()).color(Pal.remove).row();
                else member(list, u.type(), u.id(), u.hp(), u.type().health, v.assembling());
            }
            for (var ship : v.waiting()) member(list, ship.unit().type, ship.id(), ship.unit().health, ship.unit().maxHealth, false);
        }).scrollX(false).grow().minHeight(0f).row();
        if (campaign.canRecall(v)) {
            panel.button(text(v.assembling() ? "cancel" : "recall"), Icon.undo, Styles.flatt, () -> {
                campaign.recall(v);
                browse(null);
            }).name("fleet-recall").height(44f).growX().row();
        }
        if (v.assembling()) {
            panel.button(text("early", count), Icon.right, () -> {
                if (campaign.departEarly(v)) inspect(v);
            }).name("fleet-early").disabled(count == 0).height(54f).growX().padTop(6f);
        } else if (enter) {
            panel.button(text("enter", v.stop().name()), Icon.map, () -> {
                hide();
                if (v.stop().hasBase()) control.playSector(v.stop());
                else FleetSea.enter(v.stop());
            }).name("fleet-enter").height(54f).growX().padTop(6f);
        }
    }

    private void member(Table list, mindustry.type.UnitType type, int id, float hp, float max, boolean crossed) {
        list.table(Styles.black6, b -> {
            b.margin(6f);
            b.image(type.uiIcon).size(42f).scaling(Scaling.fit).padRight(10f);
            b.table(details -> {
                details.add(type.localizedName + " [lightgray]#" + id + "[]").left().row();
                details.add(new Bar(() -> Strings.autoFixed(hp, 1) + " / " + Strings.autoFixed(max, 1),
                    () -> hp < max * .5f ? Pal.health : Pal.heal, () -> hp / max)).growX().height(20f).padTop(4f);
            }).growX();
            if (crossed) b.image(Icon.okSmall).color(Pal.accent).padLeft(8f);
        }).height(66f).growX().padBottom(3f).row();
    }

    private String summary() {
        if (map.target == null && campaign.fighting()) return "";
        if (map.target == null) return text(FleetSea.active() && !FleetSea.cleared(plans.origin) ? "choosebase" : "choose");
        if (map.target == map.chart.origin) return text("same");
        if (map.path.isEmpty()) return text("blocked");
        var exit = exit();
        return text("route", map.path.size() - 1, map.stop.name()) + "\n" +
            (exit == null ? "[scarlet]" + text("noexit") + "[]" : text("gate", text("dir" + exit.side()), exit.x(), exit.y()));
    }

    private SeaExit exit() {
        Sector next = map.path.get(1);
        if (next != bearing) {
            bearing = next;
            gate = SeaExit.find(plans.origin, next);
        }
        return gate;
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
        if (editing != null && selected.size() == editing.members().size() && map.target == editing.destination()) {
            var v = campaign.dispatch(editing);
            if (v == null) ui.showInfoFade("@" + key + "noexit");
            else {
                hide();
                ui.planet.hide();
            }
            return;
        }
        Fleet result = plans.plan(editing, List.copyOf(selected), map.target);
        if (result == null) {
            hide();
            ui.showInfoFade("@" + key + "invalid");
        } else {
            browse(result);
        }
    }
}
