package detunedstring.world.planet;

import arc.math.geom.Vec2;
import detunedstring.content.DetunedPlanets;
import detunedstring.content.DetunedSectors;
import mindustry.type.Sector;

/**
 * Common campaign ephemeris for the Age of Tides ("潮汐时代") star system.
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
    public static final long UTC_EPOCH_MILLIS = java.time.Instant.parse("2026-01-01T00:00:00Z").toEpochMilli();
    public static final double BINARY_PERIOD_DAYS = 64.2247;
    public static final double CHORDA_ORBIT_PERIOD_DAYS = 490.0573;
    public static final double CHORDA_ROTATION_DAYS = 26.7 / 24.0;
    public static final double TIDE_MOON_PERIOD_DAYS = 15.596;
    public static final double FROST_MOON_PERIOD_DAYS = 38.820;
    public static final double SKY_RING_PERIOD_DAYS = 2.501 / 24.0;

    // SkyRingLayout rotates a surface observer toward -Z and the orbit toward +Z.
    // The local solar hour therefore advances by the sum of these angular rates.
    private static final double SOLAR_TURNS = 1d / CHORDA_ROTATION_DAYS + 1d / CHORDA_ORBIT_PERIOD_DAYS;

    private TidalEphemeris() {}

    public static void registerEvents() {
        CampaignClock.registerEvents();
    }

    public static double currentEpochDays() {
        return CampaignClock.days();
    }

    public static boolean astronomical() {
        return CampaignClock.isAstronomical();
    }

    public static boolean switchClock(boolean realTime) {
        return CampaignClock.switchMode(realTime);
    }

    /** Rebase all bodies together. Does not change wave timers, fleets or vanilla planets. */
    public static void setEpochDays(double days) {
        CampaignClock.setDays(days);
    }

    private static double longitude(Sector sector) {
        var v = sector.tile.v;
        return Math.atan2(v.z, v.x) / (2d * Math.PI);
    }

    private static double homeLongitude() {
        return DetunedSectors.brokenMoonIslands == null ? 0d : longitude(DetunedSectors.brokenMoonIslands.sector);
    }

    static double firstDawn() {
        // Day one, a quarter-turn after local midnight at Broken Moon Islands.
        return (1.25d + homeLongitude()) / SOLAR_TURNS;
    }

    /** One campaign-wide date, with midnight referenced to the landing site. */
    public static long campaignDay() {
        return (long)Math.floor(currentEpochDays() * SOLAR_TURNS - homeLongitude() + 1e-10);
    }

    /** Normalized local solar dial, with the barycentre overhead at 12:00. */
    public static int localMinute(Sector sector) {
        double meridian = sector == null || sector.planet != DetunedPlanets.chorda || sector.tile == null
            || sector.preset == DetunedSectors.skyRingHub ? homeLongitude() : longitude(sector);
        double turns = currentEpochDays() * SOLAR_TURNS - meridian + 1e-10;
        return (int)((turns - Math.floor(turns)) * 1440d);
    }

    public static float orbitAngleDeg(double epochDays, float initialOffsetDeg, double periodDays) {
        double phase = (epochDays % periodDays) / periodDays * 360.0 + initialOffsetDeg;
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

    /** Both flood and ebb drive the turbines. Each moon has two tides per local lunar day. */
    public static float currentMultiplier(Sector sector, double days) {
        return currents(sector, days, null);
    }

    /** The power envelope is unsigned. The signed tide distinguishes flood from ebb. */
    public static float currents(Sector sector, double days, Vec2 out) {
        double meridian = sector != null && sector.planet == DetunedPlanets.chorda && sector.tile != null
            ? longitude(sector) : homeLongitude();
        double rotation = chordaRotationDeg(days) - 360d * meridian;
        double tide = Math.toRadians(rotation + tideMoonAngleDeg(days));
        double frost = Math.toRadians(rotation + frostMoonAngleDeg(days));
        float power = (float)(1d - .4d * Math.cos(4d * tide) - .1d * Math.cos(4d * frost));
        if (out != null) out.set(power, (float)(.8d * Math.sin(2d * tide) + .2d * Math.sin(2d * frost)));
        return power;
    }

    public static float skyRingAngleDeg(double epochDays) {
        return orbitAngleDeg(epochDays, 0f, SKY_RING_PERIOD_DAYS);
    }

    public static float skyRingAngleDeg() {
        return skyRingAngleDeg(currentEpochDays());
    }
}
