package detunedstring.world.blocks.entangle;

import arc.struct.IntSet;
import arc.struct.IntFloatMap;
import arc.util.Time;
import detunedstring.graphics.EntangleFx;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.world.blocks.entangle.EntangleVaultBlock.EntangleVaultBuild;
import mindustry.Vars;

/** Senders own the edges. A receiver can edit the same edges from the other end. */
public class EntangleAnchorBlock extends EntangleNodeBlock {
    public EntangleAnchorBlock(String name) {
        super(name);
    }

    public class EntangleAnchorBuild extends NodeBuild {
        final IntSet links = new IntSet();
        private final IntFloatMap lastFlash = new IntFloatMap();

        @Override
        boolean sender() {
            return true;
        }

        @Override
        public int connectionCount() {
            return links.size;
        }

        public boolean linked(int pos) {
            return links.contains(pos);
        }

        @Override
        void toggle(NodeBuild other) {
            int pos = other.pos();
            EntangleVaultBuild v = (EntangleVaultBuild)other;
            if (links.remove(pos)) {
                v.sources.remove(pos());
                lastFlash.remove(pos, 0f);
            } else {
                links.add(pos);
                v.sources.add(pos());
            }
        }

        @Override
        void disconnectAll() {
            var it = links.iterator();
            while (it.hasNext) {
                var v = vault(it.next());
                if (v != null) v.sources.remove(pos());
            }
            links.clear();
            lastFlash.clear();
        }

        void flash(EntangleVaultBuild v) {
            if (Vars.headless && !Vars.net.server()) return;
            if (Time.time - lastFlash.get(v.pos(), -100f) < EntangleFx.flashTicks) return;
            lastFlash.put(v.pos(), Time.time);
            EntangleFx.transfer(this, v);
        }

        EntangleVaultBuild vault(int pos) {
            return Vars.world.build(pos) instanceof EntangleVaultBuild v && v.pos() == pos
                && v.isValid() && v.team == team ? v : null;
        }

        @Override
        public byte version() {
            return 3;
        }

        @Override
        public void write(Writes write) {
            super.write(write);
            write.i(links.size);
            var it = links.iterator();
            while (it.hasNext) write.i(it.next());
        }

        @Override
        public void read(Reads read, byte revision) {
            super.read(read, revision);
            disconnectAll();
            if (revision == 1 || revision == 2) read.str(); // retired sender-side filter
            // Revision 1 stored exactly one absolute position, or -1. The world may
            // still be loading the far end, so resolve positions after WorldLoadEvent.
            int count = revision >= 2 ? read.i() : revision == 1 ? 1 : 0;
            for (int i = 0; i < count; i++) {
                int pos = read.i();
                if (pos == -1) continue;
                links.add(pos);
                var v = vault(pos);
                if (v != null) v.sources.add(pos());
            }
        }
    }
}
