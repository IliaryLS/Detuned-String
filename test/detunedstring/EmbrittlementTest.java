package detunedstring;

import arc.graphics.Color;
import arc.struct.StringMap;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.StatusEffects;
import mindustry.content.UnitTypes;
import mindustry.entities.Damage;
import mindustry.entities.Effect;
import mindustry.entities.bullet.BulletType;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.io.SaveIO;
import mindustry.type.StatusEffect;
import mindustry.world.blocks.defense.turrets.ContinuousTurret;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.LiquidTurret;

import java.io.File;

import static mindustry.Vars.*;

/** Check the status transitions installed by the packaged mod on real v160.8 units. */
public final class EmbrittlementTest {
    private static StatusEffect annealed, freezing, brittle;

    public static void main(String[] args) throws Exception {
        HeadlessTestEnv.bootstrap(new File(args[0]), "headless-embrittlement");
        HeadlessTestEnv.initSaveServices();
        annealed = content.statusEffect("detuned-string-annealed");
        brittle = content.statusEffect("detuned-string-embrittled");
        freezing = StatusEffects.freezing;
        reset();
        transitions();
        immunity();
        weapons();
        areaAndReload();
    }

    private static void reset() {
        state.rules = new Rules();
        state.rules.canGameOver = false;
        state.map = new mindustry.maps.Map(StringMap.of("name", "Embrittlement"));
        HeadlessTestEnv.resetWorld(64, 64);
        Groups.unit.resize(0f, 0f, 512f, 512f);
        world.tile(6, 6).setBlock(Blocks.coreShard, Team.sharded);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void transitions() {
        Unit unit = UnitTypes.flare.spawn(Team.sharded, 120f, 120f);
        state.teams.updateTeamStats();
        Effect original = brittle.applyEffect;
        int[] cracks = {0};
        brittle.applyEffect = new Effect() {
            @Override
            public void at(float x, float y, float rotation, Color color, Object data) {
                check(data == unit, "crack did not follow its unit");
                cracks[0]++;
            }
        };
        try {
            unit.apply(annealed, 300f);
            unit.apply(freezing, 24f);
            check(unit.hasEffect(brittle) && unit.getDuration(brittle) == 24f && !unit.hasEffect(annealed)
                && !unit.hasEffect(freezing), "quenching left residual statuses");
            unit.update();
            check(unit.healthMultiplier == 0.6f && unit.damageMultiplier == 1f && unit.speedMultiplier == 1f,
                "annealing or freezing modifiers stacked with embrittlement");
            unit.apply(brittle, 36f);
            check(unit.getDuration(brittle) == 36f && cracks[0] == 1, "repeated crack or missing extension");
            unit.apply(freezing, 20f);
            unit.apply(annealed, 48f);
            check(unit.getDuration(brittle) == 2f, "old opposite reactions changed");
            unit.update();
            unit.update();
            check(unit.healthMultiplier == 1f && !unit.hasEffect(brittle), "embrittlement did not expire");

            unit.apply(freezing, 60f);
            unit.apply(freezing, 90f);
            unit.apply(annealed, 60f);
            check(unit.getDuration(freezing) == 60f && unit.getDuration(brittle) == 0f, "reverse quench");
            unit.clearStatuses();
            unit.apply(annealed, 1f);
            unit.update();
            unit.apply(freezing, 60f);
            check(unit.getDuration(freezing) == 60f && cracks[0] == 1, "expired annealing triggered quench");
        } finally {
            brittle.applyEffect = original;
        }
        unit.clearStatuses();
        unit.apply(annealed, 120f);
        unit.apply(StatusEffects.wet, 60f);
        check(unit.getDuration(annealed) == 90f, "wet no longer counters annealing");
        for (var effect : new StatusEffect[]{StatusEffects.tarred, StatusEffects.melting}) {
            float before = unit.health;
            unit.apply(effect, 60f);
            check(unit.health == before - annealed.transitionDamage, "lost annealing affinity " + effect);
        }
        System.out.println("[PASS] Ordered quench, one crack, exact multipliers, duration, expiry and existing reactions");
    }

    private static void immunity() {
        Unit u = UnitTypes.flare.spawn(Team.sharded, 120f, 120f);
        for (var immune : new StatusEffect[]{annealed, freezing, brittle}) {
            u.clearStatuses();
            u.type.immunities.add(immune);
            try {
                u.apply(annealed, 100f);
                u.apply(freezing, 40f);
                check(u.getDuration(brittle) == 0f, "bypassed immunity to " + immune);
                check(immune == annealed ? u.getDuration(freezing) == 40f :
                    u.getDuration(annealed) == (immune == freezing ? 100f : 80f), "wrong immune fallback");
            } finally {
                u.type.immunities.remove(immune);
            }
        }
        System.out.println("[PASS] Annealed, freezing and embrittled immunity");
    }

    private static void hit(BulletType ammo, Unit target) {
        var bullet = ammo.create(null, Team.crux, target.x, target.y, 0f);
        ammo.hitEntity(bullet, target, target.health);
        bullet.remove();
    }

    private static void weapons() {
        var beam = ((ContinuousTurret)content.block("detuned-string-annealing")).shootType;
        var cutstream = (LiquidTurret)content.block("detuned-string-cutstream");
        var star = ((ItemTurret)content.block("detuned-string-starweave")).ammoTypes.get(Items.phaseFabric);
        while (star != null && star.status != freezing) star = star.fragBullet;
        for (var ammo : new BulletType[]{((LiquidTurret)Blocks.wave).ammoTypes.get(Liquids.cryofluid),
            cutstream.ammoTypes.get(Liquids.cryofluid), cutstream.ammoTypes.get(Liquids.nitrogen), star}) {
            check(ammo != null && ammo.status == freezing, "missing freezing ammunition");
            Unit target = UnitTypes.fortress.spawn(Team.sharded, 200f, 200f);
            hit(beam, target);
            hit(ammo, target);
            check(target.getDuration(brittle) == ammo.statusDuration && target.getDuration(annealed) == 0f
                && target.getDuration(freezing) == 0f, "bad quench duration on " + ammo);
        }
        System.out.println("[PASS] Annealing beam with Wave, both Cutstream coolants and Starweave fragment");
    }

    private static void areaAndReload() {
        reset();
        Unit center = UnitTypes.flare.spawn(Team.sharded, 200f, 200f);
        Unit edge = UnitTypes.flare.spawn(Team.sharded, 239f, 200f);
        Unit outside = UnitTypes.flare.spawn(Team.sharded, 260f, 200f);
        Unit ally = UnitTypes.flare.spawn(Team.crux, 210f, 200f);
        Unit cold = UnitTypes.flare.spawn(Team.sharded, 210f, 200f);
        for (var u : new Unit[]{center, edge, outside, ally}) u.apply(annealed, 80f);
        state.teams.updateTeamStats();
        Groups.unit.updatePhysics();
        Damage.status(Team.crux, 200f, 200f, 40f, freezing, 120f, true, true);
        check(center.getDuration(brittle) == 120f && edge.getDuration(brittle) == 120f, "missed area targets");
        check(outside.getDuration(annealed) == 80f && ally.getDuration(annealed) == 80f
            && cold.getDuration(freezing) == 120f, "area quench affected wrong targets");
        var file = saveDirectory.child("quench.msav");
        SaveIO.write(file);
        logic.reset();
        SaveIO.load(file);
        check(Groups.unit.count(u -> u.getDuration(brittle) == 120f && u.getDuration(annealed) == 0f
            && u.getDuration(freezing) == 0f) == 2, "quench state changed across SaveIO");
        System.out.println("[PASS] Area freeze, team and edge filtering, native embrittlement save round trip");
    }
}
