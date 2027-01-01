package detunedstring.world.planet;

import arc.Core;
import arc.Events;
import arc.util.Time;
import detunedstring.content.DetunedSectors;
import mindustry.game.EventType.*;
import mindustry.game.Rules;
import mindustry.game.Universe;
import mindustry.gen.Call;
import mindustry.io.JsonIO;

import static mindustry.Vars.*;

/** One astronomical offset per campaign profile. The vanilla timeline is read-only. */
final class CampaignClock {
    private static final String epoch = "detuned-string-chorda-epoch";
    private static final String checkpoint = epoch + "-seconds";
    private static final String astronomical = "detuned-string-astronomical-clock";
    private static final double daysPerSecond = 60d / 86_400d;
    private static String cached;
    private static double offset = Double.NaN;
    private static Universe restored;
    private static int clientSecond = -1;
    private static double clientFraction;

    private CampaignClock() {}

    static void registerEvents() {
        Events.on(RulesLoadEvent.class, e -> enter(e.rules, e.fromSave));
        // Continue / direct SaveSlot.load can bypass Control.playSector.
        Events.on(SaveLoadEvent.class, e -> {
            if (!e.isMap) enter(state.rules, true);
        });
        Events.on(SaveWriteEvent.class, e -> {
            if (!net.client() && state.isCampaign() && Core.settings.has(epoch)) {
                Core.settings.put(checkpoint, universe.secondsf());
            }
        });
        Events.on(WorldLoadEvent.class, e -> clientSecond = -1);
        Events.run(Trigger.beforeGameUpdate, () -> {
            if (!net.client() || !state.isCampaign()) return;
            // Snap to the server's whole seconds. The client's secondsf() contains
            // a stale fraction from its own single-player campaign.
            int second = universe.seconds();
            clientFraction = second != clientSecond ? 0d : Math.min(1d, clientFraction + Time.delta / 60d);
            clientSecond = second;
        });
    }

    private static void enter(Rules rules, boolean fromSave) {
        if (net.client() || rules.sector == null || DetunedSectors.brokenMoonIslands == null) return;
        rules.tags.put(astronomical, Boolean.toString(isAstronomical()));
        var home = DetunedSectors.brokenMoonIslands.sector;
        double base = hostOffset();
        if (!Double.isFinite(base)) {
            // Recover an imported profile, but never rewind an existing one from an older sector.
            base = fromSave ? parse(rules.tags.get(epoch)) : Double.NaN;
            boolean first = rules.sector == home && !fromSave && home.info.attempts == 1
                && home.save == null && !home.info.wasCaptured;
            if (first) {
                base = TidalEphemeris.firstDawn() - universe.secondsf() * daysPerSecond;
            } else if (!Double.isFinite(base)) {
                if (rules.sector != home && home.save == null && home.info.attempts == 0 && !home.info.wasCaptured) return;
                // Older campaigns already past the landing keep their accumulated playtime.
                base = TidalEphemeris.firstDawn();
            }
            store(base);
        }
        rules.tags.put(epoch, Core.settings.getString(epoch));
    }

    private static double parse(String raw) {
        if (raw != cached) {
            cached = raw;
            try {
                offset = raw == null ? Double.NaN : Double.parseDouble(raw);
            } catch (NumberFormatException ignored) {
                offset = Double.NaN;
            }
        }
        return offset;
    }

    private static double hostOffset() {
        double base = parse(Core.settings.getString(epoch, null));
        if (restored != universe) {
            restored = universe;
            // Universe persists integer seconds in ten-second intervals. Recover the
            // fraction and trailing seconds from the most recent campaign save once.
            double tail = Core.settings.getFloat(checkpoint, 0f) - universe.secondsf();
            if (Double.isFinite(base) && tail > 0d && tail < 11d) {
                base += tail * daysPerSecond;
                store(base);
            }
        }
        return base;
    }

    private static void store(double base) {
        Core.settings.put(epoch, Double.toString(base));
        Core.settings.put(checkpoint, universe.secondsf());
    }

    static boolean isAstronomical() {
        if (net != null && net.client()) {
            return state != null && state.rules != null && "true".equals(state.rules.tags.get(astronomical));
        }
        return Core.settings != null && Core.settings.getBool(astronomical, false);
    }

    static boolean switchMode(boolean realTime) {
        if (net.client() || realTime == isAstronomical()) return false;
        Core.settings.put(astronomical, realTime);
        if (state.isCampaign()) {
            state.rules.tags.put(astronomical, Boolean.toString(realTime));
            if (net.server()) Call.setRule("tags", JsonIO.write(state.rules.tags));
        }
        // Rebuild every parent's and child's world position before the next pick or draw.
        // Do not rebase the separate campaign epoch or change the simulation's seconds.
        universe.updateGlobal();
        return true;
    }

    static double days() {
        if (isAstronomical()) return (System.currentTimeMillis() - TidalEphemeris.UTC_EPOCH_MILLIS) / 86_400_000d;
        if (universe == null || state == null) return TidalEphemeris.firstDawn();
        boolean client = net.client();
        double base = client ? parse(state.rules.tags.get(epoch)) : hostOffset();
        // Before the first flight the star map previews the arrival lighting.
        if (!Double.isFinite(base)) return TidalEphemeris.firstDawn();
        int second = universe.seconds();
        double elapsed = client ? second + (clientSecond == second ? clientFraction : 0d) : universe.secondsf();
        return base + elapsed * daysPerSecond;
    }

    static void setDays(double days) {
        if (!Double.isFinite(days)) throw new IllegalArgumentException("Non-finite epoch");
        if (net.client()) throw new IllegalStateException("Only the campaign host can change time");
        store(days - universe.secondsf() * daysPerSecond);
        if (state.isCampaign()) {
            state.rules.tags.put(epoch, Core.settings.getString(epoch));
            if (net.server()) Call.setRule("tags", JsonIO.write(state.rules.tags));
        }
    }
}
