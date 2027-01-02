package detunedstring.world.blocks.storage;

import arc.Core;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.scene.ui.layout.Table;
import arc.util.Strings;
import arc.util.Tmp;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.entities.units.DetunedMcvUnit;
import detunedstring.world.mcv.MarineQuota;
import detunedstring.world.mcv.McvCoreBuild;
import detunedstring.world.water.OceanCurrents;
import detunedstring.world.water.WaterSurface;
import mindustry.core.NetServer;
import mindustry.ctype.Content;
import mindustry.ctype.UnlockableContent;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Iconc;
import mindustry.graphics.Pal;
import mindustry.logic.LAccess;
import mindustry.type.Liquid;
import mindustry.ui.Bar;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.meta.Stat;
import mindustry.world.meta.StatUnit;

import static mindustry.Vars.*;

/** A deployed marine core is both a current generator and a battery. */
public class MarineCoreBlock extends CoreBlock {
    public float powerProduction = 1f;

    public MarineCoreBlock(String name) {
        super(name);
        hasPower = outputsPower = consumesPower = true;
        hasLiquids = true;
        sync = true;
        buildType = MarineCoreBuild::new;
    }

    @Override
    public boolean canPlaceOn(Tile tile, Team team, int rotation) {
        if (tile == null) return false;
        if (state.isEditor()) return true;
        if (state.isCampaign() && team == state.rules.defaultTeam && !unlockedNowHost()) return false;
        var footprint = tile.getLinkedTilesAs(this, tempTiles);
        if (footprint.size != size * size || !footprint.allMatch(t ->
            WaterSurface.water(t) && t.floor().placeableOn && !(t.block() instanceof CoreBlock))) return false;
        // An existing site already reserved its slot. Deploying a vehicle uses
        // McvSystem.canDeployAt and does not create another core.
        if (tile.build instanceof ConstructBuild site && site.current == this && site.team == team && site.tile == tile) return true;
        return state.rules.isInfiniteResources(team) || MarineQuota.count(team, this).available() > 0;
    }

    @Override
    public boolean canReplace(Block other) {
        return !(other instanceof CoreBlock) && super.canReplace(other);
    }

    @Override
    public Rect bounds(int x, int y, Rect out) {
        super.bounds(x, y, out);
        // v160.8 CoreBlock.canReplace accepts every smaller CoreBlock before
        // canBeReplaced can veto it. Build.validPlace then checks whether the new
        // footprint (Tmp.r1) encloses the existing one (Tmp.r2). Only protect a
        // deployed foundation in that check, never a blueprint or a vacant site.
        if (out == Tmp.r2 && Tmp.r1.width > out.width && Tmp.r1.contains(out) && !state.isEditor()) {
            Building existing = world.build(x, y);
            if (existing != null && existing.block == this) out.width = Tmp.r1.width + 1f;
        }
        return out;
    }

    @Override
    public void drawPlace(int x, int y, int rotation, boolean valid) {
        if (valid) drawOutput(x, y);
    }

    public void drawOutput(int tx, int ty) {
        if (state.rules.fog && !fogControl.isVisibleTile(player.team(), tx, ty)) return;
        float power = powerProduction * 60f * OceanCurrents.coreOutput(world.tile(tx, ty), size);
        drawPlaceText(Iconc.power + " " + Core.bundle.format("bar.poweroutput", Strings.fixed(power, 1)), tx, ty, true);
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
            return enabled && isValid() ? powerProduction * OceanCurrents.coreOutput(tile, size) : 0f;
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
