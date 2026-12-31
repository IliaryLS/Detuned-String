package detunedstring.world.blocks.entangle;

import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Interp;
import arc.math.Mathf;
import arc.struct.ObjectSet;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.graphics.EntangleFx;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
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
            if (Vars.headless || !enabled) return;

            if (statusState != 0) {
                Color col = switch (statusState) {
                    case 2 -> EntangleFx.COLOR_RED;
                    case 3 -> EntangleFx.COLOR_YELLOW;
                    case 4 -> EntangleFx.COLOR_PURPLE;
                    default -> EntangleFx.COLOR_GRAY;
                };
                float rot = 360f - ((Time.time * 1.5f) % 360f);
                EntangleFx.drawStatusDiamond(x, y, 2.8f, rot, col);
            }

            float prevZ = Draw.z();
            Draw.z(Layer.blockOver + 0.15f);
            Draw.blend(Blending.additive);

            // Smooth 0.6s post-transfer converging harmonic ring
            float age = Time.time - lastTransferTime;
            if (age >= 0f && age < 36f) {
                float p = age / 36f;
                float out = 1f - p;
                Draw.color(EntangleFx.COLOR_PURPLE, EntangleFx.COLOR_GOLD, p);
                Draw.alpha(out * 0.78f);
                Lines.stroke(1.8f * out);
                Lines.square(x, y, 14f - Interp.pow2Out.apply(p) * 8f, 45f + p * 30f);
            }

            // Core-merged coupling arc
            if (isMerged()) {
                float r = block.size * Vars.tilesize * 0.54f;
                Draw.color(EntangleFx.COLOR_PURPLE, 0.50f);
                Lines.stroke(1.3f);
                Lines.arc(x, y, r, 0.25f, -Time.time * 1.0f);
                Draw.color(EntangleFx.COLOR_GOLD, 0.50f);
                Lines.arc(x, y, r, 0.25f, -Time.time * 1.0f + 180f);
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
            float boost = (age >= 0f && age < 36f) ? (1f - age / 36f) * 0.28f : 0f;
            Color col = switch (statusState) {
                case 2 -> EntangleFx.COLOR_RED;
                case 3 -> EntangleFx.COLOR_YELLOW;
                case 4 -> EntangleFx.COLOR_PURPLE;
                default -> EntangleFx.COLOR_GRAY;
            };
            Drawf.light(x, y, 28f + boost * 28f, col, 0.24f + boost);
        }

        @Override
        public void drawSelect() {
            super.drawSelect();
            if (Vars.headless) return;
            float r = block.size * Vars.tilesize * 0.68f;
            Draw.blend(Blending.additive);
            Draw.color(EntangleFx.COLOR_PURPLE, 0.68f);
            Lines.stroke(1.4f);
            Lines.dashCircle(x, y, r);
            // Inward chevrons indicating Vault (receive warehouse)
            Draw.color(EntangleFx.COLOR_GOLD, 0.82f);
            Lines.stroke(1.5f);
            for (int i = 0; i < 4; i++) {
                float ang = i * 90f - Time.time * 0.8f;
                float cx = x + Mathf.cosDeg(ang) * (r - 1.5f);
                float cy = y + Mathf.sinDeg(ang) * (r - 1.5f);
                Lines.line(cx, cy, cx + Mathf.cosDeg(ang + 30f) * 3.8f, cy + Mathf.sinDeg(ang + 30f) * 3.8f);
                Lines.line(cx, cy, cx + Mathf.cosDeg(ang - 30f) * 3.8f, cy + Mathf.sinDeg(ang - 30f) * 3.8f);
            }
            Draw.blend();
            Draw.reset();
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
