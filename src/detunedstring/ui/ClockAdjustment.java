package detunedstring.ui;

import detunedstring.world.planet.TidalEphemeris;

/** Compares consecutive readings in one live session. Never persists the player's wall clock. */
final class ClockAdjustment {
    private static final long toleranceMillis = 2_000L;
    static final long towerMillis = TidalEphemeris.UTC_EPOCH_MILLIS + (22 * 60 + 4) * 60_000L;
    private boolean armed;
    private long previousMillis, previousNanos;

    void reset() {
        armed = false;
    }

    static boolean atTower(long millis) {
        return millis >= towerMillis && millis < towerMillis + 60_000L;
    }

    boolean sample(boolean enabled, long millis, long nanos) {
        long elapsed = nanos - previousNanos;
        long drift = millis - previousMillis - elapsed / 1_000_000L;
        boolean changed = enabled && armed && elapsed >= 0 && Math.abs(drift) >= toleranceMillis;
        previousMillis = millis;
        previousNanos = nanos;
        armed = enabled;
        return changed;
    }
}
