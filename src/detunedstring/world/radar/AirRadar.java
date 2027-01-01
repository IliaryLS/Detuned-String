package detunedstring.world.radar;

import arc.math.Mathf;
import arc.struct.ObjectFloatMap;
import arc.struct.OrderedMap;
import arc.util.serialization.Jval;
import detunedstring.DetunedStringMod;
import detunedstring.type.StealthAircraftType;
import detunedstring.type.StealthAircraftType.Airframe;
import mindustry.ctype.UnlockableContent;
import mindustry.entities.Units;
import mindustry.game.Team;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.blocks.defense.Radar;
import mindustry.world.blocks.defense.Radar.RadarBuild;
import mindustry.world.meta.BlockFlag;

import static mindustry.Vars.*;

/** Calibrations are per content type. Detection timers belong to the individual airframe. */
public final class AirRadar {
    private static final ObjectFloatMap<UnitType> aircraft = new ObjectFloatMap<>();
    private static final OrderedMap<Block, Float> ground = new OrderedMap<>();
    private static float maxPower;

    private AirRadar() {}

    public static void load() {
        if (aircraft.size != 0) return;
        var config = Jval.read(mods.locateMod(DetunedStringMod.MOD_NAME).root.child("air-radar.json").readString());
        float standard = checked(config.get("aircraft").get("standard").getFloat("strength", -1));
        for (var entry : config.get("aircraft").asObject()) {
            float power = checked(entry.value.getFloat("strength", -1));
            maxPower = Math.max(maxPower, power);
            for (var name : entry.value.get("units").asArray()) {
                var type = content.unit(name.asString());
                if (type == null || !type.flying || aircraft.containsKey(type))
                    throw new IllegalArgumentException("Invalid aircraft radar profile " + name);
                aircraft.put(type, power);
            }
        }
        for (UnitType type : content.units()) {
            if (!type.flying || !type.targetable || type.hitSize <= 0 || aircraft.containsKey(type)) continue;
            aircraft.put(type, standard);
        }
        for (var entry : config.get("ground").asObject()) {
            Block block = content.block(entry.key);
            if (!(block instanceof Radar)) throw new IllegalArgumentException("Invalid ground radar " + entry.key);
            float power = checked(entry.value.asFloat());
            ground.put(block, power);
        }
    }

    private static float checked(float value) {
        if (value < 0 || !Float.isFinite(value)) throw new IllegalArgumentException("Invalid radar strength " + value);
        return value;
    }

    /** A disabled radar (0) still has a profile. Missiles never participate in scan(). */
    static float strength(UnlockableContent observer) {
        if (observer instanceof UnitType type && type.flying && type.targetable && type.sample != null && !type.sample.isMissile()) {
            return aircraft.get(type, -1f);
        }
        if (observer instanceof Block block) return ground.get(block, -1f);
        return -1f;
    }

    /** Encyclopedia distances are in tiles, with ground installations fully deployed. */
    static float range(UnlockableContent observer, StealthAircraftType target) {
        float base = observer instanceof Block block ? block.fogRadius : target.detectionRange / tilesize;
        float power = strength(observer);
        return power <= 0f ? 0f : radius(base, power, target.stealthStrength);
    }

    public static float radius(float base, float power, float stealth) {
        return base * Mathf.sqrt(power / stealth);
    }

    public static void scan(Airframe target, StealthAircraftType type) {
        float max = radius(type.detectionRange, maxPower, type.stealthStrength);
        if (max > 0) Units.nearby(target.x - max, target.y - max, max * 2, max * 2, other -> {
            if (other.team == target.team || other.team == Team.derelict || !other.isValid()
                || !other.isFlying() || other.isMissile() || !other.type.targetable) return;
            float power = aircraft.get(other.type, 0f);
            if (power > 0 && other.within(target, radius(type.detectionRange, power, type.stealthStrength))) {
                detect(target, other.team, type.contactDuration);
            }
        });
        // The native flag index follows construction, capture, removal and map changes.
        var buildings = indexer.getEnemy(target.team, BlockFlag.hasFogRadius);
        for (int i = 0; i < buildings.size; i++) {
            if (!(buildings.get(i) instanceof RadarBuild b) || b.team == Team.derelict ||
                !b.isValid() || !b.enabled || b.efficiency <= 0) continue;
            float power = ground.get(b.block, 0f);
            float base = b.fogRadius() * tilesize;
            if (power > 0 && base > 0 && target.within(b, radius(base, power, type.stealthStrength))) {
                detect(target, b.team, type.contactDuration);
            }
        }
    }

    private static void detect(Airframe target, Team observer, float duration) {
        if (!state.rules.fog || fogControl.isVisible(observer, target.x, target.y)) target.detectedBy(observer, duration);
    }
}
