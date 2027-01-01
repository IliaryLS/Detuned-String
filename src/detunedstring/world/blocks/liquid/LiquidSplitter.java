package detunedstring.world.blocks.liquid;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.scene.ui.layout.Table;
import arc.util.Eachable;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.entities.units.BuildPlan;
import mindustry.gen.Building;
import mindustry.type.Liquid;
import mindustry.world.blocks.ItemSelection;
import mindustry.world.blocks.liquid.LiquidBlock;
import mindustry.world.modules.LiquidModule.LiquidConsumer;

import static mindustry.Vars.content;

/** The selected liquid flows along the placement axis. All other liquids share the cross axis. */
public class LiquidSplitter extends LiquidBlock {
    public Liquid defaultLiquid;
    private final TextureRegion[] arrows = new TextureRegion[2];

    public LiquidSplitter(String name) {
        super(name);
        buildType = LiquidSplitterBuild::new;
        rotate = configurable = saveConfig = clearOnDoubleTap = true;
        noUpdateDisabled = true;
        config(Liquid.class, (LiquidSplitterBuild build, Liquid liquid) ->
            build.selected = liquid.removed ? defaultLiquid : liquid);
        configClear((LiquidSplitterBuild build) -> build.selected = defaultLiquid);
    }

    @Override
    public boolean consumesLiquid(Liquid liquid) {
        // The independent buffers must not react with a different incoming liquid.
        return true;
    }

    @Override
    public void load() {
        super.load();
        // These are the two neutral arrow masks from the original copper junction.
        for (int i = 0; i < arrows.length; i++) {
            arrows[i] = Core.atlas.find(name + "-dp-steam-water-output" + (i + 1));
        }
    }

    @Override
    public TextureRegion[] icons() {
        return new TextureRegion[]{Core.atlas.find(name + "-full")};
    }

    private void drawSplitter(float x, float y, int rotation, Liquid selected) {
        Draw.rect(region, x, y);
        float alpha = Draw.getColorAlpha();
        for (int dir = 0; dir < 4; dir++) {
            Draw.color(((dir + rotation) & 1) == 0 ? selected.color : Color.gray, alpha);
            Draw.rect(arrows[dir / 2], x, y, dir * 90f);
        }
        Draw.color(Color.white, alpha);
    }

    @Override
    public void drawPlanRegion(BuildPlan plan, Eachable<BuildPlan> plans) {
        drawSplitter(plan.drawx(), plan.drawy(), plan.rotation,
            plan.config instanceof Liquid liquid && !liquid.removed ? liquid : defaultLiquid);
    }

    public class LiquidSplitterBuild extends LiquidBuild {
        private Liquid selected = defaultLiquid;
        private final LiquidConsumer distribute = (liquid, amount) -> dumpLiquid(liquid);

        @Override
        public boolean acceptLiquid(Building source, Liquid liquid) {
            return enabled && source != null && source.team == team && !liquid.removed
                && liquids.get(liquid) < liquidCapacity;
        }

        @Override
        public boolean canDumpLiquid(Building to, Liquid liquid) {
            if (!enabled || to == this || to.team != team) return false;
            boolean straight = (relativeTo(to) & 1) == (rotation & 1);
            return straight == (liquid == selected);
        }

        @Override
        public void updateTile() {
            if (enabled) liquids.each(distribute);
        }

        @Override
        public void draw() {
            drawSplitter(x, y, rotation, selected);
        }

        @Override
        public void drawSelect() {
            super.drawSelect();
            drawItemSelection(selected);
        }

        @Override
        public void buildConfiguration(Table table) {
            ItemSelection.buildTable(LiquidSplitter.this, table, content.liquids(), () -> selected,
                this::configure, selectionRows, selectionColumns);
        }

        @Override
        public Liquid config() {
            return selected;
        }

        @Override
        public byte version() {
            return 1;
        }

        @Override
        public void write(Writes write) {
            super.write(write);
            write.s(selected.id);
        }

        @Override
        public void read(Reads read, byte revision) {
            super.read(read, revision);
            if (revision == 0) {
                // GenericCrafter wrote progress and warmup after the liquid module.
                read.f();
                read.f();
                selected = defaultLiquid;
            } else {
                Liquid liquid = content.liquid(read.s());
                selected = liquid == null || liquid.removed ? defaultLiquid : liquid;
            }
        }
    }
}
