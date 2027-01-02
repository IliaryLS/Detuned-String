package detunedstring.world.blocks.power;

import arc.Core;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.util.Strings;
import detunedstring.world.water.OceanCurrents;
import detunedstring.world.water.WaterSurface;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Bullet;
import mindustry.gen.Iconc;
import mindustry.graphics.Pal;
import mindustry.ui.Bar;
import mindustry.world.Tile;
import mindustry.world.blocks.power.PowerGenerator;

import static mindustry.Vars.*;

/** Keeps the former ConsumeGenerator's two-float GeneratorBuild save layout. */
public class CurrentGenerator extends PowerGenerator {
    private final OceanCurrents.Flow preview = new OceanCurrents.Flow();

    public CurrentGenerator(String name) {
        super(name);
        buildType = CurrentBuild::new;
        configurable = true;
        update = true;
    }

    @Override
    public boolean canPlaceOn(Tile tile, Team team, int rotation) {
        return WaterSurface.water(tile) && super.canPlaceOn(tile, team, rotation);
    }

    private String output(float power) {
        return Iconc.power + " " + Core.bundle.format("bar.poweroutput", Strings.fixed(power * 60f, 1));
    }

    @Override
    public void drawPlace(int x, int y, int rotation, boolean valid) {
        super.drawPlace(x, y, rotation, valid);
        Tile tile = world.tile(x, y);
        if (!WaterSurface.water(tile) || (state.rules.fog && !fogControl.isVisibleTile(player.team(), x, y))) return;
        OceanCurrents.sample(tile, player.team(), preview);
        drawPlaceText(output(powerProduction * preview.efficiency()), x, y, valid);
    }

    @Override
    public void setBars() {
        super.setBars();
        addBar("current", (CurrentBuild b) -> new Bar(
            () -> Core.bundle.format("bar.detuned-string-current", Math.round(b.flow.efficiency() * 100f)),
            () -> Pal.accent, () -> b.flow.efficiency() / 2f));
    }

    public class CurrentBuild extends GeneratorBuild {
        public final OceanCurrents.Flow flow = new OceanCurrents.Flow();
        private float travel, rotor;

        // underBullets alone still catches direct hits and unguided shots.
        @Override
        public boolean collide(Bullet bullet) {
            return false;
        }

        @Override
        public void updateTile() {
            OceanCurrents.sample(tile, team, flow);
            productionEfficiency = enabled ? flow.efficiency() : 0f;
            float step = productionEfficiency * delta();
            travel += step;
            rotor += Math.copySign(step * 2f, flow.x);
        }

        @Override
        public float getPowerProduction() {
            return isValid() && WaterSurface.water(tile) ? super.getPowerProduction() : 0f;
        }

        @Override
        public float totalProgress() {
            return travel;
        }

        @Override
        public float warmup() {
            return enabled ? Mathf.clamp(productionEfficiency * .78f) : 0f;
        }

        @Override
        public void draw() {
            super.draw();
            if (warmup() <= .01f) return;
            float stroke = Lines.getStroke();
            Draw.color(Pal.accent, .52f * warmup());
            Lines.stroke(.35f);
            for (int i = 0; i < 3; i++) {
                float angle = rotor + i * 120f;
                Lines.lineAngle(x + Mathf.cosDeg(angle) * 1.1f, y + Mathf.sinDeg(angle) * 1.1f, angle + 32f, 1.05f);
            }
            Lines.stroke(stroke);
            Draw.reset();
        }

        @Override
        public boolean onConfigureBuildTapped(Building other) {
            if (other != this) return true;
            deselect();
            return false;
        }
    }
}
