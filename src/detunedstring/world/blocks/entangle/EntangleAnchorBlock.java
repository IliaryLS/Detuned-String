package detunedstring.world.blocks.entangle;

import arc.graphics.Color;
import arc.util.Time;
import detunedstring.graphics.EntangleFx;
import mindustry.game.Team;
import mindustry.gen.Building;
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
            if (!enabled || statusState == 0) return;
            Color col = statusState == 2 ? EntangleFx.COLOR_PURPLE : EntangleFx.COLOR_YELLOW;
            float rot = (Time.time * 1.5f) % 360f;
            EntangleFx.drawStatusDiamond(x, y, 2.2f, rot, col);
        }
    }
}
