package detunedstring.world.mcv;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.scene.event.HandCursorListener;
import arc.scene.ui.Label;
import arc.scene.ui.layout.Table;
import arc.util.Time;
import detunedstring.entities.units.DetunedMcvUnit;
import detunedstring.type.DetunedMcvUnitType;
import mindustry.game.EventType;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.ui.Styles;

import java.nio.ByteBuffer;

import static mindustry.Vars.*;

/** A separate row below @coreattack works even after the last fixed core packs up. */
public final class McvAlert {
    private static final String packet = "detuned-string-mcv-alert";
    private static final int packetSize = 24, underAttack = -1;
    private static final Vec2 position = new Vec2();
    private static Label label;
    private static int teamId, target = -1;
    private static float remaining;

    private McvAlert() {}

    static void install() {
        if (ui.hudfrag.coreItems.parent == null || !(ui.hudfrag.coreItems.parent.parent instanceof Table info)) return;
        label = new Label("");
        label.name = packet;
        label.addListener(new HandCursorListener());
        label.tapped(() -> {
            if (remaining <= 0f || player.team().id != teamId) return;
            var u = Groups.unit.getByID(target);
            if (u instanceof DetunedMcvUnit && u.team == player.team()) position.set(u);
            control.input.panCamera(position);
        });
        info.collapser(t -> t.background(Styles.black6).add(label).pad(8f)
            .update(l -> l.color.set(Color.orange).lerp(Color.scarlet, Mathf.absin(Time.time, 2f, 1f))),
            true, McvAlert::visible).fillX().row();
        Events.on(EventType.ResetEvent.class, e -> clear());
        Events.on(EventType.WorldLoadEvent.class, e -> clear());
        netClient.addBinaryPacketHandler(packet, data -> {
            if (!net.client() || data.length != packetSize) return;
            ByteBuffer in = ByteBuffer.wrap(data);
            show(in.getInt(), in.getInt(), in.getInt(), in.getFloat(), in.getFloat(), in.getInt());
        });
    }

    private static boolean visible() {
        if (remaining <= 0f) return false;
        if (state.isMenu() || player == null || teamId != player.team().id) {
            clear();
            return false;
        }
        if (!ui.hudfrag.shown() || state.isPaused()) return false;
        remaining -= Time.delta;
        return remaining > 0f;
    }

    private static void clear() {
        remaining = 0f;
        target = -1;
    }

    static void removed(DetunedMcvUnit unit) {
        if (target == unit.id) clear();
    }

    public static void hit(DetunedMcvUnit unit) {
        send(unit, underAttack);
    }

    public static void destroyed(DetunedMcvUnit unit, int lost) {
        send(unit, lost);
    }

    // Cargo belongs to the authority. Send the final count and location only
    // to teammates, even if the destruction packet already removed the vehicle.
    private static void send(DetunedMcvUnit unit, int lost) {
        if (net != null && net.client()) return;
        if (!headless) show(unit.team.id, unit.type.id, unit.id, unit.x, unit.y, lost);
        if (net == null || !net.server()) return;
        byte[] data = ByteBuffer.allocate(packetSize).putInt(unit.team.id).putInt(unit.type.id)
            .putInt(unit.id).putFloat(unit.x).putFloat(unit.y).putInt(lost).array();
        for (Player p : Groups.player) {
            if (p.team() == unit.team && p.con != null && !p.isLocal()) {
                Call.clientBinaryPacketReliable(p.con, packet, data);
            }
        }
    }

    private static void show(int team, int type, int id, float x, float y, int lost) {
        if (label == null || player == null || player.team().id != team || state.isMenu()) return;
        if (type < 0 || type >= content.units().size || !(content.unit(type) instanceof DetunedMcvUnitType vehicle)) return;
        teamId = team;
        target = lost == underAttack ? id : -1;
        position.set(x, y);
        remaining = 240f;
        if (lost == underAttack) label.setText(Core.bundle.get("ui.detuned-string-mcv-attack"));
        else if (lost == 0) label.setText(Core.bundle.format("ui.detuned-string-mcv-destroyed", vehicle.localizedName));
        else label.setText(Core.bundle.format("ui.detuned-string-mcv-destroyed-items", vehicle.localizedName, lost));
    }
}
