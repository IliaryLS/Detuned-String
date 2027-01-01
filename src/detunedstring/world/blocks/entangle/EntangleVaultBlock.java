package detunedstring.world.blocks.entangle;

import arc.struct.ObjectSet;
import arc.struct.OrderedSet;
import java.util.StringJoiner;
import arc.struct.IntSet;
import detunedstring.world.blocks.entangle.EntangleAnchorBlock.EntangleAnchorBuild;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.Vars;
import mindustry.type.Item;

public class EntangleVaultBlock extends EntangleNodeBlock {
    public EntangleVaultBlock(String name) {
        super(name);
        config(Item.class, (EntangleVaultBuild b, Item item) -> {
            if (item != EntangleNetwork.getOperatorItem() && !b.requested.remove(item)) b.requested.add(item);
        });
        config(String.class, (EntangleVaultBuild b, String names) -> {
            b.requested.clear();
            for (String key : names.split("\\n")) b.request(Vars.content.item(key));
        });
        configClear((EntangleVaultBuild b) -> b.requested.clear());
    }

    public class EntangleVaultBuild extends NodeBuild {
        public final OrderedSet<Item> requested = new OrderedSet<>();
        public final ObjectSet<Item> sampledItems = new ObjectSet<>();
        public final ObjectSet<Item> activeItems = new ObjectSet<>();
        // Derived reverse index. Only the sender's positions are persisted.
        final IntSet sources = new IntSet();

        private void request(Item item) {
            if (item != null && item != EntangleNetwork.getOperatorItem()) requested.add(item);
        }

        @Override
        public Object config() {
            if (requested.isEmpty()) return null;
            if (requested.size == 1) return requested.first();
            var result = new StringJoiner("\n");
            for (Item item : requested) result.add(item.name);
            return result.toString();
        }

        @Override
        boolean sender() {
            return false;
        }

        @Override
        public int connectionCount() {
            return sources.size;
        }

        @Override
        void toggle(NodeBuild other) {
            other.toggle(this);
        }

        @Override
        void disconnectAll() {
            while (sources.size > 0) {
                int pos = sources.first();
                if (Vars.world.build(pos) instanceof EntangleAnchorBuild a && a.linked(pos())) a.toggle(this);
                else sources.remove(pos);
            }
        }

        void updateSamples() {
            if (!profile.hasWildcard) {
                sampledItems.clear();
                activeItems.clear();
            } else {
                var samples = sampledItems.iterator();
                while (samples.hasNext) {
                    Item item = samples.next();
                    if (items.get(item) == 0) {
                        samples.remove();
                        activeItems.add(item);
                    }
                }
            }
        }

        @Override
        public byte version() {
            return 3;
        }

        @Override
        public void write(Writes write) {
            super.write(write);
            writeItemSet(write, sampledItems);
            writeItemSet(write, activeItems);
            writeItemSet(write, requested);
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
            requested.clear();
            if (revision >= 3) {
                readItemSet(read, requested);
                requested.remove(EntangleNetwork.getOperatorItem());
            } else if (revision == 2) {
                request(Vars.content.item(read.str()));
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
