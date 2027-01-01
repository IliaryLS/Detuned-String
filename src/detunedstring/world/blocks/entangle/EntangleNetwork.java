package detunedstring.world.blocks.entangle;

import arc.Events;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import detunedstring.DetunedStringMod;
import detunedstring.world.blocks.entangle.EntangleAnchorBlock.EntangleAnchorBuild;
import detunedstring.world.blocks.entangle.EntangleVaultBlock.EntangleVaultBuild;
import detunedstring.world.blocks.entangle.EntangleNodeBlock.NodeBuild;
import detunedstring.world.blocks.entangle.EntangleNodeBlock.State;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.type.Item;
import mindustry.world.blocks.logic.SwitchBlock;
import mindustry.world.blocks.storage.Unloader;

/**
 * Native Java scheduler for Entangle Logistics (replacing entangle-logistics-wp.mlog v0.17).
 * Supports all 256 teams with no world-cell dependency and no 96-building / 208-vault / 64-item limits.
 */
public final class EntangleNetwork {
    public static final int CORE_OP_RESERVE = 30;

    private static final int TEAM_COUNT = 256;
    @SuppressWarnings("unchecked")
    private static final Seq<EntangleAnchorBuild>[] anchors = new Seq[TEAM_COUNT];
    @SuppressWarnings("unchecked")
    private static final Seq<EntangleVaultBuild>[] vaults = new Seq[TEAM_COUNT];

    private static Item operatorItem;
    private static final Seq<EntangleVaultBuild> available = new Seq<>();
    private static final Target bestTarget = new Target();
    private static boolean eventsRegistered = false;

    static {
        for (int i = 0; i < TEAM_COUNT; i++) {
            anchors[i] = new Seq<>();
            vaults[i] = new Seq<>();
        }
    }

    private EntangleNetwork() {}

    public static void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;

        Events.on(EventType.ContentInitEvent.class, e -> resolveItems());
        Events.on(EventType.ResetEvent.class, e -> clearAll());
        Events.run(EventType.Trigger.update, () -> {
            if (Vars.state == null || !Vars.state.isPlaying() || Vars.state.isPaused()) return;
            if (Vars.net.client()) return;
            stepAllTeams();
        });
        Events.on(EventType.WorldLoadEvent.class, e -> {
            // readBase restores the saved team AFTER add(), without changeTeam().
            // Rebuild both indices only once all buildings have their final owners.
            clearAll();
            for (Building b : mindustry.gen.Groups.build) if (b instanceof NodeBuild node) register(node);
            for (var team : vaults) for (var v : team) v.sources.clear();
            for (var team : anchors) for (var a : team) {
                var it = a.links.iterator();
                while (it.hasNext) {
                    var v = a.vault(it.next());
                    if (v == null) it.remove();
                    else v.sources.add(a.pos());
                }
            }
        });
    }

    public static void resolveItems() {
        operatorItem = Vars.content.item(DetunedStringMod.name("entangle-operator"));
    }

    public static Item getOperatorItem() {
        if (operatorItem == null && Vars.content != null) {
            operatorItem = Vars.content.item(DetunedStringMod.name("entangle-operator"));
        }
        return operatorItem;
    }

    public static void clearAll() {
        for (int i = 0; i < TEAM_COUNT; i++) {
            anchors[i].clear();
            vaults[i].clear();
        }
        available.clear();
        bestTarget.vault = null;
    }

    static void register(NodeBuild b) {
        int tid = b.team.id & 0xff;
        if (b instanceof EntangleAnchorBuild a) anchors[tid].addUnique(a);
        if (b instanceof EntangleVaultBuild v) vaults[tid].addUnique(v);
    }

    static void unregister(NodeBuild b) {
        b.disconnectAll();
        int tid = b.team.id & 0xff;
        if (b instanceof EntangleAnchorBuild a) anchors[tid].remove(a, true);
        if (b instanceof EntangleVaultBuild v) vaults[tid].remove(v, true);
    }

    public static void setItemSynced(Building b, Item item, int amount) {
        if (b == null || item == null) return;
        int clamped = Math.max(0, amount);
        b.items.set(item, clamped);
        if (Vars.net.server()) {
            Call.setItem(b, item, clamped);
        }
    }

    public static void stepAllTeams() {
        if (getOperatorItem() == null) return;
        for (int id = 0; id < TEAM_COUNT; id++) {
            if (!anchors[id].isEmpty() || !vaults[id].isEmpty()) {
                stepTeam(Team.get(id));
            }
        }
    }

    public static void stepTeam(Team team) {
        Item op = getOperatorItem();
        if (op == null || team == null) return;
        int tid = team.id & 0xFF;
        Seq<EntangleAnchorBuild> tAnchors = anchors[tid];
        Seq<EntangleVaultBuild> tVaults = vaults[tid];

        // Prune dead / mismatched buildings cleanly
        for (int i = tAnchors.size - 1; i >= 0; i--) {
            EntangleAnchorBuild a = tAnchors.get(i);
            if (!a.isValid() || a.team != team) {
                tAnchors.remove(i);
            }
        }
        for (int i = tVaults.size - 1; i >= 0; i--) {
            EntangleVaultBuild v = tVaults.get(i);
            if (!v.isValid() || v.team != team) {
                tVaults.remove(i);
            }
        }
        if (tAnchors.isEmpty() && tVaults.isEmpty()) return;

        // Prepare each footprint once. Requests, switches and sampled items remain
        // stable during this step, but stock and operator budgets are always read live.
        available.clear();
        for (var v : tVaults) {
            v.profile.scan(v, op);
            // Explicit receiver choices take precedence over nearby unloaders.
            // Clearing the list restores the automatic unloader / direct behavior.
            if (!v.requested.isEmpty()) {
                v.profile.designated.clear();
                v.profile.designated.addAll(v.requested);
                v.profile.hasWildcard = false;
            }
            if (v.enabled && !v.isMerged()) v.updateSamples();
            if (!v.enabled || (v.isMerged() && v.profile.blocked)) continue;
            if (v.storageTarget().items.get(op) <= (v.isMerged() ? CORE_OP_RESERVE : 0)) continue;
            if (v.connectionCount() != 0 || v.profile.hasWildcard || !v.profile.designated.isEmpty()) available.add(v);
        }

        // Ordinary supply precedes core exports. Both use the same selection and
        // accounting path. Only a wholly unmatched ordinary batch may be recycled.
        for (var a : tAnchors) if (!a.isMerged()) send(a, available, op, bestTarget);
        for (var a : tAnchors) if (a.isMerged()) send(a, available, op, bestTarget);
        for (var v : tVaults) v.state = receiverState(v, op);
        bestTarget.vault = null;
        available.clear();
    }

    private static void send(EntangleAnchorBuild a, Seq<EntangleVaultBuild> targets, Item op, Target best) {
        boolean core = a.isMerged();
        if (core) a.profile.scan(a, op);
        if (!a.enabled || (core && (a.profile.blocked || a.profile.allDisabled()))) {
            a.state = State.disabled;
            return;
        }
        Building source = a.storageTarget();
        if (core && source.items.get(op) <= CORE_OP_RESERVE) {
            a.state = State.reserve;
            return;
        }
        if (source.items.empty()) {
            a.state = a.recent() ? State.sending : State.idle;
            return;
        }
        boolean unmatched = false;
        for (Item item : Vars.content.items()) {
            if (item == op) continue;
            if (core && !a.profile.exports(item)) continue;
            int stock = source.items.get(item);
            if (stock == 0) continue;
            boolean sent = false;
            while (stock > 0) {
                int available = core ? Math.min(stock, source.items.get(op) - CORE_OP_RESERVE) : stock;
                if (available <= 0) break;
                best.choose(a, targets, item, op, !core && !sent);
                if (best.vault == null) break;
                int amount = Math.min(available, best.amount);
                stock -= amount;
                setItemSynced(source, item, stock);
                if (core) setItemSynced(source, op, source.items.get(op) - amount);
                Building dest = best.vault.storageTarget();
                setItemSynced(dest, item, dest.items.get(item) + amount);
                setItemSynced(dest, op, dest.items.get(op) - amount);
                if (best.sample) best.vault.sampledItems.add(item);
                if (a.linked(best.vault.pos())) a.flash(best.vault);
                a.transferred();
                best.vault.transferred();
                sent = true;
                if (best.vault.isMerged()) break;
            }
            if (!sent) unmatched = true;
        }
        a.state = a.recent() ? State.sending : unmatched ? State.unmatched : State.idle;
    }

    /** Reused across a whole team step. Ties prefer lower inventory, then shorter routes. */
    private static final class Target {
        EntangleVaultBuild vault;
        int amount;
        boolean sample;

        void choose(EntangleAnchorBuild a, Seq<EntangleVaultBuild> targets, Item item, Item op, boolean recycle) {
            vault = null;
            int bestPriority = -1, bestStock = 0;
            float bestDistance = 0;
            for (var v : targets) {
                boolean merged = v.isMerged();
                if (!v.enabled || (merged && (!recycle || v.profile.blocked))) continue;
                Building dest = v.storageTarget();
                int budget = dest.items.get(op) - (merged ? CORE_OP_RESERVE : 0);
                if (budget <= 0) continue;
                int stock = dest.items.get(item);
                if (!merged && stock >= v.block.itemCapacity) continue;

                if (!v.requested.isEmpty() && !v.requested.contains(item)) continue;
                boolean direct = a.linked(v.pos());
                // A direct pair of ordinary nodes can operate without an unloader.
                // Core I/O still requires a request and respects wildcard sampling.
                boolean designated = v.profile.designated.contains(item) || (direct && !a.isMerged() && !merged);
                if (!designated && !v.profile.hasWildcard) continue;
                boolean trial = !merged && !designated && !v.activeItems.contains(item);
                if (trial && (stock > 0 || v.sampledItems.contains(item))) continue;
                int need = trial ? 1 : (merged ? dest.getMaximumAccepted(item) : v.block.itemCapacity) - stock;
                if (need <= 0) continue;

                int priority = (merged ? 0 : 3) + (direct ? 2 : designated ? 1 : 0);
                float distance = a.dst2(v);
                if (priority < bestPriority || (priority == bestPriority &&
                    (stock > bestStock || (stock == bestStock && distance >= bestDistance)))) continue;
                vault = v;
                amount = Math.min(need, budget);
                sample = trial;
                bestPriority = priority;
                bestStock = stock;
                bestDistance = distance;
            }
        }
    }

    private static State receiverState(EntangleVaultBuild v, Item op) {
        if (!v.enabled || (v.isMerged() && v.profile.blocked)) return State.disabled;
        if (v.recent()) return State.receiving;
        if (v.connectionCount() == 0 && v.profile.designated.isEmpty() && !v.profile.hasWildcard) return State.noRequest;
        if (!v.isMerged() && !v.sampledItems.isEmpty()) return State.sample;
        if (!v.isMerged() && !v.profile.designated.isEmpty() && !v.profile.hasWildcard) {
            boolean full = true;
            for (Item item : v.profile.designated) if (v.items.get(item) < v.block.itemCapacity) full = false;
            if (full) return State.supplied;
        }
        int ops = v.storageTarget().items.get(op);
        if (v.isMerged() && ops <= CORE_OP_RESERVE) return State.reserve;
        if (ops <= 0) return State.noOperators;
        return State.waiting;
    }

    /** One pass along the four edges, excluding diagonal and other-team buildings. */
    static final class RequestProfile {
        boolean hasAny, enabled, hasWildcard, blocked;
        final ObjectSet<Item> designated = new ObjectSet<>();

        boolean allDisabled() {
            return hasAny && !enabled;
        }

        boolean exports(Item item) {
            return !hasAny || hasWildcard || designated.contains(item);
        }

        void scan(NodeBuild b, Item op) {
            hasAny = enabled = hasWildcard = blocked = false;
            designated.clear();
            int size = b.block.size;
            int x = b.tileX() - (size - 1) / 2, y = b.tileY() - (size - 1) / 2;
            for (int i = 0; i < size; i++) {
                inspect(Vars.world.build(x + i, y - 1), b.team, op);
                inspect(Vars.world.build(x + i, y + size), b.team, op);
                inspect(Vars.world.build(x - 1, y + i), b.team, op);
                inspect(Vars.world.build(x + size, y + i), b.team, op);
            }
        }

        void inspect(Building neighbor, Team team, Item op) {
            if (neighbor == null || neighbor.team != team) return;
            if (neighbor instanceof SwitchBlock.SwitchBuild && !neighbor.enabled) blocked = true;
            if (!(neighbor instanceof Unloader.UnloaderBuild u)) return;
            hasAny = true;
            if (!u.enabled) return;
            enabled = true;
            if (u.sortItem == null) hasWildcard = true;
            else if (u.sortItem != op) designated.add(u.sortItem);
        }
    }

}
