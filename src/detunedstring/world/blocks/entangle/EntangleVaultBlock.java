package detunedstring.world.blocks.entangle;

import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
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
import mindustry.world.blocks.ItemSelection;
import mindustry.world.blocks.storage.StorageBlock;

/**
 * Native Java implementation of the Entangle Vault (receiving warehouse).
 * Supports direct item filtering (ItemSelection) without requiring an Unloader,
 * reverse Anchor linking on tap, and persistent item-name save serialization.
 */
public class EntangleVaultBlock extends StorageBlock {
    public EntangleVaultBlock(String name) {
        super(name);
        update = true;
        coreMerge = true;
        hasItems = true;
        configurable = true;
        saveConfig = true;
        clearOnDoubleTap = true;

        config(Item.class, (EntangleVaultBuild b, Item item) -> b.configItem = item);
        configClear((EntangleVaultBuild b) -> b.configItem = null);
    }

    public class EntangleVaultBuild extends StorageBuild {
        /** Optional direct requested item filter (null = rely on adjacent unloaders / direct links). */
        public Item configItem = null;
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
        public Object config() {
            return configItem;
        }

        @Override
        public void buildConfiguration(Table table) {
            ItemSelection.buildTable(
                EntangleVaultBlock.this,
                table,
                Vars.content.items(),
                () -> configItem,
                this::configure,
                false
            );
        }

        @Override
        public boolean onConfigureBuildTapped(Building other) {
            if (other == this) {
                deselect();
                return false;
            }
            if (other instanceof EntangleAnchorBlock.EntangleAnchorBuild a && a.team == team) {
                a.configure(a.linkedPos == pos() ? -1 : pos());
                return false;
            }
            return true;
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
                float rot = 360f - ((Time.time * 1.1f) % 360f);
                EntangleFx.drawStatusDiamond(x, y, 2.5f, rot, col);
            }

            if (configItem != null) {
                float prevZ = Draw.z();
                Draw.z(Layer.blockOver + 0.25f);
                Draw.rect(configItem.uiIcon, x, y, 6.2f, 6.2f);
                Draw.z(prevZ);
            }

            // Subtle core-merged coupling arc
            if (isMerged()) {
                float prevZ = Draw.z();
                Draw.z(Layer.blockOver + 0.15f);
                Draw.blend(Blending.additive);
                float r = block.size * Vars.tilesize * 0.54f;
                Draw.color(EntangleFx.COLOR_PURPLE, 0.44f);
                Lines.stroke(1.2f);
                Lines.arc(x, y, r, 0.24f, -Time.time * 0.8f);
                Draw.color(EntangleFx.COLOR_GOLD, 0.44f);
                Lines.arc(x, y, r, 0.24f, -Time.time * 0.8f + 180f);
                Draw.blend();
                Draw.reset();
                Draw.z(prevZ);
            }
        }

        @Override
        public void drawLight() {
            super.drawLight();
            if (Vars.headless || !enabled || statusState == 0) return;
            Color col = switch (statusState) {
                case 2 -> EntangleFx.COLOR_RED;
                case 3 -> EntangleFx.COLOR_YELLOW;
                case 4 -> EntangleFx.COLOR_PURPLE;
                default -> EntangleFx.COLOR_GRAY;
            };
            Drawf.light(x, y, 22f, col, 0.18f);
        }

        @Override
        public void drawSelect() {
            super.drawSelect();
            if (Vars.headless) return;
            float r = block.size * Vars.tilesize * 0.68f;
            Draw.blend(Blending.additive);
            Draw.color(EntangleFx.COLOR_PURPLE, 0.60f);
            Lines.stroke(1.3f);
            Lines.dashCircle(x, y, r);
            Draw.color(EntangleFx.COLOR_GOLD, 0.74f);
            Lines.stroke(1.4f);
            for (int i = 0; i < 4; i++) {
                float ang = i * 90f - Time.time * 0.6f;
                float cx = x + Mathf.cosDeg(ang) * (r - 1.5f);
                float cy = y + Mathf.sinDeg(ang) * (r - 1.5f);
                Lines.line(cx, cy, cx + Mathf.cosDeg(ang + 30f) * 3.5f, cy + Mathf.sinDeg(ang + 30f) * 3.5f);
                Lines.line(cx, cy, cx + Mathf.cosDeg(ang - 30f) * 3.5f, cy + Mathf.sinDeg(ang - 30f) * 3.5f);
            }
            Draw.blend();
            Draw.reset();
        }

        @Override
        public byte version() {
            return 2;
        }

        @Override
        public void write(Writes write) {
            super.write(write);
            writeItemSet(write, sampledItems);
            writeItemSet(write, activeItems);
            write.str(configItem != null ? configItem.name : "");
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
            if (revision >= 2) {
                String name = read.str();
                configItem = (name != null && !name.isEmpty() && Vars.content != null)
                    ? Vars.content.item(name) : null;
            } else {
                configItem = null;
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
