package detunedstring.world.campaign;

import mindustry.type.Sector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** A read-only snapshot for a single planning session. No launch or capture flags are written. */
public final class SeaChart {
    public enum Kind { base, passage, unknown, locked, land, orbital }

    public final Sector origin;
    private final Kind[] kinds;
    private final Sector[] previous;

    public SeaChart(Sector origin, Set<Sector> passages) {
        this.origin = origin;
        var sectors = origin.planet.sectors;
        kinds = new Kind[sectors.size];
        previous = new Sector[sectors.size];
        for (Sector sector : sectors) {
            kinds[sector.id] = classify(sector, passages);
        }

        // Unit cost per shared grid edge. Sector.near() without a callback returns a shared scratch Seq.
        var queue = new ArrayDeque<Sector>();
        previous[origin.id] = origin;
        queue.add(origin);
        while (!queue.isEmpty()) {
            Sector at = queue.remove();
            at.near(next -> {
                if (previous[next.id] != null) return;
                switch (kind(next)) {
                    case base, passage, unknown -> {
                        previous[next.id] = at;
                        // A story landing can be a destination, never a shortcut through an unclaimed map.
                        if (next.preset == null || next.hasBase() && next.isCaptured()) queue.add(next);
                    }
                }
            });
        }
    }

    private Kind classify(Sector sector, Set<Sector> passages) {
        if (sector.tile.tiles.length == 0) return Kind.orbital;
        // A generated water battlefield is authoritative even if a later revision of
        // the globe moves the estimated coastline across the centre of the sector.
        if (sector.preset == null) {
            if (passages.contains(sector)) return Kind.passage;
            if (FleetSea.saved(sector) || (sector == mindustry.Vars.state.getSector() && FleetSea.active())) return Kind.unknown;
        }
        if (sector == origin) return Kind.base;
        if (sector.preset != null) {
            if (!StoryLanding.unlocked(sector)) return Kind.locked;
            if (!StoryLanding.coastal(sector)) return Kind.land;
        }
        if (sector.hasBase()) return Kind.base;
        if (sector.isShielded() || sector.preset != null && sector.preset.locked()) return Kind.locked;
        // Chorda's globe clamps sea level and everything below it to zero. This is a
        // chart estimate at the sector centre, not a claim about every tile in a generated map.
        if (sector.preset == null && sector.planet.generator.getHeight(sector.tile.v) > 0f) return Kind.land;
        return Kind.unknown;
    }

    public Kind kind(Sector sector) {
        return kinds[sector.id];
    }

    public List<Sector> route(Sector target) {
        if (target == null || target == origin || target.planet != origin.planet
            || target.id < 0 || target.id >= previous.length || origin.planet.sectors.get(target.id) != target
            || previous[target.id] == null) {
            return List.of();
        }
        List<Sector> path = new ArrayList<>();
        for (Sector s = target; s != origin; s = previous[s.id]) path.add(s);
        path.add(origin);
        Collections.reverse(path);
        // Unresolved encounters cannot be used as stepping stones into the next unknown sea.
        if (kind(origin) == Kind.unknown && path.stream().skip(1).anyMatch(s -> kind(s) == Kind.unknown)) return List.of();
        return path;
    }

    public Sector firstStop(List<Sector> path) {
        for (Sector s : path) if (s != origin && kind(s) == Kind.unknown) return s;
        return path.isEmpty() ? null : path.get(path.size() - 1);
    }
}
