package detunedstring.world.blocks.entangle;

import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Interp;
import arc.math.Mathf;
import arc.util.Time;
import detunedstring.graphics.EntangleFx;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.world.blocks.storage.StorageBlock;

/**
 * Native Java implementation of the Entangle Anchor (sending node).
 * Replaces world-processor tracking with direct registry hooks into EntangleNetwork.
 */
public class EntangleAnchorBlock extends StorageBlock {
    public EntangleAnchorBlock(String name) {
        super(name);
        update = true;
        coreMerge = true;
        hasItems = true;
    }

    public class EntangleAnchorBuild extends StorageBuild {
        /** 0 = hidden/idle, 1 = unmatched outgoing goods (yellow), 2 = recently sent (purple). */
        public byte statusState = 0;
        public float lastTransferTime = -100f;

        public boolean isMerged() {
            return linkedCore != null;
        }

        public Building storageTarget() {
            return linkedCore != null ? linkedCore : this;
        }

        @Override
        public void add() {
            boolean wasAdded = added;
            super.add();
            if (!wasAdded && added) {
                EntangleNetwork.registerAnchor(this);
            }
        }

        @Override
        public void remove() {
            boolean wasAdded = added;
            super.remove();
            if (wasAdded && !added) {
                EntangleNetwork.unregisterAnchor(this);
            }
        }

        @Override
        public void changeTeam(Team next) {
            if (team == next) return;
            if (isAdded()) {
                EntangleNetwork.unregisterAnchor(this);
            }
            super.changeTeam(next);
            if (isAdded()) {
                EntangleNetwork.registerAnchor(this);
            }
        }

        @Override
        public void draw() {
            super.draw();
            if (Vars.headless || !enabled) return;

            if (statusState != 0) {
                Color col = statusState == 2 ? EntangleFx.COLOR_PURPLE : EntangleFx.COLOR_YELLOW;
                float rot = (Time.time * 1.5f) % 360f;
                EntangleFx.drawStatusDiamond(x, y, 2.2f, rot, col);
            }

            float prevZ = Draw.z();
            Draw.z(Layer.blockOver + 0.15f);
            Draw.blend(Blending.additive);

            // Smooth 0.6s post-transfer harmonic ring
            float age = Time.time - lastTransferTime;
            if (age >= 0f && age < 36f) {
                float p = age / 36f;
                float out = 1f - p;
                Draw.color(EntangleFx.COLOR_CYAN, EntangleFx.COLOR_PURPLE, p);
                Draw.alpha(out * 0.75f);
                Lines.stroke(1.6f * out);
                Lines.circle(x, y, 4.5f + Interp.pow2Out.apply(p) * 11f);
            }

            // Core-merged coupling arc
            if (isMerged()) {
                float r = block.size * Vars.tilesize * 0.56f;
                Draw.color(EntangleFx.COLOR_CYAN, 0.48f);
                Lines.stroke(1.2f);
                Lines.arc(x, y, r, 0.25f, Time.time * 1.1f);
                Draw.color(EntangleFx.COLOR_GOLD, 0.48f);
                Lines.arc(x, y, r, 0.25f, Time.time * 1.1f + 180f);
            }

            Draw.blend();
            Draw.reset();
            Draw.z(prevZ);
        }

        @Override
        public void drawLight() {
            super.drawLight();
            if (Vars.headless || !enabled || statusState == 0) return;
            float age = Time.time - lastTransferTime;
            float boost = (age >= 0f && age < 36f) ? (1f - age / 36f) * 0.25f : 0f;
            Color col = statusState == 2 ? EntangleFx.COLOR_PURPLE : EntangleFx.COLOR_YELLOW;
            Drawf.light(x, y, 24f + boost * 24f, col, 0.22f + boost);
        }

        @Override
        public void drawSelect() {
            super.drawSelect();
            if (Vars.headless) return;
            float r = block.size * Vars.tilesize * 0.72f;
            Draw.blend(Blending.additive);
            Draw.color(EntangleFx.COLOR_CYAN, 0.65f);
            Lines.stroke(1.3f);
            Lines.dashCircle(x, y, r);
            // Outgoing chevrons indicating Anchor (send node)
            Draw.color(EntangleFx.COLOR_PURPLE, 0.8f);
            Lines.stroke(1.5f);
            for (int i = 0; i < 4; i++) {
                float ang = i * 90f + Time.time * 0.8f;
                float cx = x + Mathf.cosDeg(ang) * (r + 2.5f);
                float cy = y + Mathf.sinDeg(ang) * (r + 2.5f);
                Lines.line(cx, cy, cx + Mathf.cosDeg(ang + 150f) * 3.8f, cy + Mathf.sinDeg(ang + 150f) * 3.8f);
                Lines.line(cx, cy, cx + Mathf.cosDeg(ang - 150f) * 3.8f, cy + Mathf.sinDeg(ang - 150f) * 3.8f);
            }
            Draw.blend();
            Draw.reset();
        }
    }
}
