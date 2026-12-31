package detunedstring.world.planet;

import java.time.Instant;

/**
 * Deterministic real-clock ephemeris for the Age of Tides ("潮汐时代") star system.
 * Anchored to a fixed UTC epoch so every player/client computes identical orbital angles
 * for Yaoyang, Chaoyang, Chorda, Tide Moon, Frost Moon, and the Sky Ring without network sync.
 *
 * Periods follow D:\Develop\AgeOftide\docs\ASTROPHYSICS_BASELINE.md (in real Earth days):
 * - Binary mutual orbit (Yaoyang 0 deg, Chaoyang 180 deg): 64.2247 d
 * - Chorda P-type orbit (mean restricted 3-body): 490.0573 d
 * - Chorda sidereal rotation: 26.7 h (1.1125 d)
 * - Tide Moon orbit: 15.596 d
 * - Frost Moon orbit: 38.820 d
 * - Sky Ring orbital period (at 3200 km altitude): 2.501 h (0.104208 d)
 */
public final class TidalEphemeris {
    public static final long EPOCH_MILLIS = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli();
    public static final double MS_PER_DAY = 86_400_000.0;

    public static final double BINARY_PERIOD_DAYS = 64.2247;
    public static final double CHORDA_ORBIT_PERIOD_DAYS = 490.0573;
    public static final double CHORDA_ROTATION_DAYS = 26.7 / 24.0;
    public static final double TIDE_MOON_PERIOD_DAYS = 15.596;
    public static final double FROST_MOON_PERIOD_DAYS = 38.820;
    public static final double SKY_RING_PERIOD_DAYS = 2.501 / 24.0;

    /** Multiplier over real time (1.0 = exact real-clock synchronization across all clients). */
    public static double timeScale = 1.0;

    private TidalEphemeris() {}

    public static double epochDaysAt(long utcMillis) {
        return ((utcMillis - EPOCH_MILLIS) / MS_PER_DAY) * timeScale;
    }

    public static double currentEpochDays() {
        return epochDaysAt(System.currentTimeMillis());
    }

    public static float orbitAngleDeg(double epochDays, float initialOffsetDeg, double periodDays) {
        double phase = (epochDays / periodDays) * 360.0 + initialOffsetDeg;
        double wrapped = phase % 360.0;
        if (wrapped < 0.0) wrapped += 360.0;
        return (float) wrapped;
    }

    public static float yaoyangAngleDeg(double epochDays) {
        return orbitAngleDeg(epochDays, 0f, BINARY_PERIOD_DAYS);
    }

    public static float chaoyangAngleDeg(double epochDays) {
        return orbitAngleDeg(epochDays, 180f, BINARY_PERIOD_DAYS);
    }

    public static float chordaOrbitAngleDeg(double epochDays) {
        return orbitAngleDeg(epochDays, 0f, CHORDA_ORBIT_PERIOD_DAYS);
    }

    public static float chordaRotationDeg(double epochDays) {
        return orbitAngleDeg(epochDays, 0f, CHORDA_ROTATION_DAYS);
    }

    public static float tideMoonAngleDeg(double epochDays) {
        return orbitAngleDeg(epochDays, 35f, TIDE_MOON_PERIOD_DAYS);
    }

    public static float frostMoonAngleDeg(double epochDays) {
        return orbitAngleDeg(epochDays, 210f, FROST_MOON_PERIOD_DAYS);
    }

    public static float skyRingAngleDeg(double epochDays) {
        return orbitAngleDeg(epochDays, 0f, SKY_RING_PERIOD_DAYS);
    }

    public static float skyRingAngleDeg() {
        return skyRingAngleDeg(currentEpochDays());
    }
}
