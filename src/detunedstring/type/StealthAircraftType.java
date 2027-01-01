package detunedstring.type;

import arc.Core;
import arc.graphics.g2d.Draw;
import arc.scene.ui.layout.Table;
import arc.struct.IntFloatMap;
import arc.util.Strings;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.world.radar.AirRadar;
import detunedstring.world.radar.RadarStats;
import mindustry.Vars;
import mindustry.entities.abilities.Ability;
import mindustry.game.Team;
import mindustry.gen.EntityMapping;
import mindustry.gen.Unit;
import mindustry.gen.UnitEntity;
import mindustry.type.UnitType;

import static detunedstring.DetunedStringMod.name;

/** Configurable airframe template. Append the ability so existing saved ability slots keep their indices. */
public class StealthAircraftType extends UnitType {
    private static int entityId = -1;
    public float stealthStrength = 1f;
    public float detectionRange = 104f, scanInterval = 12f, contactDuration = 30f;
    public float attackExposure = 45f, cruiseAlpha = 0.31f;
    public int exposureWeapon = 0;
    private int slot;

    public static void register() {
        if (entityId < 0) entityId = EntityMapping.register(name("stealth-airframe"), Airframe::new);
    }

    public StealthAircraftType(String name) {
        super(name);
        constructor = Airframe::new;
        flying = true;
        fogRadius = 0;
        drawMinimap = false;
    }

    @Override
    public void init() {
        if (!(stealthStrength > 0f) || !Float.isFinite(stealthStrength) || !(scanInterval > 0f))
            throw new IllegalArgumentException("Invalid stealth profile " + name);
        slot = abilities.size;
        abilities.add(new AirStealth());
        super.init();
    }

    @Override
    public void setStats() {
        super.setStats();
        stats.useCategories = true;
        RadarStats.add(this);
    }

    public boolean concealed(Unit unit, Team viewer) {
        return !unit.dead && unit.abilities.length > slot && unit.abilities[slot].data <= 0f
            && (!(unit instanceof Airframe frame) || !frame.contact(viewer));
    }

    @Override
    public boolean targetable(Unit unit, Team viewer) {
        return super.targetable(unit, viewer) && (viewer == unit.team ||
            (!concealed(unit, viewer) && !unit.inFogTo(viewer)));
    }

    @Override
    public void applyColor(Unit unit) {
        super.applyColor(unit);
        if (concealed(unit, Vars.player.team())) Draw.alpha(cruiseAlpha);
    }

    @Override
    public void drawCell(Unit unit) {
        if (!concealed(unit, Vars.player.team())) {
            super.drawCell(unit);
        } else {
            Draw.color(cellColor(unit), cruiseAlpha);
            Draw.rect(cellRegion, unit.x, unit.y, unit.rotation - 90f);
            Draw.reset();
        }
    }

    /** A separate timer per observing team. Only active contacts travel in saves and snapshots. */
    public static class Airframe extends UnitEntity {
        private final IntFloatMap contacts = new IntFloatMap(2);
        private Team owner;

        boolean contact(Team viewer) {
            return viewer != null && owner == team && contacts.get(viewer.id, 0f) > 0f;
        }

        public void detectedBy(Team observer, float duration) {
            if (duration > 0f && observer != team) contacts.put(observer.id, duration);
        }

        void decay() {
            if (owner != team) {
                owner = team;
                contacts.clear();
            }
            if (contacts.size == 0) return;
            var it = contacts.entries();
            while (it.hasNext()) {
                var entry = it.next();
                if (entry.value <= Time.delta) it.remove();
                else contacts.put(entry.key, entry.value - Time.delta);
            }
        }

        private void writeContacts(Writes out) {
            // No friendly or derelict observations, hence at most 255 records.
            out.b(owner == team ? contacts.size : 0);
            if (owner == team) for (var e : contacts.entries()) {
                out.b(e.key);
                out.f(e.value);
            }
        }

        private void readContacts(Reads in) {
            contacts.clear();
            owner = team;
            for (int i = in.ub(); i > 0; i--) contacts.put(in.ub(), in.f());
        }

        @Override public int classId() { return entityId; }
        @Override public void write(Writes out) {
            super.write(out);
            out.b(1);
            writeContacts(out);
        }
        @Override public void read(Reads in) {
            super.read(in);
            if (in.ub() != 1) throw new IllegalArgumentException("Unsupported air radar save");
            readContacts(in);
        }
        public void readLegacy(Reads in) { super.read(in); }
        @Override public void writeSync(Writes out) {
            super.writeSync(out);
            writeContacts(out);
        }
        @Override public void readSync(Reads in) {
            super.readSync(in);
            readContacts(in);
        }
    }

    /** The native data slot carries only the global, weapon-induced exposure. */
    private class AirStealth extends Ability {
        private float scan, previousHeat;
        private int shots;

        @Override public String getBundle() { return "ability.detuned-string-air-stealth"; }

        @Override public void addStats(Table table) {
            super.addStats(table);
            table.add(Core.bundle.format(getBundle() + ".strength", Strings.autoFixed(stealthStrength, 2)));
            table.row();
            table.add(Core.bundle.format(getBundle() + ".contact", Strings.autoFixed(contactDuration / 60f, 2)));
            table.row();
            if (exposureWeapon >= 0 && exposureWeapon < weapons.size) {
                table.add(Core.bundle.format(getBundle() + ".attack", Strings.autoFixed(attackExposure / 60f, 2)));
                table.row();
            }
        }

        @Override
        public void update(Unit unit) {
            if (Vars.net.client() || !unit.isValid()) return;
            if (!(unit instanceof Airframe frame)) return;
            frame.decay();
            data = Math.max(0f, data - Time.delta);
            if (exposureWeapon >= 0 && exposureWeapon < unit.mounts.length) {
                var mount = unit.mounts[exposureWeapon];
                if (mount.charging || mount.totalShots > shots || mount.heat > previousHeat) {
                    data = Math.max(data, attackExposure);
                }
                shots = mount.totalShots;
                previousHeat = mount.heat;
            }
            if ((scan -= Time.delta) <= 0f) {
                scan = scanInterval;
                AirRadar.scan(frame, StealthAircraftType.this);
            }
        }
    }
}
