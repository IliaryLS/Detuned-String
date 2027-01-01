package detunedstring;

import java.lang.reflect.Method;

import static mindustry.Vars.*;

/** Stage a specific AOT day in the installed mod without touching the simulation delta. */
final class UiEphemeris {
    private final Method setEpochDays;
    private final double original;
    private double day;

    UiEphemeris() throws ReflectiveOperationException {
        var sky = mods.locateMod("detuned-string").loader.loadClass("detunedstring.world.planet.TidalEphemeris");
        setEpochDays = sky.getMethod("setEpochDays", double.class);
        original = (double)sky.getMethod("currentEpochDays").invoke(null);
        day = original;
    }

    void setDay(double value) {
        day = value;
        apply();
    }

    void apply() {
        try {
            setEpochDays.invoke(null, day);
            universe.updateGlobal();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Could not stage AOT day " + day, e);
        }
    }

    void restore() {
        setDay(original);
    }
}
