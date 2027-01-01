package detunedstring.ui;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Angles;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.scene.ui.layout.Scl;
import arc.util.Align;
import detunedstring.world.campaign.EbbExperiment;
import detunedstring.world.campaign.EbbMission;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.game.EventType.Trigger;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.ui.Fonts;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;

import static detunedstring.world.campaign.EbbExperiment.*;
import static mindustry.Vars.*;

/** Navigation is local. A waypoint never moves another player's camera or advances the lab. */
public final class EbbGuide extends BaseDialog {
    private static final String prefix = "detuned-string.ebb.";
    private static final String follow = prefix + "follow";
    private static final String[] choices = {"course","A","B","C","D","E","F1","F2"};
    private static String selection;
    private static Stop target;

    private record Stop(String action, int x, int y) {
        float wx() { return x * tilesize; }
        float wy() { return y * tilesize; }
    }

    private static String text(String token, Object... args) {
        return args.length == 0 ? Core.bundle.get(prefix + token) : Core.bundle.format(prefix + token, args);
    }

    private static boolean visible() {
        return state.isGame() && EbbMission.active() && !state.gameOver && ui.hudfrag.shown();
    }

    public static void install() {
        Events.on(WorldLoadEvent.class, e -> {
            selection = Core.settings.getString(follow, "");
            target = null;
        });
        Events.run(Trigger.drawOver, EbbGuide::drawField);
        ui.hudGroup.fill(t -> {
            t.name = "ebb-guide";
            t.visible(EbbGuide::visible);
            t.top();
            t.button(b -> {
                b.margin(9f);
                b.image(Icon.list).size(21f).color(Pal.accent).padRight(9f);
                b.label(EbbGuide::instruction).wrap().growX().left();
            }, Styles.grayt, () -> new EbbGuide().show()).name("ebb-targets")
                .width(410f).minHeight(44f).update(b -> {
                    float screen = Core.graphics.getWidth() / Scl.scl();
                    var cell = t.getCell(b);
                    float side = screen < 700f ? 110f : 185f;
                    float width = Math.max(154f, Math.min(440f, screen - 2 * side));
                    cell.width(width).padTop(screen < 460 ? 90f : 64f);
                });
        });
    }

    private static String instruction() {
        if (!visible()) return "";
        if (EbbMission.awaitingCore()) {
            target = null;
            return Core.bundle.get("detuned-string.fleet.await-core");
        }
        target = destination(EbbMission.open() ? selection : "F1");
        if (target == null) return text("free");
        int distance = player.dead() ? 0 : Math.round(player.unit().dst(target.wx(), target.wy()) / tilesize);
        String label = text("step." + target.action);
        if (target.action.equals("sample")) label = phase();
        if (distance > 6) label += "  [accent]" + text("distance", distance) + "[]";
        return label;
    }

    private static String phase() {
        float ticks = assimilation.elapsed();
        String stage = ticks < 120 ? "baseline" : ticks < 240 ? "contact" : ticks < 360 ? "mineral" : "team";
        return text("phase." + stage) + "  [accent]" + (int)(ticks / 60) + " / 8 s[]";
    }

    private static Stop destination(String choice) {
        return switch (choice) {
            case "F1" -> new Stop(assimilation.retained() ? "reset" : assimilation.running() ? "sample" :
                assimilation.canOperate(player) ? "press" : player.x > 378 * tilesize ? "flyWest" : "fly", 378, 115);
            case "F2" -> new Stop(wither.running() ? "wither" : "F2", 414, 115);
            case "course" -> course();
            case "A" -> {
                boolean upper = stocked(112,189,Items.thorium,24);
                if (upper && stocked(112,179,Items.thorium,24)) yield new Stop("split",119,179);
                if (carrying("thorium")) yield new Stop("charge",112,upper ? 179 : 189);
                yield new Stop("A",112,upper ? 175 : 185);
            }
            case "B" -> {
                var filter = world.build(319,131);
                yield filter != null && filter.config() == null ? new Stop("receive",317,131) : new Stop("B",319,131);
            }
            case "C" -> player.x >= 350 * tilesize && player.y > 185 * tilesize && player.y < 220 * tilesize
                ? new Stop("shield",364,197) : new Stop("C",346,197);
            case "D" -> world.build(344,273) != null && world.build(344,273).enabled
                ? new Stop("target",402,276) : new Stop("D",344,273);
            case "E" -> {
                var ship = Groups.unit.find(u -> u.team == Team.sharded && u.type == content.unit("detuned-string-wake"));
                if (ship != null) yield new Stop("ship",ship.tileX(),ship.tileY());
                yield state.rules.objectiveFlags.contains("ebb-trial-ship") ? new Stop("hangar",119,135) : new Stop("E",128,120);
            }
            default -> null;
        };
    }

    private static boolean at(int x, int y, String name) {
        return world.tile(x, y).block().name.equals(name);
    }

    private static boolean liquid(int x, int y, String name) {
        var b = world.build(x, y);
        return b != null && b.liquids != null && b.liquids.get(content.liquid("detuned-string-" + name)) > .01f;
    }

    private static boolean has(int x, int y, String name, int count) {
        return stocked(x,y,content.item("detuned-string-" + name),count);
    }

    private static boolean stocked(int x, int y, mindustry.type.Item item, int count) {
        var b = world.build(x, y);
        return b != null && b.items != null && b.items.get(item) >= count;
    }

    private static boolean carrying(String name) {
        if (player.dead() || player.unit().stack.amount == 0) return false;
        String item = player.unit().stack.item.name;
        return item.equals(name) || item.equals("detuned-string-" + name);
    }

    // These are the same observable milestones as the field instructor. No linear quest
    // cursor, so restoring a piece, skipping ahead or joining a teammate all work.
    private static Stop course() {
        if (!at(248,162,"core-shard")) {
            var vehicle = Groups.unit.find(u -> u.team == Team.sharded && u.type == content.unit("detuned-string-aleph"));
            if (vehicle != null) {
                if (player.unit() != vehicle) return new Stop("drive", vehicle.tileX(), vehicle.tileY());
                return new Stop("dock", 248, 162);
            }
            for (var core : Team.sharded.cores()) {
                if (core.tileX() != 238 || core.tileY() != 94) return new Stop("pack", core.tileX(), core.tileY());
            }
            return new Stop("recover", 248, 92);
        }
        if (liquid(251,177,"steam-water") && at(248,176,"detuned-string-phonon-transmitter")
            && world.build(248,176).rotation == 1) return new Stop("return", 248, 92);
        if (!stocked(248,174,Items.thorium,24)) {
            return carrying("thorium")
                ? new Stop("feed",248,174) : new Stop("fuel",245,168);
        }
        if (!at(245,173,"detuned-string-heat-exchanger")) return new Stop("heat",245,173);
        if (!liquid(243,177,"steam-water")) return new Stop("steam",243,177);
        if (!liquid(254,173,"liquid-doralian")) {
            if (carrying("doralia") || carrying("einsteinium")) return new Stop("melt",250,173);
            if (!has(250,173,"doralia",3)) {
                if (has(191,204,"doralia",3)) return new Stop("collect",191,204);
                if (at(195,201,"surge-wall")) return new Stop("irradiate",191,204);
                return new Stop("wall",195,201);
            }
            if (!has(250,173,"einsteinium",1)) return new Stop("metal",306,204);
            return new Stop("melt",250,173);
        }
        if (!at(190,241,"pulse-conduit") || world.build(190,241).rotation != 1) return new Stop("shaft",190,241);
        if (has(248,162,"myriad-alloy",4)) return new Stop("finish",248,176);
        if (carrying("myriad-alloy")) return new Stop("deposit",248,162);
        if (has(240,252,"myriad-alloy",4)) return new Stop("alloy",240,252);
        var furnace = world.build(240,244);
        if (furnace == null || furnace.items == null || furnace.items.get(Items.surgeAlloy) == 0)
            return carrying("surge-alloy")
                ? new Stop("quench",240,244) : new Stop("surge",257,238);
        return new Stop("watch",240,252);
    }

    private EbbGuide() {
        super(text("title"));
        shouldPause = true;
        addCloseButton();
        boolean wasOpen = EbbMission.open();
        rebuild();
        onResize(this::rebuild);
        update(() -> { if (!EbbMission.active() || state.isMenu() || wasOpen != EbbMission.open()) hide(); });
    }

    private void rebuild() {
        cont.clearChildren();
        boolean open = EbbMission.open();
        float width = Math.min(620f, Core.graphics.getWidth() / Scl.scl() - 48f);
        cont.add(text(open ? "clue" : "intro")).wrap().width(width).left().padBottom(8f).row();
        cont.pane(Styles.smallPane, rows -> {
            rows.top();
            for (String key : choices) {
                if (!open && !key.startsWith("F")) continue;
                Stop stop = destination(key);
                rows.button(b -> {
                    b.margin(9f);
                    b.table(t -> {
                        t.add(text("place." + key)).left().color(key.equals(selection) || !open && key.equals("F1")
                            ? Pal.accent : Color.white).row();
                        t.add(text("step." + stop.action)).wrap().width(width - 86f).color(Color.lightGray).left();
                    }).growX();
                    b.image(Icon.zoom).size(22f).padLeft(8f);
                }, Styles.grayt, () -> {
                    if (open) select(key);
                    hide();
                    control.input.panCamera(new Vec2(stop.wx(), stop.wy()));
                }).name("ebb-" + key).growX().padBottom(4f).row();
            }
            if (open) {
                rows.add(text("stocks")).wrap().width(width - 36).pad(8f).row();
                rows.button(text("stop"), () -> { select(""); hide(); }).name("ebb-stop").height(42f).growX();
            }
        }).width(width).growY().get().setScrollingDisabled(true,false);
    }

    private static void select(String key) {
        selection = key;
        Core.settings.put(follow, key);
    }

    private static void drawField() {
        if (!visible()) return;
        float z = Draw.z();
        Draw.z(Layer.overlayUI);
        if (Core.camera.position.dst(395 * tilesize,108 * tilesize) < Core.camera.width + 270f) {
            for (boolean right : new boolean[]{false,true}) {
                drawPlot(right);
                float x = (right ? 419 : 409) * tilesize;
                Draw.rect(content.unit("detuned-string-doralia-seed").fullIcon, x, 108 * tilesize, 14, 14);
                int hp = seedHealth(right);
                label((wither.elapsed() >= 60 ? "1 s   " : "") + hp + " HP", x, 104 * tilesize,
                    right && wither.enabled() ? Pal.remove : Pal.accent);
            }
        }
        if (target != null && !player.dead()) drawPointer();
        Draw.reset();
        Draw.z(z);
    }

    private static void drawPlot(boolean right) {
        var sample = plot(right);
        float x = (right ? 383 : 373) * tilesize, y = 108 * tilesize;
        Color owner = sample.owner().color;
        for (int i = -2; i <= 2; i++) for (int j = -2; j <= 2; j++) {
            float px = x + i * tilesize, py = y + j * tilesize;
            Draw.rect(Blocks.stone.fullIcon, px, py, 8, 8);
            if (Math.abs(i) <= 1 && j >= 0) Draw.rect(sample.ore().fullIcon, px, py, 8, 8);
            if (Math.abs(i) <= 1 && j == -1) {
                Draw.rect(Blocks.copperWall.fullIcon, px, py, 8, 8);
                Draw.color(owner);
                Fill.square(px, py, 1.4f, 45f);
                Draw.color();
            }
        }
        if (sample.crystal()) Draw.rect(content.block("detuned-string-activated-doralia").fullIcon, x, y, 9, 9);
        Draw.color(owner);
        Lines.stroke(.8f);
        Lines.rect(x - 20, y - 20, 40, 40);
        Draw.color();
        label(text(sample.ore() == Blocks.oreCopper ? "copper" : "doralia"), x, y + 29, Color.white);
        label(text(sample.owner() == Team.green ? "changed" : "original",sample.health()), x, y - 27, owner);
    }

    private static void label(String value, float x, float y, Color color) {
        Fonts.outline.draw(value,x,y,color,.24f,false,Align.center);
    }

    private static void drawPointer() {
        float x = target.wx(), y = target.wy();
        float pulse = Mathf.absin(6f, 2f);
        float cx = Core.camera.position.x, cy = Core.camera.position.y;
        float dx = x - cx, dy = y - cy;
        float scale = Math.max(Math.abs(dx) / (Core.camera.width * .39f), Math.abs(dy) / (Core.camera.height * .33f));
        if (scale > 1f) {
            float ax = cx + dx / scale, ay = cy + dy / scale;
            float angle = Angles.angle(dx, dy);
            float size = Core.camera.width / Core.graphics.getWidth() * Scl.scl();
            Draw.color(Color.black);
            Drawf.tri(ax, ay, 22 * size, (24 + pulse) * size, angle);
            Draw.color(Pal.accent);
            Drawf.tri(ax, ay, 16 * size, (22 + pulse) * size, angle);
            Draw.color();
        }
        if (!player.unit().within(x, y, 42f)) Drawf.arrow(player.x, player.y, x, y, 26 + pulse, 4f, Pal.accent);
        Drawf.dashCircle(x, y, 8f + pulse, Pal.accent);
        if (target.action.equals("sample")) {
            Lines.stroke(1.6f, Pal.accent);
            Lines.arc(x, y, 12f, assimilation.elapsed() / assimilation.duration, 90);
        }
    }
}
