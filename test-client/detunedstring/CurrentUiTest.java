package detunedstring;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.g2d.Draw;
import arc.input.KeyCode;
import arc.math.geom.Vec2;
import arc.mock.MockInput;
import arc.scene.ui.ImageButton;
import arc.scene.ui.layout.Table;
import arc.util.Reflect;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.game.EventType.Trigger;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.world.Block;
import mindustry.world.Tile;

import static mindustry.Vars.*;

public class CurrentUiTest extends ClientLauncher {
    private static Fi dir;
    private int frame;
    private Unit pilot, boat, land;
    private Block turbine;
    private byte[] before, after;

    public static void main(String[] args) {
        dir = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        var cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1280;
        cfg.height = 800;
        new SdlApplication(new CurrentUiTest(), cfg);
    }

    private byte[] pixels() {
        Draw.flush();
        return ScreenUtils.getFrameBufferPixels(0, 0, Core.graphics.getWidth(), Core.graphics.getHeight(), false);
    }

    private void start() {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Inlet"));
        state.rules = new Rules();
        state.rules.canGameOver = state.rules.waves = false;
        state.rules.infiniteResources = true;
        turbine = content.block("detuned-string-current-generator");
        var deep = content.block("detuned-string-deep-seawater");
        var sea = content.block("detuned-string-seawater");
        world.loadGenerator(80, 64, tiles -> {
            for (int x = 0; x < tiles.width; x++) for (int y = 0; y < tiles.height; y++) {
                float bank = Math.abs(y - 32) - .06f * (x - 40) * (x - 40);
                var floor = bank > 8 ? Blocks.grass : bank > 6 ? Blocks.sand : bank > 4 ? sea : deep;
                tiles.set(x, y, new Tile(x, y, floor, Blocks.air, Blocks.air));
            }
            tiles.getn(40, 42).setBlock(Blocks.coreShard, Team.sharded);
            for (int x = 36; x <= 40; x++) tiles.getn(x, 32).setBlock(turbine, Team.sharded);
            for (int y = 30; y <= 34; y += 2) tiles.getn(47, y).setBlock(turbine, Team.sharded);
        });
        player.team(Team.sharded);
        logic.play();
        pilot = UnitTypes.alpha.spawn(Team.sharded, 320, 372);
        boat = content.unit("detuned-string-breeze").spawn(Team.sharded, 256, 264);
        land = content.unit("detuned-string-aleph").spawn(Team.sharded, 320, 160);
        player.unit(pilot);
        Time.setDeltaProvider(() -> 1f);
        Core.settings.put("detach-camera", true);
        Core.settings.put("commandmodehold", false);
        renderer.setScale(4f);
        renderer.camerascale = renderer.getScale();
        ui.hudfrag.shown = true;
        // A hidden SDL window reports its cursor at (0,0). Aim the ghost into
        // the channel while drawing, without moving the desktop pointer.
        var desktop = Core.input;
        var cursor = new MockInput() {
            public int mouseX() { return 720; }
            public int mouseY() { return 416; }
        };
        Events.run(Trigger.preDraw, () -> {
            if (frame == 59 || frame == 99) Core.input = cursor;
        });
        Events.run(Trigger.postDraw, () -> Core.input = desktop);
        Events.run(Trigger.draw, () -> {
            if (frame < 49 || frame >= 150 || frame % 10 != 9) return;
            Draw.draw(Layer.floor + .05f, () -> after = pixels());
        });
    }

    private void check(String name, boolean expected) {
        ScreenUtils.saveScreenshot(dir.child(name + ".png"));
        if (before == null) before = after;
        int changed = 0;
        for (int i = 1; i < before.length; i += 4) {
            if (Math.abs((before[i] & 255) - (after[i] & 255)) > 10) changed++;
        }
        System.out.printf("[FLOW] %s changed=%d%n", name, changed);
        if (expected ? changed < 500 : changed > 0) throw new AssertionError("overlay " + name);
        after = null;
    }

    private void command(Unit unit, boolean deploy) {
        control.input.commandMode = true;
        control.input.selectedUnits.clear();
        control.input.selectedUnits.add(unit);
        if (deploy) unit.command().command(content.unitCommand("detuned-string-mcv-deploy"));
        Events.fire(Trigger.unitCommandChange);
    }

    private void clickDeploy() {
        Table panel = Reflect.get(ui.hudfrag.blockfrag, "commandTable");
        var command = content.unitCommand("detuned-string-mcv-deploy");
        ImageButton icon = panel.find(e -> e instanceof ImageButton b && b.getImage().getDrawable() == command.getIcon());
        if (icon == null) throw new AssertionError("Missing deploy command");
        Vec2 p = Core.scene.getViewport().project(icon.localToStageCoordinates(new Vec2(icon.getWidth()/2f, icon.getHeight()/2f)));
        Core.scene.touchDown(Math.round(p.x), Math.round(p.y), 0, KeyCode.mouseLeft);
        Core.scene.touchUp(Math.round(p.x), Math.round(p.y), 0, KeyCode.mouseLeft);
    }

    @Override public void update() {
        try {
            if (boat != null) Core.camera.position.set(320, 256);
            super.update();
            if (!clientLoaded) return;
            switch (++frame) {
                case 35 -> start();
                case 47 -> {
                    state.set(GameState.State.paused);
                    if (player.dead()) player.unit(pilot = UnitTypes.alpha.spawn(Team.sharded, 320, 372));
                }
                case 50 -> {
                    check("off", false);
                    control.input.block = turbine;
                }
                case 60 -> {
                    check("place", true);
                    control.input.block = null;
                    control.input.config.showConfig(world.build(38,32));
                }
                case 70 -> {
                    check("selected", true);
                    control.input.config.hideConfig();
                    player.unit(boat);
                }
                case 80 -> {
                    check("pilot", true);
                    player.unit(pilot);
                    command(boat, false);
                }
                case 90 -> {
                    check("selected-unit", false);
                    clickDeploy();
                }
                case 100 -> {
                    if (boat.command().currentCommand() != content.unitCommand("detuned-string-mcv-deploy")
                        || boat.command().targetPos != null) throw new AssertionError("No pending deployment");
                    check("site", true);
                    var placement = Core.input.getInputProcessors().find(proc ->
                        proc.getClass().getName().startsWith("detunedstring.input.McvDeployPlacement"));
                    Vec2 p = Core.camera.project(340, 260);
                    if (!placement.touchDown(Math.round(p.x), Math.round(p.y), 0, KeyCode.mouseLeft)
                        || boat.command().targetPos == null) throw new AssertionError("Site not confirmed");
                }
                case 110 -> {
                    check("confirmed", false);
                    command(land, true);
                }
                case 120 -> {
                    check("land", false);
                    System.out.println("[PASS] Current field placement, generator selection, pilot, RTS and land/sea sites");
                    control.input.commandMode = false;
                    control.input.selectedUnits.clear();
                    Core.settings.put("detuned-string-water-enabled", false);
                    before = null;
                }
                case 130 -> {
                    check("fallback-off", false);
                    control.input.block = turbine;
                }
                case 140 -> {
                    check("fallback", true);
                    System.out.println("[PASS] Flow directions remain visible without wave shaders");
                    if (!Boolean.getBoolean("detuned.recordWater")) System.exit(0);
                    control.input.block = null;
                    Core.settings.put("detuned-string-water-enabled", true);
                    player.unit(boat);
                    ui.hudfrag.shown = false;
                    state.set(GameState.State.playing);
                    dir.child("motion").mkdirs();
                }
            }
            if (frame >= 140) {
                // Keep the pilot clear of the turbine row during the fixed-camera recording.
                boat.set(252f, 264f);
                boat.vel.setZero();
            }
            if (frame >= 160 && frame % 2 == 0) {
                if (frame == 400) System.exit(0);
                if (player.unit() != boat) throw new AssertionError("Lost the pilot");
                ScreenUtils.saveScreenshot(dir.child("motion/flow-%03d.png".formatted((frame - 160) / 2)));
            }
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
