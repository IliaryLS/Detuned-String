package detunedstring.world.blocks.liquid;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.scene.ui.layout.Table;
import arc.util.Eachable;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.world.blocks.storage.MarineCoreBlock.MarineCoreBuild;
import detunedstring.world.meta.DetunedStats;
import mindustry.entities.TargetPriority;
import mindustry.entities.units.BuildPlan;
import mindustry.gen.Building;
import mindustry.logic.LAccess;
import mindustry.type.Liquid;
import mindustry.world.Block;
import mindustry.world.blocks.ItemSelection;
import mindustry.world.blocks.distribution.DirectionLiquidBridge;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.liquid.LiquidBlock;
import mindustry.world.blocks.liquid.LiquidJunction;
import mindustry.world.blocks.liquid.LiquidRouter;
import mindustry.world.meta.BlockGroup;
import mindustry.world.meta.Env;
import mindustry.world.meta.Stat;
import mindustry.world.meta.StatUnit;

import static mindustry.Vars.content;

/** Four-sided, filterable transfer between adjacent liquid buildings. */
public class LiquidUnloader extends Block {
    public float speed = 2f;
    private TextureRegion center;

    public LiquidUnloader(String name) {
        super(name);
        group = BlockGroup.liquids;
        priority = TargetPriority.transport;
        update = solid = floating = true;
        unloadable = false;
        configurable = saveConfig = clearOnDoubleTap = true;
        hasLiquids = outputsLiquid = noUpdateDisabled = true;
        canOverdrive = displayFlow = drawLiquidLight = false;
        envEnabled |= Env.space | Env.underwater;
        config(Liquid.class, (LiquidUnloaderBuild build, Liquid liquid) -> build.selected = liquid.removed ? null : liquid);
        configClear((LiquidUnloaderBuild build) -> build.selected = null);
    }

    @Override
    public void setStats() {
        super.setStats();
        stats.remove(Stat.liquidCapacity);
        stats.add(DetunedStats.liquidTransfer, speed * 60f, StatUnit.liquidSecond);
    }

    @Override
    public void setBars() {
        super.setBars();
        removeBar("liquid");
    }

    @Override
    public void load() {
        super.load();
        // The complete neutral body and the white filter mask can be supplied separately.
        region = Core.atlas.find(name, Core.atlas.find("unloader"));
        center = Core.atlas.find(name + "-center", Core.atlas.find("unloader-center"));
    }

    @Override
    public void drawPlanRegion(BuildPlan plan, Eachable<BuildPlan> list) {
        drawUnloader(plan.drawx(), plan.drawy(), plan.config instanceof Liquid liquid ? liquid : null);
    }

    private void drawUnloader(float x, float y, Liquid liquid) {
        Draw.rect(region, x, y);
        if (liquid != null) {
            float alpha = Draw.getColorAlpha();
            Draw.color(liquid.color, alpha);
            Draw.rect(center, x, y);
            Draw.color(Color.white, alpha);
        }
    }

    /** One candidate per edge. Keep the last-use order for ties without sorting or allocating per tick. */
    private static class Port {
        Building building, inlet;
        boolean storage, gives, takes;
        float amount, capacity, fill;
        long used;

        boolean betterSource(Port other) {
            if (storage != other.storage) return storage;
            if (takes != other.takes) return !takes;
            return fill == other.fill ? used < other.used : fill > other.fill;
        }

        boolean betterSink(Port other) {
            if (gives != other.gives) return !gives;
            return fill == other.fill ? used < other.used : fill < other.fill;
        }
    }

    public class LiquidUnloaderBuild extends Building {
        public Liquid selected;
        private int cursor;
        private long transfers;
        private final Port[] ports = {new Port(), new Port(), new Port(), new Port()};

        @Override
        public boolean acceptLiquid(Building source, Liquid liquid) {
            // No local buffer. Only debit the supplier once a distinct receiver is ready.
            return false;
        }

        private int neighbors() {
            int count = 0;
            for (int dir = 0; dir < 4; dir++) {
                Port p = ports[dir];
                Building inlet = this, b = nearby(dir);
                // Like a conduit, pass straight through junctions, checking each team's boundary.
                while (b != null && b.block instanceof LiquidJunction && b.enabled && b.team == team) {
                    inlet = b;
                    b = b.nearby(dir);
                }
                if (b == null || b.team != team || b.liquids == null || b.block instanceof LiquidJunction
                    || b.block instanceof LiquidUnloader || b.block.liquidCapacity <= 0f) b = null;
                if (b != p.building) p.used = 0;
                p.building = b;
                if (b == null) continue;
                p.inlet = inlet;
                // Tanks and cores play the role of storage in the vanilla item unloader.
                p.storage = b instanceof MarineCoreBuild || b.block instanceof LiquidRouter && b.block.size > 1;
                p.capacity = b instanceof MarineCoreBuild ? (float)b.sense(LAccess.liquidCapacity) : b.block.liquidCapacity;
                count++;
            }
            return count;
        }

        private boolean transfer(Liquid liquid, float limit) {
            Port source = null, sink = null;
            for (Port p : ports) {
                Building b = p.building;
                if (b == null) continue;
                p.amount = b instanceof MarineCoreBuild core ? core.stored(liquid) : b.liquids.get(liquid);
                p.fill = p.amount / p.capacity;
                p.gives = p.inlet == this && b.canUnload() && b.canDumpLiquid(this, liquid)
                    && (!(b.block instanceof Conduit || b.block instanceof DirectionLiquidBridge) || b.front() == this);
                p.takes = !p.storage && b.acceptLiquid(p.inlet, liquid)
                    && (b.block instanceof LiquidSplitter || b.liquids.current() == liquid || b.liquids.currentAmount() <= 0f
                        || !(b.block instanceof LiquidBlock) && b.block.consumesLiquid(liquid));
                if (p.gives && p.amount > 0f && (source == null || p.betterSource(source))) source = p;
            }
            if (source == null) return false;
            for (Port p : ports) {
                if (p.building != null && p.building != source.building && p.takes && p.amount < p.capacity
                    && (sink == null || p.betterSink(sink))) sink = p;
            }
            if (sink == null) return false;
            float flow = Math.min(limit, Math.min(source.amount, sink.capacity - sink.amount));
            if (source.takes && sink.gives) {
                // A fractional liquid transfer can stop exactly at equilibrium, unlike an indivisible item.
                flow = Math.min(flow, (source.fill - sink.fill) / (1f / source.capacity + 1f / sink.capacity));
            }
            if (!(flow > 0f) || !Float.isFinite(flow)) return false;
            if (source.building instanceof MarineCoreBuild core) {
                flow = core.withdraw(liquid, flow);
            } else {
                source.building.liquids.remove(liquid, flow);
            }
            sink.building.handleLiquid(sink.inlet, liquid, flow);
            source.used = sink.used = ++transfers;
            cursor = liquid.id;
            return true;
        }

        @Override
        public void updateTile() {
            if (!enabled || neighbors() < 2) return;
            float limit = speed * delta();
            if (selected != null) {
                transfer(selected, limit);
            } else {
                int count = content.liquids().size;
                for (int i = 1; i <= count; i++) {
                    Liquid liquid = content.liquid((cursor + i) % count);
                    if (!liquid.removed && transfer(liquid, limit)) break;
                }
            }
        }

        @Override
        public void draw() {
            drawUnloader(x, y, selected);
        }

        @Override
        public void drawSelect() {
            super.drawSelect();
            drawItemSelection(selected);
        }

        @Override
        public void buildConfiguration(Table table) {
            ItemSelection.buildTable(LiquidUnloader.this, table, content.liquids(), () -> selected, this::configure, selectionRows, selectionColumns);
        }

        @Override
        public Liquid config() {
            return selected;
        }

        @Override
        public void write(Writes write) {
            super.write(write);
            write.s(selected == null ? -1 : selected.id);
        }

        @Override
        public void read(Reads read, byte revision) {
            super.read(read, revision);
            int id = read.s();
            selected = id < 0 ? null : content.liquid(id);
            if (selected != null && selected.removed) selected = null;
        }
    }
}
