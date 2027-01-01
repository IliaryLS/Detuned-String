package detunedstring.world.campaign;

import arc.Events;
import arc.math.geom.Point2;
import arc.struct.ObjectIntMap;
import detunedstring.world.campaign.FleetPlans.Ship;
import detunedstring.world.mcv.McvVictory;
import mindustry.content.Blocks;
import mindustry.game.EventType;
import mindustry.game.Schematic;
import mindustry.game.Schematics;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.logic.LVar;
import mindustry.type.ItemSeq;
import mindustry.type.Sector;
import mindustry.type.UnitType;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.storage.CoreBlock;

import java.util.List;

import static detunedstring.DetunedStringMod.name;
import static mindustry.Vars.*;

/** A landing lives in the original story map. Never simulate a base, even for a mobile occupation. */
public final class StoryLanding {
    static final String tag = name("fleet-landing");
    private static final String anchor = name("fleet-drop");
    private static final String baseCap = name("fleet-base-cap");
    private static final String staging = "staging", fighting = "fighting", lost = "lost";

    private StoryLanding() {}

    static boolean surface(Sector s) {
        return s != null && s.preset != null && s.planet == content.planet(name("chorda")) && s.tile.tiles.length > 0;
    }

    static boolean supported(Sector s) {
        return surface(s) && (s.id == 15 || s.id == 63);
    }

    static boolean coastal(Sector s) {
        // The accelerator owns the first landing on Broken Moon. Shoal has no navigable edge.
        return supported(s) || surface(s) && s.id == 41 && s.hasBase();
    }

    public static boolean prerequisite(Sector s) {
        if (!surface(s)) return true;
        int previous = switch (s.id) {
            case 15 -> 41;
            case 2 -> 15;
            case 63 -> 2;
            default -> -1;
        };
        if (previous < 0) return true;
        var before = s.planet.sectors.get(previous);
        return before.info.wasCaptured;
    }

    static boolean unlocked(Sector s) {
        return prerequisite(s) && !s.isShielded() && (!s.preset.locked() || s.hasBase());
    }

    static boolean canLead(Sector s) {
        return supported(s) && unlocked(s) && (s.save == null || saved(s) || retry(s));
    }

    public static boolean active() {
        return supported(state.getSector()) && state.rules.tags.containsKey(tag);
    }

    private static String marker(Sector s) {
        return supported(s) && s.save != null && s.save.meta != null ? s.save.meta.rules.tags.get(tag) : null;
    }

    static boolean retry(Sector s) {
        return lost.equals(marker(s));
    }

    public static boolean saved(Sector s) {
        String marker = marker(s);
        return marker != null && !lost.equals(marker);
    }

    static void generate(Sector s) {
        if (!canLead(s) || saved(s)) throw new IllegalStateException("Invalid story landing");
        // FileMapGenerator normally places the *last* launch schematic and its cargo.
        var preset = s.preset;
        boolean custom = preset.overrideLaunchDefaults, loadout = preset.allowLaunchLoadout;
        try {
            preset.overrideLaunchDefaults = true;
            preset.allowLaunchLoadout = false;
            world.loadSector(s);
        } finally {
            preset.overrideLaunchDefaults = custom;
            preset.allowLaunchLoadout = loadout;
        }
        var rules = state.rules;
        int drop = s.id == 15 ? Point2.pack(248, 92) : Point2.pack(224, 92);
        if (!(world.build(drop) instanceof CoreBlock.CoreBuild core) || core.team != rules.defaultTeam)
            throw new IllegalStateException("Story launch site missing");
        rules.tags.put(tag, staging);
        // Fleet arrivals need the coast beyond the laboratory teaching corridor.
        if (s.id == 15 && rules.limitMapArea) Call.setMapArea(0, 0, world.width(), world.height());
        rules.tags.put(anchor, String.valueOf(drop));
        rules.canGameOver = false;
        rules.tags.put(baseCap, String.valueOf(rules.unitCap));
        for (var c : rules.defaultTeam.cores().copy()) c.tile.remove();
        s.info.spawnPosition = drop;
        s.info.hasCore = false;
        s.info.attempts++;
        if (s.id == 63) openCity();
    }

    // The city prologue restricts play to the southern jetty and creates a free core if
    // the starter goes missing. Only a fleet-first instance starts at the open-map phase.
    private static void openCity() {
        var script = (LogicBuild)world.build(9, 5);
        if (!script.code.contains("L_host:") || !script.code.contains("L_phase_live:"))
            throw new IllegalStateException("City prologue changed");
        script.updateCode(script.code.replace("L_host:", "L_host:\njump L_phase_live always 0 0"));
        cityMemory(10, 2);
        cityMemory(19, 100);
        state.rules.objectiveFlags.add("ec_open1");
        state.rules.objectiveFlags.add("ec_open2");
        state.rules.limitMapArea = false;
        state.rules.waves = state.rules.waveTimer = true;
        state.rules.winWave = 91;
    }

    static void cityMemory(int index, int number) {
        if (!(world.build(4, 4) instanceof MemoryBuild cell)) return;
        var address = new LVar("address");
        var value = new LVar("value");
        address.setnum(index);
        value.setnum(number);
        cell.write(address, value);
    }

    static void enlist(FleetVoyages fleet, List<Ship> members, Sector via) {
        var rules = state.rules;
        if (EbbMission.active() && rules.limitMapArea) Call.setMapArea(0, 0, world.width(), world.height());
        if (!active()) {
            var core = rules.defaultTeam.core();
            if (core == null) return;
            rules.tags.put(anchor, String.valueOf(core.pos()));
            rules.tags.put(baseCap, String.valueOf(rules.unitCap));
        }
        rules.tags.put(tag, fighting);
        fleet.encounter.enlist(members, via);
        capacity(0);
        guard();
    }

    // The maps have zero base capacity. UnitComp.add checks caps even while reading
    // the save. Cover only the largest surviving type count beyond native capacity.
    // Recompute after a core change and before writing the rules to disk.
    static void capacity(int incoming) {
        var r = state.rules;
        if (!r.tags.containsKey(baseCap)) return;
        var counts = new ObjectIntMap<UnitType>();
        int needed = incoming;
        // TeamData.countType is rebuilt on the next logic tick. A load immediately
        // followed by a save must use the entities already in the world.
        for (var u : Groups.unit) {
            if (u.team == r.defaultTeam && u.isValid() && !u.spawnedByCore && u.type.useUnitCap && FleetPlans.oceanGoing(u.type)) {
                needed = Math.max(needed, 1 + counts.increment(u.type, 0, 1));
            }
        }
        int bonus = r.unitCapVariable && r.defaultTeam.core() != null ? r.defaultTeam.data().unitCap : 0;
        r.unitCap = Math.max(r.tags.getInt(baseCap, 0), needed - bonus);
    }

    // Logic assumes that loading a campaign save means a core exists. Correct that before
    // the engine samples defeat, including the first paused frame after a direct continue.
    static void guard() {
        if (net.client() || state.isEditor() || state.gameOver || !surface(state.getSector())) return;
        StoryMission.rules();
        if (!active() || net.active()) return;
        var s = state.getSector();
        state.rules.canGameOver = false;
        boolean base = state.rules.defaultTeam.core() != null;
        if (s.info.hasCore != base) {
            capacity(0);
            s.info.hasCore = base;
            s.saveInfo();
        }
    }

    static void update(FleetVoyages fleet) {
        boolean surviving = fleet.encounter.surviving();
        if (staging.equals(state.rules.tags.get(tag)) || surviving || fleet.team.core() != null
            || McvVictory.hasMobile(fleet.team) || state.gameOver) return;
        state.rules.tags.put(tag, lost);
        state.gameOver = true;
        Events.fire(new EventType.GameOverEvent(state.rules.waveTeam));
    }

    public static boolean canLaunch() {
        return active() && state.isGame() && !net.active() && !state.gameOver && !state.isEditor()
            && !staging.equals(state.rules.tags.get(tag)) && state.rules.defaultTeam.core() == null
            && unlocked(state.getSector());
    }

    public static boolean launcher(Sector from) {
        var here = state.getSector();
        return from != null && from != here && from.planet == here.planet && from.hasBase()
            && !from.isAttacked() && from.info.bestCoreType instanceof CoreBlock;
    }

    /** Same payment as PlanetDialog, but place the loadout in this very world. */
    public static boolean launch(Sector from, Schematic schematic, ItemSeq cargo) {
        if (!canLaunch() || !launcher(from) || schematic == null || cargo == null) return false;
        var dest = state.getSector();
        var team = state.rules.defaultTeam;
        var drop = world.tile(Integer.parseInt(state.rules.tags.get(anchor)));
        var center = schematic.tiles.find(t -> t.block instanceof CoreBlock);
        if (drop == null || center == null || center.block.size > from.info.bestCoreType.size) return false;
        int cap = (int)(from.planet.launchCapacityMultiplier * center.block.itemCapacity);
        for (var item : content.items()) if (cargo.get(item) < 0 || cargo.get(item) > cap) return false;
        var cost = schematic.requirements();
        cost.add(cargo);
        if (!from.items().has(cost)) return false;
        // Schematics.placeLoadout removes obstructions. A late launch must never erase a
        // player's buildings or clear a defended site on their behalf.
        for (var t : schematic.tiles) {
            if (t != center && t.block instanceof CoreBlock) return false;
            int offset = -(t.block.size - 1) / 2;
            for (int dx = 0; dx < t.block.size; dx++) for (int dy = 0; dy < t.block.size; dy++) {
                var tile = world.tile(drop.x + t.x - center.x + offset + dx, drop.y + t.y - center.y + offset + dy);
                if (tile == null || tile.block() != Blocks.air) return false;
            }
        }
        Schematics.placeLoadout(schematic, drop.x, drop.y, team);
        team.core().items.add(cargo);
        from.removeItems(cost);
        dest.info.origin = from;
        dest.info.destination = from;
        dest.info.hasCore = true;
        dest.info.spawnPosition = drop.pos();
        capacity(0);
        Events.fire(new EventType.SectorLaunchLoadoutEvent(dest, from, schematic));
        Events.fire(new EventType.SectorLaunchEvent(dest));
        StoryMission.update();
        if (!headless) control.saves.saveSector(dest);
        return true;
    }
}
