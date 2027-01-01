package detunedstring.world.blocks.entangle;

import arc.graphics.Color;
import arc.scene.ui.layout.Table;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.graphics.EntangleFx;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.world.blocks.storage.StorageBlock;

import static detunedstring.graphics.EntangleFx.*;

/** The two endpoints share the command protocol, local controls and status display. */
public abstract class EntangleNodeBlock extends StorageBlock {
    public enum State {
        idle(COLOR_GRAY), disabled(COLOR_GRAY), noRequest(COLOR_GRAY),
        waiting(COLOR_YELLOW), unmatched(COLOR_YELLOW), sample(COLOR_YELLOW),
        noOperators(COLOR_RED), reserve(COLOR_RED),
        sending(COLOR_ORANGE), receiving(COLOR_PURPLE), supplied(Color.valueOf("95e3aa"));

        public final Color color;
        static final State[] all = values();

        State(Color color) {
            this.color = color;
        }
    }

    protected EntangleNodeBlock(String name) {
        super(name);
        update = coreMerge = hasItems = configurable = sync = true;
        saveConfig = false;
        clearOnDoubleTap = false;
        config(Integer.class, (NodeBuild b, Integer pos) -> {
            if (pos == -1) b.disconnectAll();
            else if (Vars.world.build(pos) instanceof NodeBuild other && b.canLink(other)) b.toggle(other);
        });
    }

    public abstract class NodeBuild extends StorageBuild {
        public State state = State.idle;
        final EntangleNetwork.RequestProfile profile = new EntangleNetwork.RequestProfile();
        float lastTransferTime = -100f;
        boolean editingLinks;

        abstract boolean sender();
        public abstract int connectionCount();
        abstract void toggle(NodeBuild other);
        abstract void disconnectAll();

        public boolean isMerged() {
            return linkedCore != null;
        }

        public Building storageTarget() {
            return isMerged() ? linkedCore : this;
        }

        private boolean canLink(NodeBuild other) {
            return other.isValid() && other.team == team && other.sender() != sender();
        }

        // A link edit belongs to this node. Never replay its coordinates on the next placement.
        void editLink(int pos) {
            Call.tileConfig(Vars.player, this, pos);
        }

        @Override
        public void buildConfiguration(Table table) {
            editingLinks = false;
            new EntangleConfig(this, table).build();
        }

        @Override
        public void onConfigureClosed() {
            editingLinks = false;
            super.onConfigureClosed();
        }

        @Override
        public boolean onConfigureBuildTapped(Building other) {
            if (other == this) {
                deselect();
                return false;
            }
            if (editingLinks && other instanceof NodeBuild peer && canLink(peer)) {
                editLink(peer.pos());
                return false;
            }
            return true;
        }

        @Override
        public void add() {
            boolean wasAdded = added;
            super.add();
            if (!wasAdded && added) EntangleNetwork.register(this);
        }

        @Override
        public void remove() {
            if (added) EntangleNetwork.unregister(this);
            super.remove();
        }

        @Override
        public void changeTeam(Team next) {
            if (team == next) return;
            if (isAdded()) EntangleNetwork.unregister(this);
            super.changeTeam(next);
            if (isAdded()) EntangleNetwork.register(this);
        }

        void transferred() {
            lastTransferTime = Time.time;
            state = sender() ? State.sending : State.receiving;
        }

        boolean recent() {
            return Time.time - lastTransferTime < 24f;
        }

        State displayState() {
            return enabled ? state : State.disabled;
        }

        // Inventory deltas use Call.setItem and link/filter edits use tileConfig. Only
        // mirror the scheduler's verdict here, without re-sending every edge on each snapshot.
        @Override
        public void writeSync(Writes write) {
            write.b(state.ordinal());
        }

        @Override
        public void readSync(Reads read, byte revision) {
            state = State.all[read.ub()];
        }

        @Override
        public void draw() {
            super.draw();
            if (!Vars.headless) EntangleFx.drawNode(this,
                this instanceof EntangleVaultBlock.EntangleVaultBuild v ? v.requested.orderedItems() : null, displayState());
        }
    }
}
