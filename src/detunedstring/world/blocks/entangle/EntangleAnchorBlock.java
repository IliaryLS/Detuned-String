package detunedstring.world.blocks.entangle;

import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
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
 * Native Java implementation of the Entangle Anchor (sending node).
 * Supports direct item filtering (ItemSelection) and direct linking to an Entangle Vault
 * by tapping it during configuration, in addition to automatic network matching.
 */
public class EntangleAnchorBlock extends StorageBlock {
    public EntangleAnchorBlock(String name) {
        super(name);
        update = true;
        coreMerge = true;
        hasItems = true;
        configurable = true;
        saveConfig = true;
        clearOnDoubleTap = true;

        config(Item.class, (EntangleAnchorBuild b, Item item) -> b.configItem = item);
        config(Integer.class, (EntangleAnchorBuild b, Integer pos) -> b.linkedPos = pos != null ? pos : -1);
        configClear((EntangleAnchorBuild b) -> {
            b.configItem = null;
            b.linkedPos = -1;
        });
    }

    public class EntangleAnchorBuild extends StorageBuild {
        /** Optional direct item filter (null = send any eligible item). */
        public Item configItem = null;
        /** Optional directly linked EntangleVault packed tile position (-1 = unlinked). */
        public int linkedPos = -1;

        /** 0 = hidden/idle, 1 = unmatched outgoing goods (yellow), 2 = recently sent (purple). */
        public byte statusState = 0;
        public float lastTransferTime = -100f;

        public boolean isMerged() {
            return linkedCore != null;
        }

        public Building storageTarget() {
            return linkedCore != null ? linkedCore : this;
        }

        public EntangleVaultBlock.EntangleVaultBuild linkedVault() {
            if (linkedPos < 0 || Vars.world == null) return null;
            Building b = Vars.world.build(linkedPos);
            if (b instanceof EntangleVaultBlock.EntangleVaultBuild v && v.isValid() && v.team == team) {
                return v;
            }
            return null;
        }

        @Override
        public Object config() {
            return configItem;
        }

        @Override
        public void buildConfiguration(Table table) {
            ItemSelection.buildTable(
                EntangleAnchorBlock.this,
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
            if (other instanceof EntangleVaultBlock.EntangleVaultBuild v && v.team == team) {
                configure(linkedPos == v.pos() ? -1 : v.pos());
                return false;
            }
            return true;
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
                float rot = (Time.time * 1.1f) % 360f;
                EntangleFx.drawStatusDiamond(x, y, 2.0f, rot, col);
            }

            if (configItem != null) {
                float prevZ = Draw.z();
                Draw.z(Layer.blockOver + 0.25f);
                Draw.rect(configItem.uiIcon, x, y, 4.6f, 4.6f);
                Draw.z(prevZ);
            }

            // Subtle core-merged coupling arc
            if (isMerged()) {
                float prevZ = Draw.z();
                Draw.z(Layer.blockOver + 0.15f);
                Draw.blend(Blending.additive);
                float r = block.size * Vars.tilesize * 0.56f;
                Draw.color(EntangleFx.COLOR_CYAN, 0.42f);
                Lines.stroke(1.1f);
                Lines.arc(x, y, r, 0.24f, Time.time * 0.9f);
                Draw.color(EntangleFx.COLOR_GOLD, 0.42f);
                Lines.arc(x, y, r, 0.24f, Time.time * 0.9f + 180f);
                Draw.blend();
                Draw.reset();
                Draw.z(prevZ);
            }
        }

        @Override
        public void drawLight() {
            super.drawLight();
            if (Vars.headless || !enabled || statusState == 0) return;
            Color col = statusState == 2 ? EntangleFx.COLOR_PURPLE : EntangleFx.COLOR_YELLOW;
            Drawf.light(x, y, 20f, col, 0.18f);
        }

        @Override
        public void drawConfigure() {
            super.drawConfigure();
            if (Vars.headless) return;
            EntangleVaultBlock.EntangleVaultBuild lv = linkedVault();
            if (lv != null) {
                Drawf.square(lv.x, lv.y, lv.block.size * Vars.tilesize / 2f + 1.5f, EntangleFx.COLOR_CYAN);
                EntangleFx.drawLinkLine(x, y, lv.x, lv.y, EntangleFx.COLOR_CYAN, 0.9f, true);
            }
        }

        @Override
        public void drawSelect() {
            super.drawSelect();
            if (Vars.headless) return;
            float r = block.size * Vars.tilesize * 0.72f;
            Draw.blend(Blending.additive);
            Draw.color(EntangleFx.COLOR_CYAN, 0.58f);
            Lines.stroke(1.2f);
            Lines.dashCircle(x, y, r);
            Draw.color(EntangleFx.COLOR_PURPLE, 0.72f);
            Lines.stroke(1.4f);
            for (int i = 0; i < 4; i++) {
                float ang = i * 90f + Time.time * 0.6f;
                float cx = x + Mathf.cosDeg(ang) * (r + 2.2f);
                float cy = y + Mathf.sinDeg(ang) * (r + 2.2f);
                Lines.line(cx, cy, cx + Mathf.cosDeg(ang + 150f) * 3.5f, cy + Mathf.sinDeg(ang + 150f) * 3.5f);
                Lines.line(cx, cy, cx + Mathf.cosDeg(ang - 150f) * 3.5f, cy + Mathf.sinDeg(ang - 150f) * 3.5f);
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
            write.str(configItem != null ? configItem.name : "");
            write.i(linkedPos);
        }

        @Override
        public void read(Reads read, byte revision) {
            super.read(read, revision);
            if (revision >= 1) {
                String name = read.str();
                configItem = (name != null && !name.isEmpty() && Vars.content != null)
                    ? Vars.content.item(name) : null;
                linkedPos = read.i();
            } else {
                configItem = null;
                linkedPos = -1;
            }
        }
    }
}
