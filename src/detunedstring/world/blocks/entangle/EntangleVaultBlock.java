package detunedstring.world.blocks.entangle;

import arc.graphics.Color;
import arc.struct.ObjectSet;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.graphics.EntangleFx;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.world.blocks.storage.StorageBlock;

/**
 * Native Java implementation of the Entangle Vault (receiving warehouse).
 * Stores wildcard sample/batch activation sets directly per building and persists them by item name.
 */
public class EntangleVaultBlock extends StorageBlock {
    public EntangleVaultBlock(String name) {
        super(name);
        update = true;
        coreMerge = true;
        hasItems = true;
    }

    public class EntangleVaultBuild extends StorageBuild {
        /** Items currently awaiting removal of their 1-item wildcard sample. */
        public final ObjectSet<Item> sampledItems = new ObjectSet<>();
        /** Items whose wildcard sample was consumed; batch refill (100 -> capacity) is active. */
        public final ObjectSet<Item> activeItems = new ObjectSet<>();

        /**
         * 0 = hidden/disabled, 1 = grey (no request), 2 = red (no operators),
         * 3 = yellow (waiting for goods/sample pickup), 4 = purple (recently delivered/satisfied).
         */
        public byte statusState = 0;
        public float lastTransferTime = -100f;

        public boolean isMerged() {
            return linkedCore != null;
        }

        public Building storageTarget() {
            return linkedCore != null ? linkedCore : this;
        }

        public void resetWildcardTracking() {
            sampledItems.clear();
            activeItems.clear();
        }

        @Override
        public void add() {
            boolean wasAdded = added;
            super.add();
            if (!wasAdded && added) {
                EntangleNetwork.registerVault(this);
            }
        }

        @Override
        public void remove() {
            boolean wasAdded = added;
            super.remove();
            if (wasAdded && !added) {
                EntangleNetwork.unregisterVault(this);
            }
        }

        @Override
        public void changeTeam(Team next) {
            if (team == next) return;
            if (isAdded()) {
                EntangleNetwork.unregisterVault(this);
            }
            super.changeTeam(next);
            if (isAdded()) {
                EntangleNetwork.registerVault(this);
            }
        }

        @Override
        public void draw() {
            super.draw();
            if (!enabled || statusState == 0) return;
            Color col = switch (statusState) {
                case 2 -> EntangleFx.COLOR_RED;
                case 3 -> EntangleFx.COLOR_YELLOW;
                case 4 -> EntangleFx.COLOR_PURPLE;
                default -> EntangleFx.COLOR_GRAY;
            };
            float rot = 360f - ((Time.time * 1.5f) % 360f);
            EntangleFx.drawStatusDiamond(x, y, 2.8f, rot, col);
        }

        @Override
        public byte version() {
            return 1;
        }

        @Override
        public void write(Writes write) {
            super.write(write);
            writeItemSet(write, sampledItems);
            writeItemSet(write, activeItems);
        }

        @Override
        public void read(Reads read, byte revision) {
            super.read(read, revision);
            if (revision >= 1) {
                readItemSet(read, sampledItems);
                readItemSet(read, activeItems);
            } else {
                sampledItems.clear();
                activeItems.clear();
            }
        }

        private void writeItemSet(Writes write, ObjectSet<Item> set) {
            write.s(set.size);
            for (Item item : set) {
                write.str(item.name);
            }
        }

        private void readItemSet(Reads read, ObjectSet<Item> set) {
            set.clear();
            int count = read.s();
            for (int i = 0; i < count; i++) {
                String itemName = read.str();
                Item item = Vars.content != null ? Vars.content.item(itemName) : null;
                if (item != null) {
                    set.add(item);
                }
            }
        }
    }
}
