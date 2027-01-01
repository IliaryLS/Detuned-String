package detunedstring.world.campaign;

import arc.Core;
import arc.Events;
import arc.struct.StringMap;
import arc.util.Log;
import detunedstring.content.ChordaSea;
import mindustry.content.Blocks;
import mindustry.core.GameState;
import mindustry.game.EventType;
import mindustry.net.WorldReloader;
import mindustry.type.Sector;
import mindustry.world.Tile;

import static detunedstring.DetunedStringMod.name;
import static mindustry.Vars.*;

/** Only actual fleet arrivals can create coreless, independently resolved encounters. */
public final class FleetSea {
    static final String tag = name("fleet-sea");
    static final int size = 256;
    static final float apothem = 104f;

    private FleetSea() {}

    public static boolean active() {
        Sector here = state.getSector();
        return here != null && here.preset == null && here.planet == content.planet(name("chorda"))
            && state.rules.tags.containsKey(tag);
    }

    public static boolean saved(Sector sector) {
        return sector.preset == null && sector.save != null && sector.save.meta != null
            && sector.save.meta.rules.tags.containsKey(tag);
    }

    public static String status(Sector sector) {
        var rules = sector == state.getSector() && active() ? state.rules : saved(sector) ? sector.save.meta.rules : null;
        return rules == null ? "" : rules.tags.get(SeaEncounter.tag, "");
    }

    public static boolean cleared(Sector sector) {
        return SeaEncounter.Phase.passage.name().equals(status(sector));
    }

    // Logic restores campaign defeat checks and assumes hasCore on loading a save.
    // Apply before Logic evaluates game-over, including on a direct "continue" from the menu.
    static void rules() {
        if (!active()) return;
        state.rules.canGameOver = false;
        state.rules.attackMode = true;
        state.rules.waves = state.rules.waveTimer = false;
        var sector = state.getSector();
        if (!headless && state.rules.mission == null) state.rules.mission = Core.bundle.format("detuned-string.fleet.station", sector.id);
        if (sector.info.hasCore || !sector.info.attack) {
            sector.info.hasCore = false;
            sector.info.attack = true;
            sector.saveInfo();
        }
    }

    static void generate(Sector sector) {
        state.rules.sector = sector;
        state.rules.planet = sector.planet;
        state.rules.env = sector.planet.defaultEnv;
        sector.planet.applyRules(state.rules);
        state.rules.tags.put(tag, "1");
        state.rules.unitCap = Math.max(state.rules.unitCap, 100);
        state.rules.fog = false;
        state.map = new mindustry.maps.Map(StringMap.of("name", sector.name()));
        rules();
        world.loadGenerator(size, size, tiles -> {
            for (int x = 0; x < size; x++) for (int y = 0; y < size; y++) {
                float dx = Math.abs(x - (size - 1) / 2f), dy = Math.abs(y - (size - 1) / 2f);
                float d = Math.max(dx, .5f * dx + .8660254f * dy);
                var floor = d > apothem ? Blocks.empty : d > apothem - 3f ? ChordaSea.water : ChordaSea.deep;
                tiles.set(x, y, new Tile(x, y, floor, Blocks.air, Blocks.air));
            }
        });
    }

    /** Control.playSector treats a coreless save as a lost base and regenerates it. */
    public static void enter(Sector sector) {
        Sector home = FleetPlans.currentBase();
        if (home == null || sector == home || sector.planet != home.planet || sector.preset != null
            || !(saved(sector) || sector.save == null && FleetVoyages.current().canEnter(sector))) return;
        if (sector.save == null && control.saves.getSectorFile(sector).exists()) {
            ui.showErrorMessage("@save.corrupted");
            return;
        }
        ui.planet.hide();
        ui.loadAnd(() -> {
            if (home != FleetPlans.currentBase()) return;
            var saves = control.saves;
            try {
                // The source must be durable before a single ship can appear in another world.
                saves.saveSector(home);
                saves.resetSave();
                var reloader = new WorldReloader();
                reloader.begin();
                if (sector.save == null) {
                    generate(sector);
                    Events.fire(new EventType.RulesLoadEvent(state.rules));
                    logic.play();
                } else {
                    sector.save.load(world.makeSectorContext(sector));
                    rules();
                    Events.fire(new EventType.RulesLoadEvent(state.rules, true));
                    state.set(GameState.State.playing);
                }
                reloader.end();
                player.team(state.rules.defaultTeam);
                var fleets = FleetVoyages.current();
                if (fleets != null) fleets.receive();
                saves.saveSector(sector);
                sector.planet.setLastSector(sector);
                var ship = mindustry.gen.Groups.unit.find(u -> u.team == player.team() && FleetPlans.oceanGoing(u.type));
                if (ship != null) {
                    player.set(ship);
                    Core.camera.position.set(ship);
                    control.input.commandMode = true;
                }
            } catch (RuntimeException error) {
                Log.err(error);
                // Never replace an unreadable destination with a new empty map.
                ui.showException(error);
            }
        });
    }
}
