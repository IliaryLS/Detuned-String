package detunedstring.world.blocks.heat;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.math.Mathf;
import arc.util.Eachable;
import arc.util.Strings;
import arc.util.io.Reads;
import detunedstring.DetunedStringMod;
import detunedstring.world.heat.HeatProduction;
import mindustry.content.Liquids;
import mindustry.entities.units.BuildPlan;
import mindustry.gen.Building;
import mindustry.graphics.MultiPacker;
import mindustry.graphics.Pal;
import mindustry.logic.LAccess;
import mindustry.ui.Bar;
import mindustry.world.Block;
import mindustry.world.blocks.heat.HeatBlock;
import mindustry.world.blocks.production.AttributeCrafter;
import mindustry.world.draw.DrawGlowRegion;
import mindustry.world.draw.DrawMulti;
import mindustry.world.draw.DrawRegion;
import mindustry.world.draw.DrawSideRegion;
import mindustry.world.meta.Stat;
import mindustry.world.meta.StatUnit;

/** Retain the old AttributeCrafter save layout. The output is live heat, never stored fluid. */
public class GeothermalCollector extends AttributeCrafter {
    public float heatOutput = 10f;

    public GeothermalCollector(String name) {
        super(name);
        rotate = quickRotate = drawArrow = true;
        rotateDraw = canOverdrive = false;
        hasItems = hasLiquids = false;
        displayEfficiency = false;
        baseEfficiency = 0f;
        minEfficiency = 0.0001f;

        var glow = new DrawGlowRegion("-heat");
        glow.color = Color.white;
        glow.rotate = true;
        glow.alpha = 0.48f;
        glow.glowIntensity = 0.12f;
        var outlet = new DrawMulti(new DrawSideRegion(), glow) {
            @Override
            public void load(Block block) {
                // These layers are generated between the initial load and icon composition.
                if (Core.atlas.has(block.name + "-top1")) super.load(block);
            }
        };
        // The casing masks this layer everywhere except the two slots.
        var backing = new DrawRegion("-bottom") {
            @Override
            public void draw(Building build) {
                float previous = Draw.getMixColorPacked();
                Draw.mixcol(Liquids.slag.color, ((HeatBlock)build).heatFrac());
                super.draw(build);
                Draw.mixcol(previous);
            }

            @Override
            public void drawPlan(Block block, BuildPlan plan, Eachable<BuildPlan> plans) {
                float previous = Draw.getMixColorPacked();
                if (plan.worldContext && !plan.breaking && plan.tile() != null) {
                    Draw.mixcol(Liquids.slag.color, Mathf.clamp(multiplier(sumAttribute(attribute, plan.x, plan.y)) / maxBoost));
                }
                super.drawPlan(block, plan, plans);
                Draw.mixcol(previous);
            }
        };
        drawer = new DrawMulti(backing, new DrawRegion("-top"), outlet);
    }

    @Override
    public void createIcons(MultiPacker packer) {
        // Keep the boiler's rim ports, excluding the central strip and its glow.
        String boiler = DetunedStringMod.name("combustion-boiler");
        for (String suffix : new String[]{"-top1", "-top2", "-heat"}) {
            var edge = packer.get(boiler + suffix).crop();
            try {
                edge.fillRect(0, 0, edge.width * 7 / 8, edge.height, 0);
                packer.add(MultiPacker.PageType.main, name + suffix, edge);
            } finally {
                edge.dispose();
            }
        }
        drawer.load(this);
        super.createIcons(packer);
    }

    @Override
    public void setStats() {
        super.setStats();
        stats.remove(Stat.productionTime);
        stats.add(Stat.output, heatOutput, StatUnit.heatUnits);
    }

    @Override
    public void setBars() {
        super.setBars();
        addBar("heat", (CollectorBuild b) -> new Bar(
            () -> heatText(b.heat()), () -> Pal.lightOrange, b::heatFrac));
    }

    private String heatText(float heat) {
        return Core.bundle.format("bar.heatamount", Strings.autoFixed(heat, 2));
    }

    private float multiplier(float ground) {
        if (ground <= 0f) return 0f;
        return Math.max(HeatProduction.minimum(this), Math.min(maxBoost, boostScale * ground) + attribute.env());
    }

    @Override
    public void drawPlace(int x, int y, int rotation, boolean valid) {
        super.drawPlace(x, y, rotation, valid);
        drawPlaceText(heatText(heatOutput * multiplier(sumAttribute(attribute, x, y))), x, y, valid);
    }

    public class CollectorBuild extends AttributeCrafterBuild implements HeatBlock {
        @Override
        public float efficiencyMultiplier() {
            return multiplier(attrsum);
        }

        @Override
        public boolean shouldConsume() {
            return enabled && efficiencyMultiplier() > 0f;
        }

        @Override
        public void updateTile() {
            // Drive the boiler glow without running a recipe or delaying heat delivery.
            warmup = heatFrac();
            totalProgress += warmup * delta();
        }

        @Override
        public void read(Reads read, byte revision) {
            super.read(read, revision);
            // Consume the old recipe's floats, but never expose stale steam progress or glow.
            progress = warmup = 0f;
        }

        @Override
        public float heat() {
            return enabled ? heatOutput * efficiencyMultiplier() : 0f;
        }

        @Override
        public float heatFrac() {
            return enabled ? Mathf.clamp(efficiencyMultiplier() / maxBoost) : 0f;
        }

        @Override
        public double sense(LAccess sensor) {
            return sensor == LAccess.heat ? heat() : super.sense(sensor);
        }
    }
}
