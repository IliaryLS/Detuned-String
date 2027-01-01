package detunedstring.world.blocks.storage;

import arc.Core;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Strings;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.entities.units.DetunedMcvUnit;
import detunedstring.world.mcv.McvCoreBuild;
import detunedstring.world.planet.TidalEphemeris;
import detunedstring.world.water.WaterSurface;
import mindustry.core.NetServer;
import mindustry.ctype.Content;
import mindustry.ctype.UnlockableContent;
import mindustry.gen.Building;
import mindustry.graphics.Pal;
import mindustry.logic.LAccess;
import mindustry.type.Liquid;
import mindustry.ui.Bar;
import mindustry.world.Tile;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.meta.Stat;
import mindustry.world.meta.StatUnit;

import static mindustry.Vars.*;

/** A deployed marine core is both a current generator and a battery. */
public class MarineCoreBlock extends CoreBlock {
    public float powerProduction = 1f;
    private final Seq<Tile> footprint = new Seq<>();

    public MarineCoreBlock(String name) {
        super(name);
        hasPower = outputsPower = consumesPower = true;
        hasLiquids = true;
        sync = true;
        buildType = MarineCoreBuild::new;
    }

    @Override
    public boolean consumesLiquid(Liquid liquid) {
        // Independent tanks must not react with a different liquid waiting in an input pipe.
        return true;
    }

    @Override
    public void setStats() {
        super.setStats();
        stats.add(Stat.basePowerGeneration, powerProduction * 60f, StatUnit.powerSecond);
    }

    @Override
    public void setBars() {
        super.setBars();
        removeBar("liquid");
        addBar("current", (MarineCoreBuild b) -> new Bar(
            () -> Core.bundle.format("bar.poweroutput", Strings.fixed(b.getPowerProduction() * 60f, 1)),
            () -> Pal.powerBar, () -> b.getPowerProduction() / (powerProduction * 1.5f)));
    }

    public class MarineCoreBuild extends McvCoreBuild {
        private PowerGraph registered;

        public MarineCoreBuild() {
            super(MarineCoreBlock.this);
        }

        // PowerGraph.add classifies buffered producers only as batteries. Rejoin the
        // generation list whenever a node rebuilds or merges the network.
        private void joinGrid() {
            if (power.graph != registered) {
                registered = power.graph;
                registered.producers.addUnique(this);
            }
        }

        @Override
        public void onProximityAdded() {
            super.onProximityAdded();
            joinGrid();
        }

        @Override
        public void updateTile() {
            super.updateTile();
            joinGrid();
        }

        @Override
        public float getPowerProduction() {
            if (!enabled || !isValid() || !tile.getLinkedTiles(footprint).allMatch(WaterSurface::water)) return 0f;
            // Custom games have no running campaign clock. Advance at the same 60x rate there.
            double days = state.isCampaign() || TidalEphemeris.astronomical()
                ? TidalEphemeris.currentEpochDays() : state.tick / 86400d;
            return powerProduction * TidalEphemeris.currentMultiplier(state.getSector(), days);
        }

        // Keep each core's actual share in its own native LiquidModule. Conduits
        // then see the correct fill ratio, and saves never duplicate a shared pool.
        public float stored(Liquid liquid) {
            float total = 0f;
            var cores = team.cores();
            for (int i = 0; i < cores.size; i++) {
                var other = cores.get(i);
                if (other.block == block) total += other.liquids.get(liquid);
            }
            return total;
        }

        private int stores() {
            return team.cores().count(c -> c.block == block);
        }

        public float space(Liquid liquid) {
            return Math.max(0f, stores() * liquidCapacity - stored(liquid));
        }

        private void distribute(Liquid liquid, float total) {
            int count = stores();
            if (count == 0) return;
            float share = Mathf.clamp(total / count, 0f, liquidCapacity);
            var cores = team.cores();
            for (int i = 0; i < cores.size; i++) {
                var other = cores.get(i);
                if (other.block == block) other.liquids.set(liquid, share);
            }
        }

        @Override
        public void onProximityUpdate() {
            super.onProximityUpdate();
            if (!world.isGenerating() && stores() > 1) {
                for (Liquid liquid : content.liquids()) distribute(liquid, stored(liquid));
            }
        }

        @Override
        public boolean acceptLiquid(Building source, Liquid liquid) {
            return source != null && source.team == team && source.block != block && space(liquid) > 0f;
        }

        @Override
        public void handleLiquid(Building source, Liquid liquid, float amount) {
            if (amount > 0f && Float.isFinite(amount) && acceptLiquid(source, liquid)) {
                distribute(liquid, stored(liquid) + amount);
            }
        }

        public float withdraw(Liquid liquid, float amount) {
            if (!(amount > 0f)) return 0f;
            float total = stored(liquid);
            float taken = Math.min(total, amount);
            if (taken > 0f) distribute(liquid, total - taken);
            return taken;
        }

        @Override
        public double sense(Content what) {
            return what instanceof Liquid liquid ? stored(liquid) : super.sense(what);
        }

        @Override
        public double sense(LAccess sensor) {
            if (sensor == LAccess.liquidCapacity) return stores() * liquidCapacity;
            if (sensor == LAccess.totalLiquids) {
                float total = 0f;
                var cores = team.cores();
                for (int i = 0; i < cores.size; i++) {
                    var other = cores.get(i);
                    if (other.block == block) total += other.liquids.sum((l, a) -> a);
                }
                return total;
            }
            return super.sense(sensor);
        }

        @Override
        public void setProp(UnlockableContent what, double value) {
            if (what instanceof Liquid liquid) {
                if (Double.isFinite(value)) distribute(liquid, (float)value);
            } else {
                super.setProp(what, value);
            }
        }

        /** Called only after this core has been successfully removed from its team. */
        public void seal(DetunedMcvUnit ship) {
            ship.storedPower = Mathf.clamp(power.status) * consPower.capacity;
            liquids.each((liquid, local) -> {
                float total = stored(liquid) + local;
                float keep = Math.min(stores() * liquidCapacity, total);
                distribute(liquid, keep);
                if (total > keep) ship.carriedLiquids.put(liquid, total - keep);
            });
            syncStores();
        }

        public void unpack(DetunedMcvUnit ship) {
            power.status = Mathf.clamp(ship.storedPower / consPower.capacity);
            for (var entry : ship.carriedLiquids) {
                distribute(entry.key, stored(entry.key) + entry.value);
            }
            ship.carriedLiquids.clear();
            ship.storedPower = 0f;
            placed(); // Direct tile replacement skips the native node auto-link hook.
            syncStores();
        }

        private void syncStores() {
            if (net.server()) {
                for (CoreBuild other : team.cores()) if (other.block == block) NetServer.syncBuilding(other);
            }
        }

        // Item inventory is already synchronized by the native core protocol.
        @Override
        public void writeSync(Writes out) {
            out.f(power.status);
            liquids.write(out);
        }

        @Override
        public void readSync(Reads in, byte revision) {
            power.status = Mathf.clamp(in.f());
            liquids.read(in, false);
        }

        @Override
        public byte version() {
            return 2;
        }

        @Override
        public void read(Reads in, byte revision) {
            super.read(in, revision);
            // Old CoreBlock saves stored raw HP against the default 2x2 health.
            if (revision < 2) health = Mathf.clamp(health / 160f) * maxHealth;
        }

        @Override
        public void displayBars(Table table) {
            super.displayBars(table);
            // Building.display fixes individual bars at 18px. The tank group needs its full preferred height.
            table.defaults().reset();
            table.table(rows -> {
                for (Liquid liquid : content.liquids()) {
                    rows.collapser(t -> t.add(new Bar(
                        () -> liquid.localizedName + " " + Strings.fixed(stored(liquid), 1) + "/" + (int)(liquidCapacity * stores()),
                        liquid::barColor, () -> liquids.get(liquid) / liquidCapacity)).growX().height(18f).pad(4f),
                        false, () -> stored(liquid) > .001f).growX().row();
                }
            }).growX().row();
        }
    }
}
