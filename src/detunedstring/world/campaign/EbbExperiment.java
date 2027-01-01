package detunedstring.world.campaign;

import detunedstring.world.doralia.DoraliaSystem;
import mindustry.content.Blocks;
import mindustry.ctype.ContentType;
import mindustry.game.EventType.ConfigEvent;
import mindustry.game.Team;
import mindustry.type.StatusEffect;
import mindustry.world.Block;

import static mindustry.Vars.*;

/** A pair of isolated specimens. Nothing here is inserted in the world or entity groups.
 * The saved game tick and a start tick suffice to reproduce the same readings on join/load. */
public enum EbbExperiment {
    assimilation(378, 480), wither(414, 600);

    public final int x, duration;
    public static final int y = 115, reach = 12;
    private final String key;
    private static final String retained = "sampled";

    EbbExperiment(int x, int duration) {
        this.x = x;
        this.duration = duration;
        key = "detuned-string-ebb-" + name();
    }

    public boolean running() { return state.rules.tags.containsKey(key) && !retained(); }
    public boolean retained() { return retained.equals(state.rules.tags.get(key)); }
    public boolean enabled() { return state.rules.tags.containsKey(key); }

    public float elapsed() {
        String stamp = state.rules.tags.get(key);
        if (stamp == null) return 0f;
        if (retained.equals(stamp)) return duration;
        return Math.max(0f, Math.min(duration, (float)(state.tick - Double.parseDouble(stamp))));
    }

    public boolean near(mindustry.gen.Player pilot) {
        return pilot != null && !pilot.dead() && pilot.team() == Team.sharded
            && pilot.unit().within(x * tilesize, y * tilesize, reach * tilesize);
    }

    public boolean canOperate(mindustry.gen.Player pilot) {
        if (near(pilot)) return true;
        // A fleet-first commander has only RTS control until a core lands. The
        // mandatory switch is inland and the surviving ships cannot reach it.
        if (this != assimilation || EbbMission.open() || !StoryLanding.active() || net.active()
            || pilot == null || pilot.team() != Team.sharded || !pilot.dead() || Team.sharded.core() != null) return false;
        var fleet = FleetVoyages.current();
        return fleet != null && fleet.encounter.surviving();
    }

    void configure(ConfigEvent e) {
        if (e.tile.tileX() != x || e.tile.tileY() != y || e.tile.block != Blocks.switchBlock
            || e.tile.team != Team.sharded || !(e.value instanceof Boolean value)) return;
        if (canOperate(e.player) && value != enabled()) {
            if (value) state.rules.tags.put(key, Double.toString(state.tick));
            else state.rules.tags.remove(key);
            EbbMission.sync();
        }
        e.tile.enabled = enabled();
    }

    void tick() {
        if (!net.client() && running() && elapsed() >= duration) {
            if (this == assimilation && matches()) {
                state.rules.tags.put(key, retained);
                if (!EbbMission.open()) EbbMission.complete();
            } else {
                state.rules.tags.remove(key);
            }
            EbbMission.sync();
        }
        var button = world.build(x, y);
        if (button != null && button.block == Blocks.switchBlock && button.team == Team.sharded)
            button.enabled = enabled();
    }

    public record Plot(Block ore, boolean crystal, Team owner, int health) {}

    public static Plot plot(boolean exposed) {
        float ticks = exposed ? assimilation.elapsed() : 0;
        Block crystal = content.block("detuned-string-activated-doralia");
        Block ore = ticks >= 240 ? content.block("detuned-string-ore-doralia") : Blocks.oreCopper;
        int health = Blocks.copperWall.health;
        if (ticks >= 360 && DoraliaSystem.strikeDamage(health, crystal.size, ore != Blocks.oreCopper) >= health) {
            // Use a fixed recovery in the normal 50–100% range so both clients read the same sample.
            return new Plot(ore, true, Team.green, Math.round(health * .75f));
        }
        return new Plot(ore, ticks >= 120, Team.sharded, health);
    }

    private static boolean matches() {
        Plot left = plot(false), right = plot(true);
        return left.ore == Blocks.oreCopper && left.owner == Team.sharded
            && DoraliaSystem.isDoraliaOre(right.ore) && right.owner == Team.green;
    }

    public static int seedHealth(boolean exposed) {
        var seed = content.unit("detuned-string-doralia-seed");
        StatusEffect status = content.getByName(ContentType.status, "detuned-string-wither");
        // The old instrument applied 0.125 s of Wither. StatusComp decrements before damage.
        int ticks = exposed ? Math.min((int)wither.elapsed(), (int)(.125f * 60)) : 0;
        return Math.max(0, Math.round(seed.health - ticks * status.damage));
    }
}
