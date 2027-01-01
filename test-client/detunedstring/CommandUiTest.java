package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.input.KeyCode;
import arc.math.geom.Vec2;
import arc.scene.Element;
import arc.scene.style.TextureRegionDrawable;
import arc.scene.ui.Image;
import arc.scene.ui.ImageButton;
import arc.scene.ui.Label;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.TextField;
import arc.scene.ui.Slider;
import arc.struct.Seq;
import mindustry.content.Items;
import mindustry.logic.LAccess;
import arc.scene.ui.layout.Table;
import arc.struct.StringMap;
import arc.util.Reflect;
import arc.util.ScreenUtils;
import arc.util.Strings;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.ai.UnitCommand;
import mindustry.ai.UnitStance;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.game.EventType;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.input.InputHandler;
import mindustry.ui.Styles;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.payloads.BuildPayload;
import mindustry.world.blocks.payloads.PayloadBlock.PayloadBlockBuild;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.meta.StatCat;
import mindustry.world.meta.StatUnit;

import static mindustry.Vars.*;

/** Exercises actual scene widgets and input handlers against the packaged mod, with no personal saves. */
public class CommandUiTest extends ClientLauncher {
    private static Fi dir;
    private int frame;
    private int releaseFrames;
    private int drivingFrames;
    private Building core, foundation, shard;
    private Unit mcv;
    private Building sender, receiver, secondReceiver, heat;
    private Team winner;
    private TurretBuild turret, other;
    private Table oldPanel;
    private ScrollPane pane;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        var cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 800;
        new SdlApplication(new CommandUiTest(), cfg);
    }

    private Table panel() {
        return Reflect.get(ui.hudfrag.blockfrag, "commandTable");
    }

    private void start() {
        require(mods.locateMod("detuned-string") != null, "mod missing");
        oldPanel = panel();
        Core.settings.put("commandmodehold", false);
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Command UI"));
        state.rules = new Rules();
        state.rules.canGameOver = false;
        world.loadGenerator(80, 80, tiles -> {
            for (int x = 0; x < 80; x++) for (int y = 0; y < 80; y++) {
                tiles.set(x, y, new Tile(x, y, Blocks.stone, Blocks.air, Blocks.air));
            }
            tiles.getn(24, 40).setBlock(Blocks.coreShard, Team.sharded);
            tiles.getn(40, 40).setBlock(Blocks.coreShard, Team.sharded);
            tiles.getn(45, 40).setBlock(Blocks.duo, Team.sharded);
            tiles.getn(45, 36).setBlock(Blocks.duo, Team.sharded);
            tiles.getn(50, 40).setBlock(Blocks.copperWall, Team.crux);
        });
        core = world.build(40, 40);
        turret = (TurretBuild)world.build(45, 40);
        other = (TurretBuild)world.build(45, 36);
        player.team(Team.sharded);
        logic.play();
        Time.setDeltaProvider(() -> 1f);
        ui.hudfrag.shown = true;
        Core.camera.position.set(320, 320);
    }

    private void select(Building... targets) {
        control.input.commandMode = true;
        control.input.commandBuildings.clear();
        for (Building b : targets) control.input.commandBuildings.add(b);
        Events.fire(EventType.Trigger.unitCommandChange);
    }

    private Vec2 center(Element element) {
        return element.localToStageCoordinates(new Vec2(element.getWidth() / 2, element.getHeight() / 2));
    }

    private ImageButton button(String id) {
        Element element = panel().find("detuned-string-" + id);
        require(element instanceof ImageButton && element.getWidth() == 50 && element.getHeight() == 50, "expected icon " + id);
        Vec2 p = center(element);
        Element hit = Core.scene.hit(p.x, p.y, true);
        require(hit != null && hit.isDescendantOf(element), "icon not clickable " + id);
        return (ImageButton)element;
    }

    private void click(Element element) {
        Vec2 p = Core.scene.getViewport().project(center(element));
        Core.scene.touchDown(Math.round(p.x), Math.round(p.y), 0, KeyCode.mouseLeft);
        Core.scene.touchUp(Math.round(p.x), Math.round(p.y), 0, KeyCode.mouseLeft);
    }

    private void commandTap(int x, int y) {
        Vec2 p = Core.camera.project(x * tilesize, y * tilesize);
        control.input.commandTap(p.x, p.y, false);
    }

    private void captureCore(int x, String name) {
        Vec2 p = Core.camera.project(x * tilesize, 40 * tilesize);
        ScreenUtils.saveScreenshot(dir.child(name + ".png"), Math.round(p.x) - 190, Math.round(p.y) - 112, 380, 224);
    }

    private float progressBarFill(int x) {
        float half = Blocks.coreShard.size * tilesize / 2f;
        Vec2 left = Core.camera.project(x * tilesize - half, 40 * tilesize - half - 2.1f).cpy();
        int width = Math.round(Core.camera.project(x * tilesize + half, 40 * tilesize).x - left.x);
        byte[] line = ScreenUtils.getFrameBufferPixels(Math.round(left.x), Math.round(left.y), width, 1, false);
        int filled = 0;
        for (int i = 0; i < line.length; i += 4) {
            if ((line[i + 1] & 255) > 175 && (line[i + 2] & 255) > 130) filled++;
        }
        return (float)filled / width;
    }

    private Unit findMcv() {
        return Groups.unit.find(u -> u.team == Team.sharded && u.type == content.unit("detuned-string-aleph"));
    }

    private void checkPacking(String name, boolean early) {
        require(core.isValid() && findMcv() == null, "vehicle appeared before the core finished packing");
        captureCore(core.tileX(), name);
        float fill = progressBarFill(core.tileX());
        require(early ? fill > 0.55f && fill < 0.92f : fill > 0.1f && fill < 0.45f,
            name + " expected a shrinking progress bar, fill=" + fill);
    }

    private void checkMode(String active) {
        for (String name : new String[]{"auto-focus", "force-attack", "hold-fire"}) {
            require(button(name).isChecked() == name.equals(active), "wrong check state for " + name);
        }
    }

    private void checkIcon(ImageButton button, String name) {
        var sprite = Core.atlas.find("detuned-string-mcv-" + name);
        require(sprite.found() && button.getImage().getDrawable() instanceof TextureRegionDrawable drawable
            && drawable.getRegion() == sprite && button.getImage().getWidth() == 32f, "wrong command icon " + name);
    }

    private void capture(String id) {
        int w = Math.round(panel().getWidth()) + 12;
        int h = Math.round(panel().getHeight()) + 12;
        ScreenUtils.saveScreenshot(dir.child(id + ".png"), Core.graphics.getWidth() - w, 0, w, h);
    }

    private void require(boolean result, String message) {
        if (!result) throw new AssertionError("frame " + frame + ": " + message);
    }

    private void checkRows() {
        Vec2 pack = center(button("pack-core"));
        for (String id : new String[]{"count-duo", "count-core-shard", "auto-focus", "force-attack", "hold-fire"}) {
            Element element = panel().find("detuned-string-" + id);
            require(element != null && Math.abs(center(element).y - pack.y) < 1f, "building row split at " + id);
        }
        require(button("pack-core").parent.getChildren().size == 4, "duplicate commands after HUD rebuild");
        if (control.input.selectedUnits.any()) {
            ImageButton nativeCommand = panel().find(e -> e instanceof ImageButton && e.name == null);
            require(nativeCommand != null && center(nativeCommand).y > pack.y + 49f, "native commands must stay above buildings");
            Element unitIcon = panel().find(e -> "stack amount".equals(e.name));
            require(unitIcon != null && center(unitIcon).y > center(nativeCommand).y, "unit count merged with buildings");
        }
    }

    private Table configTable() {
        return Reflect.get(control.input.config, "table");
    }

    private <T extends Element> T widget(String name) {
        T el = configTable().find(name);
        require(el != null && el.getWidth() > 0f, "missing configuration widget " + name);
        return el;
    }

    private void captureConfig(String name) {
        Table t = configTable();
        Vec2 p = Core.scene.getViewport().project(center(t));
        int w = Math.round(t.getWidth()) + 32, h = Math.round(t.getHeight()) + 32;
        ScreenUtils.saveScreenshot(dir.child(name + ".png"), Math.round(p.x) - w / 2, Math.round(p.y) - h / 2, w, h);
    }

    private Building modBlock(String name, int x, int y) {
        world.tile(x, y).setBlock(content.block("detuned-string-" + name), player.team(), 0);
        return world.build(x, y);
    }

    private Building entrance, exit;
    private Building portGate, beltOut;
    private BuildPayload cargo;
    private boolean intakeSeen, outputSeen, delivered;
    private Unit scout, passenger, rider, escort, bystander;
    private GateMove airMove, groundMove;
    private int expectedOperators, exitOperators;
    private static final int landingX = 60, landingY = 34;

    private final class GateMove {
        final Unit unit;
        final Vec2 goal, previous;
        boolean crossed;

        GateMove(Unit unit, int x, int y) {
            this.unit = unit;
            previous = new Vec2().set(unit);
            goal = new Vec2(x * tilesize, y * tilesize);
            InputHandler.commandUnits(player, new int[]{unit.id}, null, null, goal.cpy(), false, true);
            require(unit.command().currentCommand() == UnitCommand.moveCommand, "expected a normal move order");
        }

        void observe() throws Exception {
            require(unit.isAdded() && !unit.dead, "lost moving unit " + unit.type);
            if (!crossed && unit.within(exit, tilesize)) {
                require(previous.within(entrance, (entrance.block.size / 2f + 1f) * tilesize),
                    unit.type + " did not jump from the entrance, previous position " + previous);
                var ai = unit.command();
                require(ai.currentCommand() == UnitCommand.moveCommand && ai.targetPos != null && ai.targetPos.within(goal, 0.1f),
                    unit.type + " lost original order on arrival, target " + ai.targetPos);
                int side = (int)Math.ceil(unit.hitSize / tilesize);
                expectedOperators -= side * side;
                require(entrance.getClass().getField("energy").getFloat(entrance) < 29160f
                    && exit.getClass().getField("energy").getFloat(exit) == 29160f, "wrong gate paid jump energy");
                crossed = true;
            }
            previous.set(unit);
        }

        void checkArrival() {
            require(crossed && unit.within(goal, 2f * tilesize),
                unit.type + " failed to resume movement, crossed=" + crossed + " position=" + previous + " goal=" + goal);
        }
    }

    private void placeGates() throws Exception {
        for (Unit unit : Groups.unit.copy()) if (unit.type.name.startsWith("detuned-string-")) unit.remove();
        for (int x = 46; x < 76; x++) for (int y = 22; y < 62; y++) {
            int shore = x - 64 + Math.round(2f * arc.math.Mathf.sin(y / 3f));
            var floor = shore >= 3 ? Blocks.deepwater : shore >= 1 ? Blocks.water :
                shore == 0 ? Blocks.sand : (x - 60) * (x - 60) + (y - 35) * (y - 35) < 14
                    ? Blocks.grass : Blocks.moss;
            world.tile(x, y).setFloor(floor.asFloor());
            if (x < 58 && (x - 55) * (x - 55) + (y - 38) * (y - 38) < 7) world.tile(x, y).setOverlay(Blocks.oreCopper);
        }
        for (int x = 52; x < 64; x++) world.tile(x, 30).setBlock(Blocks.titaniumConveyor, player.team(), 0);
        for (int y = 31; y < 37; y++) world.tile(56, y).setBlock(Blocks.copperWall, player.team());
        world.tile(57, 32).setBlock(Blocks.salvo, player.team());
        world.tile(60, 38).setBlock(Blocks.salvo, player.team());
        world.tile(64, 48).setBlock(Blocks.swarmer, player.team());
        world.tile(64, 51).setBlock(Blocks.duo, player.team());
        entrance = modBlock("heavy-warp-gate", 20, 22);
        exit = modBlock("heavy-warp-gate", 58, 50);
        for (Building g : new Building[]{entrance, exit}) {
            g.items.add(content.item("detuned-string-entangle-operator"), 81);
            g.getClass().getField("energy").setFloat(g, 29160f);
        }
        scout = UnitTypes.flare.create(player.team());
        scout.set(landingX * tilesize, (landingY + 3) * tilesize);
        scout.add();
        player.unit().set(entrance.x, entrance.y - 27f);
        player.unit().vel.setZero();
        Core.camera.position.set(entrance);
        select(entrance);
    }

    private void gateFrame() {
        float angle = (frame - 850) * 1.7f;
        scout.set(landingX * tilesize + 24f * arc.math.Mathf.cosDeg(angle),
            landingY * tilesize + 16f * arc.math.Mathf.sinDeg(angle));
        scout.rotation = angle + 90f;
        if (frame >= 1090 && frame < 1180) {
            Core.camera.position.set(43 * tilesize, 25 * tilesize);
        } else if (frame >= 1180 && frame < 1250) {
            Core.camera.position.set(landingX * tilesize, landingY * tilesize);
        } else if (frame < 1329) {
            float phase = arc.math.Mathf.clamp((frame - 1029f) / 298f);
            Core.camera.position.set(entrance.x + 22f * arc.math.Mathf.sin(phase * (2f * arc.math.Mathf.pi)),
                entrance.y + 7f * (arc.math.Mathf.cos(phase * (2f * arc.math.Mathf.pi)) - 1f));
        }
        if (Boolean.getBoolean("detuned.record") && frame >= 927 && frame < 1371 && (frame - 927) % 3 == 0)
            capturePortal("portal-%03d".formatted((frame - 927) / 3));
    }

    private void capturePortal(String name) {
        ScreenUtils.saveScreenshot(dir.child(name + ".png"), Core.graphics.getWidth() / 2 - 290,
            Core.graphics.getHeight() / 2 - 208, 580, 416);
    }

    private Building belt(int x, int y, int rotation) {
        world.tile(x, y).setBlock(Blocks.payloadConveyor, player.team(), rotation);
        return world.build(x, y);
    }

    private void checkPorts(Building gate, int mask) throws Exception {
        int ports = (int)gate.getClass().getMethod("payloadPorts").invoke(gate);
        require(ports == mask, "gate ports " + ports + ", expected " + mask);
    }

    private void observeTransfer() {
        if (!intakeSeen && entrance.getPayload() == cargo && ((PayloadBlockBuild<?>)entrance).payVector.len() < 24f) {
            capturePortal("gate-intake");
            intakeSeen = true;
        }
        if (exit.getPayload() == cargo) {
            Core.camera.position.set(exit);
            if (!outputSeen && ((PayloadBlockBuild<?>)exit).payVector.len() > 17f) {
                capturePortal("gate-output");
                outputSeen = true;
            }
        }
        if (beltOut.getPayload() == cargo) delivered = true;
    }

    private void checkGateInfo(String filename) throws ReflectiveOperationException {
        var gate = filename.endsWith("-standard") ? "warp-gate" : "heavy-warp-gate";
        var block = content.block("detuned-string-" + gate);
        require(tree.get("sounds/as-gate-out.ogg").exists() && tree.get("sounds/as-gate-in.ogg").exists()
            && block.getClass().getField("sendSound").get(block) == tree.loadSound("as-gate-out")
            && block.getClass().getField("arrivalSound").get(block) == tree.loadSound("as-gate-in"),
            "missing native warp gate sound assets");
        Table price = pane.find("detuned-string-warp-cost");
        require(price != null && price.getHeight() <= 36f, "missing single-line gate price");
        var icon = content.item("detuned-string-entangle-operator").uiIcon;
        Image item = price.find(e -> e instanceof Image image && image.getDrawable() instanceof TextureRegionDrawable d
            && d.getRegion() == icon);
        Label amount = price.find("stack amount");
        Label power = price.find(e -> e instanceof Label l && (StatUnit.powerUnits.icon + " 360").contentEquals(l.getText()));
        Label volume = price.find(e -> e instanceof Label l && "/单位体积".contentEquals(l.getText()));
        require(item != null && amount != null && "1".contentEquals(amount.getText()) && power != null && volume != null,
            "missing operator stack, power glyph or volume unit");
        require(center(item).x < center(power).x && center(power).x < center(volume).x
            && Math.abs(center(item).y - center(volume).y) < 2f, "misaligned warp cost");
        require(pane.find(e -> e instanceof Label l && (l.getText().toString().contains("算子 360")
            || l.getText().toString().contains("前摇") || l.getText().toString().contains("预览维持"))) == null,
            "extra instructions in warp database");
        ScreenUtils.saveScreenshot(dir.child(filename + ".png"));
        int x = Math.round(center(item).x) - 118, y = Math.round(center(item).y) - 28;
        ScreenUtils.saveScreenshot(dir.child(filename + "-price.png"), x, y, 309, 64);
    }

    private void checkStats() {
        String[] processors = {"micro-processor", "logic-processor", "hyper-processor", "detuned-string-quantum-processor"};
        String[] rates = {"7.17", "14.50", "21.67", "27.33"};
        float y = Float.MAX_VALUE;
        for (int i = 0; i < processors.length; i++) {
            LogicBlock block = (LogicBlock)content.block(processors[i]);
            String ips = block.instructionsPerTick * 60 + " IPS";
            Label label = pane.find(e -> e instanceof Label l && ips.contentEquals(l.getText()));
            require(label != null && center(label).y < y, "missing or unordered processor " + ips);
            y = center(label).y;
            Table row = (Table)label.parent.parent;
            String rate = rates[i];
            Label output = row.find(e -> e instanceof Label l && l.getText().toString().contains(rate));
            require(row.getBackground() == Styles.grayPanel && output != null && center(output).x > center(label).x,
                "wrong processor rate or layout at " + ips);
        }
        require(pane.find(e -> e instanceof Label l && l.getText().toString().contains("IPS / 60")) != null, "missing IPS formula");
        require(pane.find(e -> e instanceof Label l && l.getText().toString().toLowerCase().contains("ipt")) == null, "stale IPT");
        Label category = pane.find(e -> e instanceof Label l && StatCat.crafting.localized().equals(Strings.stripColors(l.getText())));
        Label challenge = pane.find(e -> e instanceof Label l && l.getText().toString().contains("== target"));
        require(category != null && challenge != null, "missing crafting or challenge section");
        int top = Math.round(center(category).y + category.getHeight() / 2) - 1;
        int bottom = Math.round(challenge.parent.localToStageCoordinates(new Vec2()).y) - 10;
        int x = Math.round(pane.localToStageCoordinates(new Vec2()).x);
        ScreenUtils.saveScreenshot(dir.child("operator.png"), x, bottom, (int)pane.getWidth(), top - bottom);
        ScreenUtils.saveScreenshot(dir.child("operator-full.png"));
    }

    // The testMcvAlerts task uses the regular HUD and a fixed game-time step.
    private void mcvAlerts() {
        if (frame == 8) {
            start();
            Core.settings.put("fpscap", 60);
            Core.settings.put("screenshake", 0);
        }
        if (frame >= 8 && frame <= 20 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
        if (frame < 24) return;
        Label alert = ui.hudGroup.find("detuned-string-mcv-alert");
        require(alert != null && alert.isDescendantOf(ui.hudGroup.<Element>find("coreinfo")), "missing core HUD row");
        var row = (arc.scene.ui.layout.Collapser)alert.parent.parent;
        switch (frame) {
            case 24 -> {
                var type = content.unit("detuned-string-aleph");
                Unit enemy = type.spawn(Team.crux, 500, 400);
                enemy.rawDamage(20f);
                enemy.kill();
                mcv = type.spawn(player.team(), 260, 260);
                mcv.shield = 100f;
                mcv.rawDamage(10f);
                mcv.shield = 0f;
            }
            case 34 -> {
                require(row.isCollapsed(), "enemy destruction or shield-only hit triggered an alert");
                mcv.rawDamage(30f);
                Events.fire(EventType.Trigger.teamCoreDamage);
            }
            case 62 -> {
                require(!row.isCollapsed() && alert.getText().toString().equals(Core.bundle.get("ui.detuned-string-mcv-attack")),
                    "missing attack warning");
                ScreenUtils.saveScreenshot(dir.child("mcv-attack.png"));
                mcv.set(224f, 264f);
                click(alert);
                require(Core.camera.position.within(mcv, 0.1f), "alert did not follow the vehicle");
                world.tile(24, 40).setAir();
                world.tile(40, 40).setAir();
            }
            case 85 -> {
                require(player.team().cores().isEmpty() && !row.isCollapsed(), "last mobile core lost its warning");
                arc.struct.ObjectIntMap<mindustry.type.Item> cargo = Reflect.get(mcv, "carriedItems");
                cargo.put(Items.copper, 37);
                mcv.rawDamage(mcv.health + 10f);
                require(!mcv.isAdded() && cargo.isEmpty(), "vehicle or its cargo survived");
            }
            case 112 -> {
                require(!row.isCollapsed() && alert.getText().toString().contains("37"), "destroyed cargo not reported");
                ScreenUtils.saveScreenshot(dir.child("mcv-destroyed.png"));
                Core.camera.position.set(320f, 320f);
                click(alert);
                require(Core.camera.position.within(224f, 264f, 0.1f), "lost destruction location");
            }
            case 351 -> {
                require(row.isCollapsed(), "HUD warning did not expire");
                System.out.println("[PASS] Friendly MCV attack, last core, tracking, destruction, cargo and expiry");
                System.exit(0);
            }
        }
    }

    @Override
    public void update() {
        try {
            super.update();
            if (!clientLoaded) return;
            if (Boolean.getBoolean("detuned.mcvAlerts")) {
                frame++;
                mcvAlerts();
                return;
            }
            // Arc's visual press lasts a fixed wall-clock interval, even with vSync disabled.
            // Capture the restored automatic state after the momentary press has faded.
            if (frame == 38 && button("auto-focus").isPressed()) {
                require(++releaseFrames < 600, "focus button stayed pressed");
                return;
            }
            if (frame == 168 && !mcv.within(38 * tilesize, 40 * tilesize, 0.01f)) {
                require(mcv.isAdded() && ++drivingFrames < 200, "MCV failed to drive onto the blueprint");
                return;
            }
            frame++;
            if (frame >= 817 && frame < 1375) gateFrame();
            if (frame >= 1425 && frame <= 1796) {
                Core.camera.position.set(43 * tilesize, 25 * tilesize);
                if (Boolean.getBoolean("detuned.record") && frame >= 1437 && frame <= 1794 && (frame - 1437) % 3 == 0) {
                    ScreenUtils.saveScreenshot(dir.child("ground-%03d.png".formatted((frame - 1437) / 3)),
                        Core.graphics.getWidth() / 2 - 492, Core.graphics.getHeight() / 2 - 143, 952, 366);
                }
            }
            if (frame > 2120 && frame <= 2150) Core.camera.position.set(portGate);
            if (frame > 2150 && frame <= 2380 && !outputSeen) Core.camera.position.set(entrance);
            if (frame > 2170 && frame <= 2380) observeTransfer();
            if (frame > 1872 && frame <= 2120) {
                airMove.observe();
                groundMove.observe();
                var operator = content.item("detuned-string-entangle-operator");
                require(entrance.items.get(operator) == expectedOperators && exit.items.get(operator) == exitOperators,
                    "automatic jump operator charge, expected " + expectedOperators + "/" + exitOperators
                        + ", got " + entrance.items.get(operator) + "/" + exit.items.get(operator));
            }
            if (Boolean.getBoolean("detuned.record") && frame >= 393 && frame < 591 && (frame - 393) % 3 == 0) {
                Vec2 p = Core.camera.project(mcv.x, mcv.y);
                ScreenUtils.saveScreenshot(dir.child("build-%03d.png".formatted((frame - 393) / 3)),
                    Math.round(p.x) - 190, Math.round(p.y) - 112, 380, 224);
            }
            if (frame >= 8 && frame <= 20 && Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
            // Allow normal game frames between clicks for scene layout, input processing and checked states.
            switch (frame) {
                case 8 -> start();
                case 24 -> select(turret);
                case 27 -> {
                    checkMode(null);
                    capture("auto-before");
                    click(button("auto-focus"));
                }
                case 31 -> {
                    checkMode("auto-focus");
                    commandTap(50, 40);
                    require(turret.target == world.build(50, 40) && turret.logicShooting, "focus did not target the wall");
                }
                case 35 -> {
                    checkMode("auto-focus");
                    capture("focus");
                    click(button("auto-focus"));
                }
                case 40 -> {
                    require(panel() != oldPanel && panel().find("detuned-string-pack-core") == null, "wrong panel after load");
                    checkMode(null);
                    require(!turret.logicControlled() && turret.target == null, "focus did not release");
                    capture("turret");
                    click(button("force-attack"));
                }
                case 43 -> {
                    checkMode("force-attack");
                    commandTap(49, 38);
                    require(turret.logicShooting, "expected force attack");
                    click(button("force-attack"));
                }
                case 46 -> {
                    checkMode(null);
                    require(!turret.logicControlled(), "force attack did not release");
                    click(button("hold-fire"));
                }
                case 50 -> {
                    checkMode("hold-fire");
                    require(turret.logicControlled() && !turret.logicShooting, "hold did not reach turret");
                    control.input.commandBuildings.add(other); // no unitCommandChange event
                }
                case 55 -> {
                    checkMode(null);
                    click(button("hold-fire"));
                }
                case 60 -> {
                    checkMode("hold-fire");
                    require(other.logicControlled() && !other.logicShooting, "group hold did not reach second turret");
                    capture("hold-fire");
                    click(button("hold-fire"));
                }
                case 65 -> {
                    checkMode(null);
                    require(!turret.logicControlled() && !other.logicControlled(), "hold did not release");
                    select(turret, core);
                }
                case 68 -> click(button("force-attack"));
                case 70 -> {
                    checkRows();
                    commandTap(49, 38);
                    require(core.isValid() && control.input.commandBuildings.size == 2 && turret.logicShooting
                        && turret.targetPos.within(49 * tilesize, 38 * tilesize, 0.5f), "mixed building order packed core or skipped turret");
                    capture("buildings");
                    click(panel().find("detuned-string-count-core-shard"));
                }
                case 75 -> {
                    require(panel().find("detuned-string-hold-fire") == null, "building filter failed");
                    checkIcon(button("pack-core"), "pack");
                    capture("core");
                    control.input.selectedUnits.add(UnitTypes.flare.spawn(Team.sharded, 320f, 355f));
                    select(core);
                    commandTap(33, 32);
                    require(core.isValid() && control.input.selectedUnits.first().command().targetPos != null,
                        "core + unit tap packed core or skipped unit");
                    select(core, turret);
                }
                case 83 -> {
                    checkRows();
                    commandTap(48, 39);
                    require(core.isValid() && control.input.commandBuildings.contains(core), "unit + turret + core tap packed core");
                    capture("mixed");
                    oldPanel = panel();
                    ui.hudfrag.blockfrag.rebuild();
                }
                case 92 -> {
                    require(panel() != oldPanel, "expected a replacement HUD");
                    checkRows();
                    click(button("hold-fire"));
                }
                case 97 -> {
                    checkMode("hold-fire");
                    require(!control.input.selectedUnits.first().command().hasStance(UnitStance.holdFire),
                        "holding turrets must not change the selected unit's stance");
                    capture("rebuilt");
                    click(button("auto-focus"));
                }
                case 102 -> {
                    checkMode("auto-focus");
                    select();
                }
                case 107 -> {
                    require(panel().find("detuned-string-pack-core") == null && panel().find(e -> e instanceof ImageButton) != null,
                        "native unit controls missing after deselecting buildings");
                    control.input.selectedUnits.clear();
                    select(core, turret); // The explicit pack button still works in a mixed selection.
                }
                case 115 -> {
                    require(core.isValid() && findMcv() == null, "mixed taps must not schedule a delayed pack");
                    click(button("pack-core"));
                }
                case 123 -> checkPacking("pack-button-early", true);
                case 137 -> checkPacking("pack-button-late", false);
                case 144 -> require(core.isValid() && findMcv() == null, "button packed early");
                case 145 -> {
                    require(!core.isValid() && Team.sharded.cores().size == 1, "pack button did not pack the selected core");
                    mcv = findMcv();
                    require(mcv != null && mcv.command().targetPos == null, "button should pack in place");
                    require(control.input.selectedUnits.isEmpty() && control.input.commandBuildings.contains(turret),
                        "explicit pack replaced the mixed selection");
                }
                case 153 -> {
                    require(mcv.within(40 * tilesize, 40 * tilesize, 0.01f), "button moved the vehicle");
                    control.input.selectedUnits.add(mcv);
                    select(world.build(24, 40), turret);
                }
                case 160 -> {
                    var deploy = content.unitCommand("detuned-string-mcv-deploy");
                    ImageButton icon = panel().find(e -> e instanceof ImageButton b && b.getImage().getDrawable() == deploy.getIcon());
                    require(icon != null, "deploy action missing from native command row");
                    checkIcon(icon, "deploy");
                    checkIcon(button("pack-core"), "pack");
                    click(icon);
                }
                case 168 -> {
                    require(mcv.command().currentCommand() == content.unitCommand("detuned-string-mcv-deploy")
                        && mcv.command().targetPos == null, "deploy icon must enter blueprint placement");
                    capture("mcv-commands");
                    Vec2 p = Core.camera.project(38 * tilesize, 40 * tilesize);
                    var placement = Core.input.getInputProcessors().find(proc ->
                        proc.getClass().getName().startsWith("detunedstring.input.McvDeployPlacement"));
                    require(placement != null && placement.touchDown(Math.round(p.x), Math.round(p.y), 0, KeyCode.mouseLeft),
                        "blueprint click was not handled");
                    require(mcv.command().targetPos != null && mcv.command().targetPos.within(38 * tilesize, 40 * tilesize, 0.5f),
                        "wrong blueprint position");
                    control.input.selectedUnits.clear();
                    select();
                }
                case 175 -> {
                    require(panel().find(e -> e instanceof ImageButton) == null, "commands leaked into empty selection");
                    System.out.println("[PASS] Native command rows, group toggles, filtering, HUD rebuild, pack and deploy icons");
                }
                case 184 -> {
                    require(drivingFrames > 5 && mcv.vel.isZero() && mcv.within(38 * tilesize, 40 * tilesize, 0.01f),
                        "expected a stationary MCV centered on the blueprint before charging");
                    captureCore(38, "deploy-early");
                    float fill = progressBarFill(38);
                    require(fill > 0.1f && fill < 0.45f, "missing early deploy animation, fill=" + fill);
                }
                case 212 -> {
                    captureCore(38, "deploy-late");
                    float fill = progressBarFill(38);
                    require(fill > 0.55f && fill < 0.90f, "deploy animation did not advance, fill=" + fill);
                }
                case 240 -> {
                    core = world.build(38, 40);
                    require(core != null && core.block == Blocks.coreShard && !mcv.isAdded(), "command deployment did not complete");
                    captureCore(38, "deploy-done");
                }
                case 260 -> {
                    select(core);
                    commandTap(32, 40);
                    select(); // Packing must finish even after changing selection.
                }
                case 268 -> checkPacking("pack-rally-early", true);
                case 282 -> checkPacking("pack-rally-late", false);
                case 289 -> require(core.isValid() && findMcv() == null, "rally packed early");
                case 290 -> {
                    require(!core.isValid() && Team.sharded.cores().size == 1, "core-only rally tap must still pack");
                    mcv = findMcv();
                    require(mcv != null && mcv.command().targetPos != null
                        && mcv.command().targetPos.within(32 * tilesize, 40 * tilesize, 0.5f), "packed MCV lost rally point");
                    require(control.input.selectedUnits.isEmpty(), "rally reclaimed a cleared selection");
                }
                case 312 -> {
                    require(mcv.x < 37 * tilesize, "packed MCV did not start moving to the rally");
                    captureCore(36, "pack-rally-moving");
                    System.out.println("[PASS] Button and rally both animate for 30 ticks, only the rally then moves");
                }
                case 360 -> {
                    world.tile(30, 28).setBlock(Blocks.coreFoundation, Team.sharded);
                    world.tile(40, 28).setBlock(Blocks.coreShard, Team.sharded);
                    foundation = world.build(30, 28);
                    shard = world.build(40, 28);
                    select(foundation, shard);
                    commandTap(36, 34);
                }
                case 374 -> commandTap(36, 32);
                case 389 -> require(foundation.isValid() && shard.isValid() && control.input.selectedUnits.isEmpty(),
                    "group rally packed or selected an MCV early");
                case 390 -> {
                    require(!foundation.isValid() && !shard.isValid() && Team.sharded.cores().size == 1,
                        "selecting multiple tiers of cores must allow rallying both");
                    var selected = control.input.selectedUnits;
                    require(control.input.commandMode && control.input.commandBuildings.isEmpty() && selected.size == 2
                        && !selected.contains(mcv, true) && selected.contains(u -> u.type == content.unit("detuned-string-aleph"))
                        && selected.contains(u -> u.type == content.unit("detuned-string-bet")),
                        "rally must select exactly the two replacement MCVs");
                    require(selected.allMatch(u -> u.command().targetPos != null
                        && u.command().targetPos.within(36 * tilesize, 32 * tilesize, .5f)), "rally lost retargeted waypoint");
                    System.out.println("[PASS] Group rally transfers only its replacement MCVs and respects deselection");
                    System.out.println("[PASS] Core-only rally, mixed ground commands and turret cancellation");
                    System.out.println("[PASS] Drove to center in " + drivingFrames + " frames, rendered progress bar and deployed");
                    selected.clear();
                    select();
                    control.input.commandMode = false;
                    control.input.controlledType = null;
                    mcv = Groups.unit.find(u -> u.type == content.unit("detuned-string-bet") && u.team == player.team());
                    require(mcv != null && !player.dead(), "missing packed foundation or initial player unit");
                    player.unit().kill();
                    player.deathTimer = 0f;
                }
                case 422, 484, 541 -> {
                    require(player.dead(), "spawned during construction");
                    Vec2 p = Core.camera.project(mcv.x, mcv.y);
                    ScreenUtils.saveScreenshot(dir.child("mcv-build-" + frame + ".png"), Math.round(p.x) - 190, Math.round(p.y) - 112, 380, 224);
                }
                case 554 -> {
                    mcv.command().commandPosition(new Vec2(46 * tilesize, 30 * tilesize));
                }
                case 569 -> require(player.dead(), "respawn took less than three seconds");
                case 571 -> {
                    require(!player.dead() && player.unit().type == ((CoreBlock)Blocks.coreFoundation).unitType
                        && player.unit().spawnedByCore && player.unit().within(mcv, 12f) && mcv.isCommandable(),
                        "player did not respawn from the moving foundation MCV");
                }
                case 576 -> {
                    Vec2 center = Core.camera.project(mcv.x, mcv.y);
                    ScreenUtils.saveScreenshot(dir.child("mcv-respawn.png"), Math.round(center.x) - 190, Math.round(center.y) - 112, 380, 224);
                    System.out.println("[PASS] Player death and respawn at a moving MCV in the desktop client");
                    ui.content.show(content.block("detuned-string-operator-synthesizer"));
                }
                case 611 -> {
                    pane = ui.content.cont.find(e -> e instanceof ScrollPane);
                    pane.setScrollPercentY(1f);
                    pane.updateVisualScroll();
                }
                case 622 -> {
                    checkStats();
                    System.out.println("[PASS] Four operator output rows, native IPS values and rates");
                    ui.content.hide(null);
                    Core.camera.position.set(320f, 320f);
                    player.unit().set(320f, 292f);
                    player.unit().vel.setZero();
                }
                case 630 -> {
                    var excluded = modBlock("annealing", 28, 46);
                    other.control(LAccess.shoot, 52, 40, 0, 0);
                    select(excluded, turret, other);
                    require(control.input.commandBuildings.size == 1 && control.input.commandBuildings.first() == turret,
                        "RTS selected excluded turrets");
                    control.input.commandBuildings.clear();
                    control.input.commandBuildings.addAll(Seq.with(other, excluded, turret));
                    require(control.input.commandBuildings.size == 1, "box selection accepted excluded turret");
                    select();
                    control.input.commandMode = false;
                    sender = modBlock("entangle-anchor", 36, 39);
                    receiver = modBlock("entangle-vault", 44, 41);
                    secondReceiver = modBlock("entangle-vault", 45, 35);
                    control.input.config.showConfig(sender);
                }
                case 645 -> {
                    require(sender.onConfigureBuildTapped(receiver), "opening sender edited a link");
                    captureConfig("entangle-auto");
                    click(widget("entangle-direct"));
                }
                case 652 -> {
                    require(!sender.onConfigureBuildTapped(receiver) && !sender.onConfigureBuildTapped(secondReceiver),
                        "direct mode did not link both receivers");
                    require(configTable().find("entangle-item-copper") == null, "sender has item filter");
                }
                case 659 -> {
                    captureConfig("entangle-direct");
                    control.input.config.showConfig(receiver);
                }
                case 669 -> {
                    require(configTable().find("entangle-item-detuned-string-entangle-operator") == null, "operator is cargo");
                    click(widget("entangle-item-copper"));
                    click(widget("entangle-item-lead"));
                }
                case 678 -> {
                    require(((ImageButton)widget("entangle-item-copper")).isChecked()
                        && ((ImageButton)widget("entangle-item-lead")).isChecked(), "multi-selection did not stick");
                    captureConfig("entangle-filter");
                    click(widget("entangle-item-lead"));
                }
                case 683 -> {
                    require(receiver.config() == Items.copper, "deselection lost copper");
                    click(widget("entangle-clear"));
                }
                case 686 -> {
                    require(receiver.config() == null, "filter not cleared");
                    control.input.config.hideConfig();
                }
                case 694 -> {
                    sender.items.set(Items.copper, 60);
                    var op = content.item("detuned-string-entangle-operator");
                    receiver.items.set(op, 32);
                    secondReceiver.items.set(op, 30);
                }
                case 697 -> {
                    require(receiver.items.get(Items.copper) + secondReceiver.items.get(Items.copper) == 60,
                        "clearing filter also cleared routes");
                    Vec2 p = Core.camera.project(41 * tilesize, 38 * tilesize);
                    ScreenUtils.saveScreenshot(dir.child("entangle-world.png"), Math.round(p.x) - 268, Math.round(p.y) - 190, 536, 380);
                }
                case 712 -> {
                    Vec2 p = Core.camera.project(41 * tilesize, 38 * tilesize);
                    ScreenUtils.saveScreenshot(dir.child("entangle-idle.png"), Math.round(p.x) - 268, Math.round(p.y) - 190, 536, 380);
                    control.input.config.showConfig(receiver);
                }
                case 719 -> click(widget("entangle-direct"));
                case 723 -> {
                    require(!receiver.onConfigureBuildTapped(sender), "reverse unlink rejected");
                    control.input.config.showConfig(sender);
                }
                case 730 -> click(widget("entangle-auto"));
                case 738 -> click(widget("entangle-confirm"));
                case 745 -> {
                    require(sender.config() == null && receiver.config() == null, "reset introduced a filter");
                    System.out.println("[PASS] Native logistics configuration, two-way linking, filtering and automatic reset");
                    control.input.config.hideConfig();
                    heat = modBlock("infinite-heat-releaser", 38, 40);
                    heat.liquids.add(content.liquid("detuned-string-steam-water"), 600);
                    control.input.config.showConfig(heat);
                }
                case 759 -> {
                    require(heat.sense(LAccess.config) < 0 && heat.sense(LAccess.heat) == 0, "no-consumer fallback");
                    modBlock("heat-exchanger", 39, 40);
                }
                case 767 -> {
                    require(heat.sense(LAccess.heat) > 0 && heat.sense(LAccess.config) < 0, "auto follow did not respond");
                    captureConfig("heat-auto");
                    click(widget("heat-manual"));
                }
                case 779 -> {
                    TextField f = widget("heat-input");
                    f.setText("401");
                    require(!f.isValid(), "accepted excessive heat");
                    f.setText("27.125");
                    require(f.isValid(), "rejected decimal heat");
                    click(widget("heat-apply"));
                }
                case 790 -> {
                    require(heat.sense(LAccess.config) == 27.125, "slider rounded exact input");
                    captureConfig("heat-manual");
                    click(widget("heat-step-1"));
                }
                case 798 -> {
                    require(heat.sense(LAccess.config) == 28.125, "increment lost precision");
                    heat.control(LAccess.config, 42.5, 0, 0, 0);
                }
                case 806 -> {
                    heat.liquids.add(content.liquid("detuned-string-steam-water"), 500);
                    require(((TextField)widget("heat-input")).getText().equals("42.5")
                        && ((Slider)widget("heat-slider")).getValue() == 42.5f, "UI did not follow logic config");
                    click(widget("heat-auto"));
                }
                case 816 -> {
                    require(heat.sense(LAccess.config) == -1 && heat.sense(LAccess.heat) > 0,
                        "auto mode, config=" + heat.sense(LAccess.config) + " heat=" + heat.sense(LAccess.heat));
                    System.out.println("[PASS] Exact heat entry, limits, increments, logic refresh and automatic follow");
                    control.input.config.hideConfig();
                    placeGates();
                }
                case 824 -> commandTap(58, 50);
                case 833 -> {
                    require(entrance.config() != null && exit.config() != null, "gate command not reciprocal");
                    require(panel().find("detuned-string-warp-batch") == null, "batch button on instant gate");
                    capture("gate-commands");
                    click(button("warp-clear"));
                }
                case 840 -> {
                    require(entrance.config() == null && exit.config() == null, "unpair button failed");
                    commandTap(58, 50);
                    select();
                    control.input.commandMode = false;
                }
                case 850 -> {
                    require(!(boolean)entrance.getClass().getMethod("previewActive").invoke(entrance)
                        && !entrance.canControlSelect(player.unit()), "unpowered gate open");
                    capturePortal("gate-idle");
                    for (Building g : new Building[]{entrance, exit}) {
                        world.tile(g.tileX(), g.tileY() + 9).setBlock(Blocks.powerSource, player.team());
                        Building source = world.build(g.tileX(), g.tileY() + 9);
                        if (!source.power.links.contains(g.pos())) source.configure(g.pos());
                        require(source.power.graph == g.power.graph, "no grid link");
                    }
                }
                case 886 -> {
                    require((boolean)entrance.getClass().getMethod("previewActive").invoke(entrance)
                        && !entrance.canControlSelect(player.unit()), "opening should delay entry");
                    capturePortal("gate-opening");
                }
                case 923 -> {
                    capturePortal("gate-paired");
                    passenger = UnitTypes.flare.spawn(player.team(), entrance);
                    passenger.command().command = UnitCommand.enterPayloadCommand;
                    require(entrance.canControlSelect(passenger), "AI cannot enter via its own command");
                    passenger.command().updateUnit();
                    require(passenger.isAdded() && passenger.within(exit, 0.1f), "paired jump was not instant");
                }
                case 930 -> {
                    for (Building gate : new Building[]{entrance, exit})
                        require((boolean)gate.getClass().getMethod("previewActive").invoke(gate), "missing two-way aperture");
                    select(entrance, turret);
                    commandTap(60, 34);
                    require(exit.config() != null, "mixed RTS order changed an existing pair");
                    select(entrance);
                    commandTap(landingX, landingY);
                    select();
                    control.input.commandMode = false;
                }
                case 935 -> {
                    require(exit.config() == null && entrance.config() != null, "ground command left a stale reverse link");
                    var tap = mindustry.input.InputHandler.class.getDeclaredMethod("tileTapped", Building.class);
                    tap.setAccessible(true);
                    tap.invoke(control.input, entrance);
                    require(!control.input.config.isShown() && Reflect.get(control.input.inv, "build") != entrance,
                        "clicking a loaded gate opened a panel");
                }
                case 952 -> {
                    require(!entrance.canControlSelect(player.unit()) && (boolean)entrance.getClass().getMethod("previewActive").invoke(entrance)
                        && (int)entrance.getClass().getMethod("previewOperators").invoke(entrance) == 4, "idle preview or incorrect price");
                    capturePortal("gate-ground-opening");
                    entrance.items.set(content.item("detuned-string-entangle-operator"), 2);
                }
                case 971 -> {
                    capturePortal("gate-short");
                    entrance.items.set(content.item("detuned-string-entangle-operator"), 81);
                }
                case 1029 -> {
                    require(entrance.canControlSelect(player.unit()), "cannot pilot through gate");
                    player.unit().addItem(Items.blastCompound, 4);
                    mindustry.input.InputHandler.unitBuildingControlSelect(player.unit(), entrance);
                }
                case 1084 -> {
                    require((boolean)entrance.getClass().getMethod("previewActive").invoke(entrance)
                        && (int)entrance.getClass().getMethod("previewOperators").invoke(entrance) == 4,
                        "warmup should show an active view and a fixed cost");
                    capturePortal("gate-windup");
                }
                case 1090 -> renderer.setScale(2f);
                case 1160 -> {
                    require(entrance.getClass().getField("windup").getFloat(entrance) == 131f,
                        "heavy gate did not retain the charge after 90 ticks");
                    ScreenUtils.saveScreenshot(dir.child("gate-guide.png"), Core.graphics.getWidth() / 2 - 492,
                        Core.graphics.getHeight() / 2 - 143, 952, 366);
                }
                case 1180 -> renderer.setScale(4f);
                case 1236 -> {
                    require(Math.abs(Core.camera.position.x - entrance.x) > Core.camera.width / 2f + 50f,
                        "entrance still visible during remote target check");
                    capturePortal("gate-landing");
                }
                case 1300 -> capturePortal("gate-charged");
                case 1328 -> require(player.unit().within(entrance, 40f) && player.unit().stack.amount == 4,
                    "early departure or inventory loss");
                case 1330 -> {
                    require(player.unit().within(landingX * tilesize, landingY * tilesize, 2f)
                        && Core.camera.position.within(player.unit(), 6f), "player camera did not follow jump");
                    capturePortal("gate-arrival");
                    System.out.println("[PASS] RTS two-way gate, detach, mixed selection, live ground preview and local camera follow");
                }
                case 1342 -> capturePortal("gate-impact");
                case 1363 -> {
                    var damage = content.statusEffect("detuned-string-warp-damage");
                    require(damage.uiIcon.found() && Core.atlas.find("detuned-string-warp-damage").found()
                        && !player.unit().hasItem() && player.unit().healthMultiplier == 0.3f
                        && player.unit().reloadMultiplier == 0f && !player.unit().canShoot()
                        && player.unit().hasEffect(damage) && player.unit().hasEffect(content.statusEffect("detuned-string-daze")),
                        "incorrect warp modifiers, inventory, daze or damage icon");
                    capturePortal("gate-injury-arrival");
                }
                case 1376 -> {
                    require((boolean)entrance.getClass().getMethod("previewReady").invoke(entrance),
                        "powered view closed after jump");
                    System.out.println("[PASS] Live power grid, closed unpowered gate, progressive aperture and sustained preview");
                    scout.remove();
                    ui.content.show(entrance.block);
                }
                case 1388, 1408 -> {
                    pane = ui.content.cont.find(e -> e instanceof ScrollPane);
                    pane.setScrollPercentY(1f);
                    pane.updateVisualScroll();
                }
                case 1396 -> {
                    checkGateInfo("gate-database");
                    ui.content.hide(null);
                }
                case 1400 -> ui.content.show(content.block("detuned-string-warp-gate"));
                case 1416 -> {
                    checkGateInfo("gate-database-standard");
                    ui.content.hide(null);
                    System.out.println("[PASS] Both gate databases show native operator and power icons on a single price row");
                }
                case 1423 -> {
                    require(player.unit().hasEffect(content.statusEffect("detuned-string-warp-damage"))
                        && !player.unit().hasEffect(content.statusEffect("detuned-string-daze")), "wrong damage-only interval");
                    capturePortal("gate-injury");
                }
                case 1424 -> {
                    renderer.setScale(2f);
                    renderer.camerascale = 2f;
                    player.unit().set(entrance.x - 45, entrance.y);
                    Core.camera.position.set(entrance);
                    rider = UnitTypes.dagger.spawn(player.team(), entrance.x - 10, entrance.y);
                    escort = UnitTypes.dagger.spawn(player.team(), entrance.x + 10, entrance.y);
                    bystander = UnitTypes.dagger.spawn(player.team(), entrance.x, entrance.y - 12);
                    select(entrance);
                }
                case 1434 -> {
                    capture("gate-ground-commands");
                    rider.command().command = escort.command().command = mindustry.ai.UnitCommand.enterPayloadCommand;
                    click(button("warp-batch"));
                    select();
                    control.input.commandMode = false;
                }
                case 1440 -> require(entrance.getClass().getField("windup").getFloat(entrance) > 0
                    && entrance.getPayload() == null, "RTS button did not initiate ground batch");
                case 1736 -> {
                    require(!player.unit().hasEffect(content.statusEffect("detuned-string-warp-damage"))
                        && player.unit().healthMultiplier == 1f && player.unit().reloadMultiplier == 1f
                        && player.unit().canShoot(), "lingering warp penalty");
                    System.out.println("[PASS] Native warp icon, item loss, initial daze, disarm and full recovery");
                    require(rider.within(landingX * tilesize, landingY * tilesize, 24f)
                        && escort.within(landingX * tilesize, landingY * tilesize, 24f)
                        && bystander.within(entrance, 25f), "batch missed orders or moved bystander");
                    System.out.println("[PASS] Native command AI enters a paired gate and ground RTS button only moves opted-in units");
                }
                case 1796 -> {
                    renderer.setScale(4f);
                    for (Unit unit : new Unit[]{passenger, rider, escort, bystander}) unit.remove();
                    select(entrance);
                    commandTap(exit.tileX(), exit.tileY());
                    select();
                    control.input.commandMode = false;
                }
                case 1872 -> {
                    for (Building gate : new Building[]{entrance, exit})
                        require((boolean)gate.getClass().getMethod("previewReady").invoke(gate), "paired gate did not reopen");
                    var operator = content.item("detuned-string-entangle-operator");
                    expectedOperators = entrance.items.get(operator);
                    exitOperators = exit.items.get(operator);
                    airMove = new GateMove(UnitTypes.flare.spawn(player.team(), 10 * tilesize, 25 * tilesize), 68, 56);
                    groundMove = new GateMove(UnitTypes.dagger.spawn(player.team(), 20 * tilesize, 12 * tilesize), 53, 57);
                }
                case 2120 -> {
                    airMove.checkArrival();
                    groundMove.checkArrival();
                    System.out.println("[PASS] Ordinary air and ground move orders use the paired gate, pay once and resume to their goals");
                    portGate = modBlock("warp-gate", 35, 16);
                    checkPorts(portGate, 0);
                    player.unit().set(portGate.x + 90f, portGate.y + 60f);
                    player.unit().vel.setZero();
                    Core.camera.position.set(portGate);
                }
                case 2130 -> {
                    capturePortal("gate-unconnected");
                    belt(31, 16, 0);
                    belt(35, 12, 1);
                    belt(39, 16, 0);
                    belt(35, 20, 1);
                }
                case 2140 -> {
                    checkPorts(portGate, 1 | 4 | 8);
                    capturePortal("gate-connected");
                    world.tile(31, 16).setAir();
                    world.tile(35, 12).setAir();
                    world.tile(39, 16).setAir();
                    belt(39, 16, 2);
                }
                case 2150 -> {
                    checkPorts(portGate, 0);
                    capturePortal("gate-disconnected");
                    player.unit().set(entrance.x + 80f, entrance.y + 78f);
                    Core.camera.position.set(entrance);
                    belt(14, 24, 0);
                    beltOut = belt(64, 50, 0);
                }
                case 2170 -> {
                    checkPorts(entrance, 4);
                    checkPorts(exit, 1);
                    cargo = new BuildPayload(Blocks.titaniumWallLarge, player.team());
                    Building feeder = world.build(14, 24);
                    feeder.handlePayload(feeder, cargo);
                }
                case 2380 -> {
                    require(intakeSeen && outputSeen && delivered, "missing conveyor intake, jump or output");
                    System.out.println("[PASS] Directional gate ports, disconnect, offset conveyor input and visible output");
                    player.unit().set(320f, 292f);
                    player.unit().vel.setZero();
                    Core.camera.position.set(320, 320);
                    Events.on(EventType.GameOverEvent.class, e -> winner = e.winner);
                    state.rules.canGameOver = true;
                    core = world.build(24, 40);
                    select(core);
                    commandTap(30, 40);
                    select();
                    control.input.commandMode = false;
                }
                case 2416 -> {
                    require(!state.gameOver && state.rules.canGameOver && player.team().cores().isEmpty() && findMcv() != null,
                        "last core hand-off failed");
                    findMcv().kill();
                }
                case 2424 -> {
                    require(state.gameOver && winner == state.rules.waveTeam && state.rules.canGameOver, "last vehicle failed to trigger defeat");
                    System.out.println("[PASS] Native victory loop keeps mobile-only team alive until final vehicle loss");
                    System.exit(0);
                }
            }
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }
}
