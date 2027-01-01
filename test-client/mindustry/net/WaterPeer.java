package mindustry.net;

import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import mindustry.ClientLauncher;
import mindustry.ai.UnitStance;
import mindustry.async.PhysicsProcess;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.content.UnitTypes;
import mindustry.game.EventType;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.world.Tile;

import java.io.IOException;
import java.net.BindException;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static mindustry.Vars.*;

/** Two independent clients using real Arc serialization, world transfer, TCP and UDP.
 * Package access lets the test bind exclusively to loopback instead of all interfaces. */
public class WaterPeer extends ClientLauncher {
    static Fi dir;
    static int port;
    static boolean host, lighting;
    int frame, stage, impacts;
    long changed, deadline;
    UnitStance dive;
    Unit boat, other, skim;
    Team red = Team.crux, gold = Team.sharded;

    public static void main(String[] args) throws IOException, InterruptedException {
        lighting = args.length > 1 && args[args.length - 1].equals("lighting");
        if (args.length == 1 || (args.length == 2 && lighting)) {
            pair(Path.of(args[0]));
            return;
        }
        dir = new Fi(args[0]);
        port = Integer.parseInt(args[1]);
        host = dir.name().equals("host");
        System.setProperty("mindustry.data.dir", dir.child("game").absolutePath());
        SdlConfig cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 960;
        cfg.height = 600;
        new SdlApplication(new WaterPeer(), cfg);
    }

    private static int loopbackPort() throws IOException {
        var address = InetAddress.getByName("127.0.0.1");
        for (int i = 0; i < 16; i++) {
            // Consecutive TCP ports can all belong to one UDP exclusion range on Windows.
            int candidate = i == 0 ? 0 : ThreadLocalRandom.current().nextInt(49152, 65536);
            try (var tcp = new ServerSocket(candidate, 1, address);
                 var udp = new DatagramSocket(tcp.getLocalPort(), address)) {
                return udp.getLocalPort();
            } catch (BindException occupied) {
                // The OS allocates TCP and UDP ports independently. Arc needs both.
            }
        }
        throw new BindException("No free loopback port for both TCP and UDP");
    }

    private static void pair(Path mod) throws IOException, InterruptedException {
        var peers = new ArrayList<Process>();
        int port = loopbackPort();
        Path batch = Files.createTempDirectory(Path.of("").toAbsolutePath(), "water-");
        System.out.println("Water test profiles " + batch);
        try {
            for (var role : new String[]{"host", "guest"}) {
                var dir = batch.resolve(role);
                Files.createDirectories(dir.resolve("game/mods"));
                if (!lighting) Files.copy(mod, dir.resolve("game/mods/DetunedString.jar"));
                else if (role.equals("guest")) Files.copy(mod, dir.resolve("game/mods/DetunedStringLighting.jar"));
                var child = new ProcessBuilder(ProcessHandle.current().info().command().orElseThrow(),
                    "-Xmx1g", "-Dfile.encoding=UTF-8", "-Duser.home=" + dir.resolve("game"), "-cp", System.getProperty("java.class.path"),
                    WaterPeer.class.getName(), dir.toString(), Integer.toString(port)).directory(dir.toFile());
                if (lighting) child.command().add("lighting");
                peers.add(child.redirectErrorStream(true).redirectOutput(dir.resolve("out.log").toFile()).start());
            }
            for (var peer : peers) {
                if (!peer.waitFor(90, TimeUnit.SECONDS)) throw new AssertionError("Water test peer timeout");
            }
            for (var role : new String[]{"host", "guest"}) {
                for (var line : Files.readAllLines(batch.resolve(role + "/out.log"))) {
                    if (line.startsWith("[WATER]") || line.startsWith("[PASS]") || line.contains("AssertionError"))
                        System.out.println(role + " " + line);
                }
            }
            if (peers.stream().anyMatch(p -> p.exitValue() != 0) || !Files.exists(batch.resolve("pass-" + port))) {
                throw new AssertionError("Check both peer logs in " + batch);
            }
        } finally {
            for (var peer : peers) if (peer.isAlive()) peer.destroy();
        }
    }

    @Override public Net.NetProvider getNet() {
        return new ArcNetProvider() {
            @Override public void hostServer(int port) throws IOException {
                var local = new InetSocketAddress("127.0.0.1", port);
                server.bind(local, local);
                serverThread = new Thread(server::run, "Water test localhost");
                serverThread.setDaemon(true);
                serverThread.start();
            }
        };
    }

    private Unit create(String name, Team team, float x, float y) {
        Unit u = content.unit("detuned-string-" + name).spawn(team, x, y);
        u.command().setStance(UnitStance.holdFire);
        return u;
    }

    private void start() throws IOException {
        logic.reset();
        state.map = new mindustry.maps.Map(StringMap.of("name", "Submarine sync"));
        state.rules = new Rules();
        state.rules.pvp = state.rules.fog = true;
        state.rules.pvpAutoPause = state.rules.waves = state.rules.canGameOver = false;
        state.rules.unitCap = 30;
        world.loadGenerator(96, 96, tiles -> {
            for (int x = 0; x < 96; x++) for (int y = 0; y < 96; y++) {
                tiles.set(x, y, new Tile(x, y, y < 25 ? Blocks.stone :
                    x == 50 ? Blocks.water : Blocks.deepwater, Blocks.air, Blocks.air));
            }
            tiles.getn(8, 8).setBlock(Blocks.coreShard, gold);
            tiles.getn(86, 8).setBlock(Blocks.coreShard, red);
        });
        player.team(gold);
        netServer.assigner = (p, players) -> p == player ? gold : red;
        logic.play();
        if (lighting) {
            boat = UnitTypes.risso.spawn(red, 368, 384);
        } else {
            world.tile(78, 44).setBlock(content.block("detuned-string-core-marine"), red);
            var marine = world.build(78, 44);
            marine.health = marine.maxHealth * .75f;
            marine.setProp(Liquids.water, 520d);
            boat = create("cyanonorm", red, 368, 384);
            other = create("cyanonorm", gold, 416, 384);
            skim = create("skim", gold, 384, 428);
            create("cyanonorm", gold, 48, 680);
        }
        net.host(port);
        dir.parent().child("ready-" + port).writeString("ready");
        next("host ready");
    }

    private void next(String message) {
        changed = System.currentTimeMillis();
        System.out.println("[WATER] " + ++stage + " " + message);
    }

    private void check(boolean ok, String failure) {
        if (!ok) throw new AssertionError("stage " + stage + " " + failure);
    }

    private void checkLighting() {
        check(mods.list().size == (host ? 0 : 1) && mods.getModStrings().isEmpty(), "unexpected multiplayer mods");
        if (!host) {
            var mod = mods.locateMod("detuned-string-lighting");
            check(mod != null && mod.meta.hidden && mod.meta.dependencies.isEmpty()
                && mod.meta.softDependencies.isEmpty() && !mod.hasContentErrors(), "lighting installation");
        }
        Events.on(EventType.UnitDestroyEvent.class, e -> {
            if (e.unit.type == UnitTypes.risso) {
                check(e.unit == boat && e.unit.team == red && e.unit.floorOn() == Blocks.deepwater, "wrong ship impact");
                impacts++;
            }
        });
    }

    // Hold fire acknowledges world transfer. Releasing it acknowledges the damage snapshot.
    // The peers exchange no test data until after the ship has sunk on both clients.
    private void lightingStep() {
        float damaged = UnitTypes.risso.health - 37f;
        var pass = dir.parent().child("pass-" + port);
        switch (stage) {
            case 1 -> {
                if (!host) boat = Groups.unit.find(u -> u.type == UnitTypes.risso && u.team == red);
                if (boat == null || !boat.isCommandable() || Groups.player.size() != 2) return;
                check(boat.health == UnitTypes.risso.health && boat.floorOn() == Blocks.deepwater, "initial ship state");
                if (host) {
                    if (!boat.command().hasStance(UnitStance.holdFire)) return;
                    boat.damagePierce(37f);
                    check(boat.health == damaged, "host damage");
                    next("vanilla host received hold fire, HP " + boat.health);
                } else {
                    Call.setUnitStance(player, new int[]{boat.id}, UnitStance.holdFire, true);
                    next("lighting client joined vanilla host, sent hold fire");
                }
            }
            case 2 -> {
                if (host) {
                    if (boat.command().hasStance(UnitStance.holdFire)) return;
                    boat.kill();
                    next("vanilla host received release and sank ship");
                } else {
                    if (boat.health != damaged || !boat.command().hasStance(UnitStance.holdFire)) return;
                    Call.setUnitStance(player, new int[]{boat.id}, UnitStance.holdFire, false);
                    next("lighting client matched HP " + boat.health + " and released hold fire");
                }
            }
            case 3 -> {
                if (impacts == 0 || (host && !pass.exists()) || System.currentTimeMillis() - changed < 750) return;
                check(impacts == 1 && !Groups.unit.contains(u -> u.type == UnitTypes.risso), "ship destruction diverged");
                if (!host) {
                    check(net.client() && Groups.player.size() == 2, "client disconnected");
                    ScreenUtils.saveScreenshot(dir.child("sinking.png"));
                    pass.writeString("pass");
                }
                System.out.println("[PASS] No required mods, matched vanilla commands, damage and one deep-water ship loss");
                System.exit(0);
            }
        }
    }

    private void serverStep(long ms) {
        switch (stage) {
            case 1 -> {
                if (boat.targetable(gold) || boat.healthMultiplier != 5f) return;
                check(boat.collisionLayer() == PhysicsProcess.layerUnderwater, "host dive layer");
                check(!other.command().hasStance(dive) && other.targetable(red), "foreign order");
                boat.damage(50);
                check(boat.health == 170, "diving damage " + boat.health);
                Call.setUnitStance(player, new int[]{other.id}, dive, true);
                next("host validated issuer, hidden, 170 HP");
            }
            case 2 -> {
                if (ms < 1600) return;
                check(!skim.targetable(red), "early air contact");
                boat.apply(content.statusEffect("detuned-string-echoing"), 420);
                other.apply(content.statusEffect("detuned-string-echoing"), 420);
                Unit patrol = UnitTypes.flare.spawn(red, 352, 440);
                patrol.command().setStance(UnitStance.holdFire);
                next("sonar and patrol");
            }
            case 3 -> {
                if (ms < 400) return;
                check(skim.targetable(red) && !skim.targetable(Team.green) && boat.targetable(gold), "host reveal");
                check(boat.collisionLayer() == PhysicsProcess.layerUnderwater, "host sonar changed collision layer");
                boat.damage(50);
                check(boat.health == 120, "exposed damage");
                next("host exposed, 120 HP");
            }
            case 4 -> {
                if (ms < 1400) return;
                boat.set(400, 384);
                next("shallow");
            }
            case 5 -> {
                if (ms < 500) return;
                check(!boat.command().hasStance(dive) && boat.targetable(gold), "surface failed");
                check(boat.collisionLayer() == PhysicsProcess.layerGround, "host shallow layer");
                if (dir.parent().child("pass-" + port).exists()) {
                    check(world.build(78, 44) == null && control.input.selectedUnits.isEmpty()
                        && Groups.unit.contains(u -> u.type == content.unit("detuned-string-breeze")
                            && u.team == red && u.healthf() == .75f), "host selection or marine health");
                    System.out.println("[PASS] Host validated actions, damage, auto-surface and remote core rally");
                    System.exit(0);
                }
            }
        }
    }

    private void guestStep() {
        if (stage == 0 && dir.parent().child("ready-" + port).exists()) {
            netClient.beginConnecting();
            net.connect("127.0.0.1", port, () -> {});
            next("connecting");
        }
        if (!state.isPlaying() || player.team() != red) return;
        if (lighting) {
            lightingStep();
            return;
        }
        var sub = content.unit("detuned-string-cyanonorm");
        boat = Groups.unit.find(u -> u.type == sub && u.team == red);
        other = Groups.unit.find(u -> u.type == sub && u.team == gold && u.x > 300);
        skim = Groups.unit.find(u -> u.type.name.equals("detuned-string-skim"));
        if (boat == null || other == null || skim == null) return;
        check(!Groups.unit.contains(u -> u.team == gold && u.type == sub && u.x < 100), "remote unit leaked through fog");
        switch (stage) {
            case 1 -> {
                if (!boat.isCommandable() || other.inFogTo(red) || System.currentTimeMillis() - changed < 1200) return;
                Call.setUnitStance(player, new int[]{boat.id, other.id}, dive, true);
                next("guest issued mixed-team request");
            }
            case 2 -> {
                if (boat.health != 170 || !boat.command().hasStance(dive) || !other.inFogTo(red)) return;
                check(boat.collisionLayer() == PhysicsProcess.layerUnderwater && other.collisionLayer() == boat.collisionLayer(),
                    "client dive layers");
                check(!boat.targetable(gold) && !other.targetable(red) && !skim.targetable(red)
                    && fogControl.isVisible(red, other.x, other.y), "wrong submerged state");
                ScreenUtils.saveScreenshot(dir.child("submerged.png"));
                next("guest matched stealth and 170 HP");
            }
            case 3 -> {
                if (boat.health != 120 || !other.targetable(red) || !skim.targetable(red)) return;
                check(boat.targetable(gold) && !other.inFogTo(red) && boat.command().hasStance(dive), "sonar");
                check(boat.collisionLayer() == PhysicsProcess.layerUnderwater, "client sonar changed collision layer");
                ScreenUtils.saveScreenshot(dir.child("detected.png"));
                next("guest matched contacts and 120 HP");
            }
            case 4 -> {
                if (boat.command().hasStance(dive) || boat.tileX() != 50) return;
                check(boat.targetable(gold) && boat.health == 120, "surface state");
                check(boat.collisionLayer() == PhysicsProcess.layerGround, "client shallow layer");
                System.out.println("[PASS] Client received real snapshots, stealth, fog, HP and surfaced stance");
                var marine = world.build(78, 44);
                check(marine != null && marine.healthf() == .75f && marine.sense(Liquids.water) == 520d
                    && marine.power.status > 0f, "marine core initial world transfer");
                Core.settings.put("commandmodehold", true);
                control.input.commandMode = true;
                control.input.commandBuildings.clear();
                control.input.commandBuildings.add(marine);
                Events.fire(EventType.Trigger.unitCommandChange);
                var point = Core.camera.project(66 * tilesize, 44 * tilesize);
                control.input.commandTap(point.x, point.y, false);
                control.input.commandMode = false; // release the command key before the response
                next("guest rallied marine core");
            }
            case 5 -> {
                if (world.build(78, 44) != null || control.input.selectedUnits.isEmpty()) return;
                Unit ship = control.input.selectedUnits.first();
                check(!control.input.commandMode && control.input.selectedUnits.size == 1 && control.input.commandBuildings.isEmpty()
                    && ship.type == content.unit("detuned-string-breeze") && ship.isValid()
                    && ship.team == red && ship.healthf() == .75f, "remote rally replacement");
                dir.parent().child("pass-" + port).writeString("pass");
                System.out.println("[PASS] Remote issuer selected the new marine MCV after the entity snapshot");
                System.exit(0);
            }
        }
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded) return;
            if (++frame < 24) {
                if (Core.scene.hasDialog()) Core.scene.getDialog().hide(null);
                return;
            }
            if (frame == 24) {
                deadline = System.currentTimeMillis() + 22000;
                Core.settings.put("name", host ? "WaterHost" : "WaterGuest");
                Core.settings.put("backgroundpause", false);
                Core.settings.put("detach-camera", true);
                Core.settings.put("fpscap", 60);
                player.name = Core.settings.getString("name");
                if (lighting) checkLighting();
                else dive = content.unitStances().find(s -> s.name.equals("detuned-string-dive"));
                if (host) start();
            }
            check(System.currentTimeMillis() < deadline, "timeout " + state.getState() + " team " + player.team());
            Core.camera.position.set(399, 392);
            renderer.setScale(3f);
            // Prevent a respawned core drone following the test camera into radar range.
            if (!player.dead() && player.unit().spawnedByCore) player.unit().set(host ? 64 : 688, 64);
            if (frame % 180 == 0 && boat != null && other != null) {
                if (stage == 5) {
                    System.out.printf("[WATER] rally core=%s mcv=%s command=%b selected=%d buildings=%d%n",
                        world.build(78, 44), Groups.unit.find(u -> u.type.name.equals("detuned-string-breeze")),
                        control.input.commandMode, control.input.selectedUnits.size, control.input.commandBuildings.size);
                }
                System.out.printf("[WATER] stage=%d local=%s id=%d team=%s ctrl=%s status=%b/%s/%s health=%s other=%b/%s%n",
                    stage, player.team(), boat.id, boat.team, boat.controller().getClass().getSimpleName(),
                    boat.isCommandable() && boat.command().hasStance(dive), boat.abilities[0].data, boat.healthMultiplier,
                    boat.health, other.targetable(red), other.abilities[0].data);
            }
            if (host && lighting) lightingStep();
            else if (host) serverStep(System.currentTimeMillis() - changed);
            else guestStep();
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
