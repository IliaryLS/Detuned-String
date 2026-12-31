package detunedstring.world.blocks.entangle;

import arc.Events;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Time;
import detunedstring.DetunedStringMod;
import detunedstring.graphics.EntangleFx;
import detunedstring.world.blocks.entangle.EntangleAnchorBlock.EntangleAnchorBuild;
import detunedstring.world.blocks.entangle.EntangleVaultBlock.EntangleVaultBuild;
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
    public static final int SEND_THRESHOLD = 30;
    public static final int RECEIVE_THRESHOLD = 100;
    public static final int CORE_OP_RESERVE = 30;
    public static final float TICK_INTERVAL = 3f; // 20 Hz

    private static final int TEAM_COUNT = 256;
    @SuppressWarnings("unchecked")
    private static final Seq<EntangleAnchorBuild>[] anchors = new Seq[TEAM_COUNT];
    @SuppressWarnings("unchecked")
    private static final Seq<EntangleVaultBuild>[] vaults = new Seq[TEAM_COUNT];

    private static Item operatorItem;
    private static float tickAccum = 0f;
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
            tickAccum += Time.delta;
            if (tickAccum >= TICK_INTERVAL) {
                tickAccum -= TICK_INTERVAL;
                stepAllTeams();
            }
        });
        Events.run(EventType.Trigger.draw, EntangleNetwork::drawMatchedLinks);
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
        EntangleFx.clearBeams();
        tickAccum = 0f;
    }

    static void registerAnchor(EntangleAnchorBuild b) {
        if (b == null || b.team == null) return;
        Seq<EntangleAnchorBuild> list = anchors[b.team.id & 0xFF];
        if (!list.contains(b, true)) {
            list.add(b);
        }
    }

    static void unregisterAnchor(EntangleAnchorBuild b) {
        if (b == null || b.team == null) return;
        anchors[b.team.id & 0xFF].remove(b, true);
    }

    static void registerVault(EntangleVaultBuild b) {
        if (b == null || b.team == null) return;
        Seq<EntangleVaultBuild> list = vaults[b.team.id & 0xFF];
        if (!list.contains(b, true)) {
            list.add(b);
        }
    }

    static void unregisterVault(EntangleVaultBuild b) {
        if (b == null || b.team == null) return;
        vaults[b.team.id & 0xFF].remove(b, true);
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

        Seq<Item> allItems = Vars.content.items();
        int itemCount = allItems.size;
        float now = Time.time;

        // Cache profiles and reset status states
        RequestProfile[] vProfiles = new RequestProfile[tVaults.size];
        boolean[] vReceived = new boolean[tVaults.size];
        boolean[] vWaiting = new boolean[tVaults.size];

        for (int vi = 0; vi < tVaults.size; vi++) {
            EntangleVaultBuild v = tVaults.get(vi);
            RequestProfile prof = scanUnloaders(v, op);
            if (v.configItem != null && v.configItem != op) {
                prof.hasEnabledUnloader = true;
                prof.designatedItems.add(v.configItem);
            }
            vProfiles[vi] = prof;
            if (!v.enabled) {
                v.statusState = 0;
                continue;
            }
            if (!v.isMerged()) {
                // Exact v0.17 wildcard sample reset & promotion
                if (!prof.hasWildcard) {
                    v.resetWildcardTracking();
                } else {
                    for (int ii = 0; ii < itemCount; ii++) {
                        Item it = allItems.get(ii);
                        if (it == op) continue;
                        if (v.sampledItems.contains(it) && v.items.get(it) == 0) {
                            v.activeItems.add(it);
                            v.sampledItems.remove(it);
                        }
                    }
                }
            }
        }

        boolean[] aUnmatched = new boolean[tAnchors.size];
        boolean[] aSent = new boolean[tAnchors.size];

        // ------------------------------------------------------------------
        // Pass 1: Ordinary Anchors -> Ordinary Vaults first, then Merged Vaults
        // ------------------------------------------------------------------
        for (int ai = 0; ai < tAnchors.size; ai++) {
            EntangleAnchorBuild a = tAnchors.get(ai);
            if (!a.enabled || a.isMerged()) continue;
            EntangleVaultBuild directV = a.linkedVault();

            for (int ii = 0; ii < itemCount; ii++) {
                Item it = allItems.get(ii);
                if (it == op) continue;
                if (a.configItem != null && a.configItem != op && it != a.configItem) continue;
                int aStock = a.items.get(it);
                if (aStock <= SEND_THRESHOLD) continue;

                boolean matchedAnyOrdinary = false;
                boolean partialStay = false;

                // Try direct linked Vault first if compatible
                if (directV != null && directV.enabled && !directV.isMerged()) {
                    int dvOps = directV.items.get(op);
                    boolean directMatch = directV.configItem == null || directV.configItem == it;
                    int dvStock = directV.items.get(it);
                    if (directMatch && dvOps > 0 && dvStock < RECEIVE_THRESHOLD) {
                        int need = directV.block.itemCapacity - dvStock;
                        int amt = Math.min(aStock, Math.min(need, dvOps));
                        if (amt > 0) {
                            matchedAnyOrdinary = true;
                            aStock -= amt;
                            setItemSynced(a, it, aStock);
                            setItemSynced(directV, it, dvStock + amt);
                            setItemSynced(directV, op, dvOps - amt);
                            a.lastTransferTime = now;
                            directV.lastTransferTime = now;
                            aSent[ai] = true;
                            int dvi = tVaults.indexOf(directV, true);
                            if (dvi >= 0) vReceived[dvi] = true;
                            if (aStock > 0) partialStay = true;
                        }
                    }
                }

                // Try ordinary vaults first: rank by designated > wildcard, lowest stock, nearest distance
                while (aStock > 0) {
                    int bestIdx = -1;
                    boolean bestDesig = false;
                    boolean bestIsSample = false;
                    int bestStock = Integer.MAX_VALUE;
                    int bestNeed = 0;
                    float bestDst2 = Float.MAX_VALUE;

                    for (int vi = 0; vi < tVaults.size; vi++) {
                        EntangleVaultBuild v = tVaults.get(vi);
                        if (!v.enabled || v.isMerged()) continue;
                        RequestProfile prof = vProfiles[vi];
                        int vOps = v.items.get(op);
                        if (vOps <= 0) continue;

                        boolean isDesig = prof.designatedItems.contains(it);
                        boolean isWild = !isDesig && prof.hasWildcard;
                        if (!isDesig && !isWild) continue;

                        int vStock = v.items.get(it);
                        int need = 0;
                        boolean isSample = false;
                        if (isDesig) {
                            if (vStock < RECEIVE_THRESHOLD) {
                                need = v.block.itemCapacity - vStock;
                            }
                        } else {
                            if (v.activeItems.contains(it)) {
                                if (vStock < RECEIVE_THRESHOLD) {
                                    need = v.block.itemCapacity - vStock;
                                }
                            } else if (!v.sampledItems.contains(it) && vStock == 0) {
                                need = 1;
                                isSample = true;
                            }
                        }
                        if (need <= 0) continue;

                        float dst2 = a.dst2(v);
                        if (isBetterTarget(bestIdx, isDesig, vStock, dst2, bestDesig, bestStock, bestDst2)) {
                            bestIdx = vi;
                            bestDesig = isDesig;
                            bestIsSample = isSample;
                            bestStock = vStock;
                            bestNeed = need;
                            bestDst2 = dst2;
                        }
                    }

                    if (bestIdx < 0) break;

                    EntangleVaultBuild v = tVaults.get(bestIdx);
                    int vOps = v.items.get(op);
                    int vStock = v.items.get(it);
                    int amt = Math.min(aStock, Math.min(bestNeed, vOps));
                    if (amt <= 0) break;

                    matchedAnyOrdinary = true;
                    aStock -= amt;
                    setItemSynced(a, it, aStock);
                    setItemSynced(v, it, vStock + amt);
                    setItemSynced(v, op, vOps - amt);
                    if (bestIsSample) {
                        v.sampledItems.add(it);
                    }
                    a.lastTransferTime = now;
                    v.lastTransferTime = now;
                    aSent[ai] = true;
                    vReceived[bestIdx] = true;

                    if (aStock > 0) {
                        partialStay = true;
                    }
                    // If this was a 1-item sample, don't keep looping into same item on that vault
                    if (bestIsSample && aStock > 0) {
                        continue;
                    }
                    if (aStock > 0 && bestNeed > amt) {
                        // Ran out of ops on that vault; try next matching vault
                        continue;
                    }
                    if (aStock > 0) {
                        continue;
                    }
                }

                // If NOT matched to any ordinary vault on this pass, try merged vaults (core recycle)
                if (!matchedAnyOrdinary && !partialStay && aStock > SEND_THRESHOLD) {
                    int bestIdx = -1;
                    boolean bestDesig = false;
                    float bestDst2 = Float.MAX_VALUE;

                    for (int vi = 0; vi < tVaults.size; vi++) {
                        EntangleVaultBuild v = tVaults.get(vi);
                        if (!v.enabled || !v.isMerged()) continue;
                        if (hasDisabledSwitch(v)) continue;
                        RequestProfile prof = vProfiles[vi];
                        boolean isDesig = prof.designatedItems.contains(it);
                        boolean isWild = !isDesig && prof.hasWildcard;
                        if (!isDesig && !isWild) continue;

                        Building core = v.storageTarget();
                        int coreOps = core.items.get(op);
                        if (coreOps <= CORE_OP_RESERVE) continue;
                        int coreFree = core.getMaximumAccepted(it) - core.items.get(it);
                        if (coreFree <= 0) continue;

                        float dst2 = a.dst2(v);
                        if (isBetterCoreTarget(bestIdx, isDesig, dst2, bestDesig, bestDst2)) {
                            bestIdx = vi;
                            bestDesig = isDesig;
                            bestDst2 = dst2;
                        }
                    }

                    if (bestIdx >= 0) {
                        EntangleVaultBuild v = tVaults.get(bestIdx);
                        Building core = v.storageTarget();
                        int coreOps = core.items.get(op);
                        int availOps = coreOps - CORE_OP_RESERVE;
                        int coreStock = core.items.get(it);
                        int coreFree = core.getMaximumAccepted(it) - coreStock;
                        int amt = Math.min(aStock, Math.min(coreFree, availOps));
                        if (amt > 0) {
                            aStock -= amt;
                            setItemSynced(a, it, aStock);
                            setItemSynced(core, it, coreStock + amt);
                            setItemSynced(core, op, coreOps - amt);
                            a.lastTransferTime = now;
                            v.lastTransferTime = now;
                            aSent[ai] = true;
                            vReceived[bestIdx] = true;
                        }
                    } else {
                        aUnmatched[ai] = true;
                    }
                } else if (aStock > SEND_THRESHOLD && !matchedAnyOrdinary) {
                    aUnmatched[ai] = true;
                }
            }
        }

        // ------------------------------------------------------------------
        // Pass 2: Merged Anchors (Core Supply) -> Ordinary Vaults ONLY
        //         (double operator cost: 1 from core + 1 from vault per item)
        // ------------------------------------------------------------------
        for (int ai = 0; ai < tAnchors.size; ai++) {
            EntangleAnchorBuild a = tAnchors.get(ai);
            if (!a.enabled || !a.isMerged()) continue;
            if (hasDisabledSwitch(a)) continue;

            RequestProfile aProf = scanUnloaders(a, op);
            boolean allowAll;
            ObjectSet<Item> allowSet;
            if (!aProf.hasAnyUnloader || aProf.hasWildcard) {
                allowAll = true;
                allowSet = null;
            } else if (aProf.hasEnabledUnloader) {
                allowAll = false;
                allowSet = aProf.designatedItems;
            } else {
                // All attached unloaders disabled -> output nothing
                continue;
            }

            Building core = a.storageTarget();
            int coreOps = core.items.get(op);
            if (coreOps <= CORE_OP_RESERVE) continue;

            for (int ii = 0; ii < itemCount; ii++) {
                Item it = allItems.get(ii);
                if (it == op) continue;
                if (a.configItem != null && a.configItem != op && it != a.configItem) continue;
                if (!allowAll && !allowSet.contains(it)) continue;

                int coreStock = core.items.get(it);
                if (coreStock <= 0) continue;

                coreOps = core.items.get(op);
                while (coreStock > 0 && coreOps > CORE_OP_RESERVE) {
                    int bestIdx = -1;
                    boolean bestDesig = false;
                    boolean bestIsSample = false;
                    int bestStock = Integer.MAX_VALUE;
                    int bestNeed = 0;
                    float bestDst2 = Float.MAX_VALUE;

                    for (int vi = 0; vi < tVaults.size; vi++) {
                        EntangleVaultBuild v = tVaults.get(vi);
                        if (!v.enabled || v.isMerged()) continue;
                        RequestProfile prof = vProfiles[vi];
                        int vOps = v.items.get(op);
                        if (vOps <= 0) continue;

                        boolean isDesig = prof.designatedItems.contains(it);
                        boolean isWild = !isDesig && prof.hasWildcard;
                        if (!isDesig && !isWild) continue;

                        int vStock = v.items.get(it);
                        int need = 0;
                        boolean isSample = false;
                        if (isDesig) {
                            if (vStock < RECEIVE_THRESHOLD) {
                                need = v.block.itemCapacity - vStock;
                            }
                        } else {
                            if (v.activeItems.contains(it)) {
                                if (vStock < RECEIVE_THRESHOLD) {
                                    need = v.block.itemCapacity - vStock;
                                }
                            } else if (!v.sampledItems.contains(it) && vStock == 0) {
                                need = 1;
                                isSample = true;
                            }
                        }
                        if (need <= 0) continue;

                        float dst2 = a.dst2(v);
                        if (isBetterTarget(bestIdx, isDesig, vStock, dst2, bestDesig, bestStock, bestDst2)) {
                            bestIdx = vi;
                            bestDesig = isDesig;
                            bestIsSample = isSample;
                            bestStock = vStock;
                            bestNeed = need;
                            bestDst2 = dst2;
                        }
                    }

                    if (bestIdx < 0) break;

                    EntangleVaultBuild v = tVaults.get(bestIdx);
                    int vOps = v.items.get(op);
                    int vStock = v.items.get(it);
                    int availCoreOps = coreOps - CORE_OP_RESERVE;
                    int amt = Math.min(Math.min(coreStock, bestNeed), Math.min(availCoreOps, vOps));
                    if (amt <= 0) break;

                    coreStock -= amt;
                    coreOps -= amt;
                    setItemSynced(core, it, coreStock);
                    setItemSynced(core, op, coreOps);
                    setItemSynced(v, it, vStock + amt);
                    setItemSynced(v, op, vOps - amt);
                    if (bestIsSample) {
                        v.sampledItems.add(it);
                    }
                    a.lastTransferTime = now;
                    v.lastTransferTime = now;
                    aSent[ai] = true;
                    vReceived[bestIdx] = true;
                }
            }
        }

        // ------------------------------------------------------------------
        // Pass 3: Update visual diamond states on anchors & vaults
        // ------------------------------------------------------------------
        for (int ai = 0; ai < tAnchors.size; ai++) {
            EntangleAnchorBuild a = tAnchors.get(ai);
            if (!a.enabled) {
                a.statusState = 0;
            } else if (aSent[ai] || (now - a.lastTransferTime) < 20f) {
                a.statusState = 2; // purple
            } else if (aUnmatched[ai]) {
                a.statusState = 1; // yellow
            } else {
                a.statusState = 0;
            }
        }

        for (int vi = 0; vi < tVaults.size; vi++) {
            EntangleVaultBuild v = tVaults.get(vi);
            if (!v.enabled) {
                v.statusState = 0;
                continue;
            }
            RequestProfile prof = vProfiles[vi];
            if (!prof.hasEnabledUnloader) {
                v.statusState = 1; // grey: no active request
                continue;
            }
            Building storage = v.storageTarget();
            int ops = storage.items.get(op);
            if (v.isMerged() ? ops <= CORE_OP_RESERVE : ops <= 0) {
                v.statusState = 2; // red: no operators
                continue;
            }
            if (vReceived[vi] || (now - v.lastTransferTime) < 20f) {
                v.statusState = 4; // purple: recently received
                continue;
            }
            if (!v.isMerged()) {
                for (int ii = 0; ii < itemCount; ii++) {
                    Item it = allItems.get(ii);
                    if (it == op) continue;
                    boolean isDesig = prof.designatedItems.contains(it);
                    int stock = v.items.get(it);
                    if ((isDesig && stock < RECEIVE_THRESHOLD)
                        || (prof.hasWildcard && v.sampledItems.contains(it))
                        || (prof.hasWildcard && v.activeItems.contains(it) && stock < RECEIVE_THRESHOLD)) {
                        vWaiting[vi] = true;
                        break;
                    }
                }
            }
            v.statusState = vWaiting[vi] ? (byte) 3 : (byte) 4;
        }
    }

    private static boolean isBetterTarget(int bestIdx, boolean isDesig, int stock, float dst2,
                                          boolean bestDesig, int bestStock, float bestDst2) {
        if (bestIdx < 0) return true;
        if (isDesig != bestDesig) return isDesig;
        if (stock != bestStock) return stock < bestStock;
        return dst2 < bestDst2;
    }

    private static boolean isBetterCoreTarget(int bestIdx, boolean isDesig, float dst2,
                                              boolean bestDesig, float bestDst2) {
        if (bestIdx < 0) return true;
        if (isDesig != bestDesig) return isDesig;
        return dst2 < bestDst2;
    }

    /**
     * Checks strictly orthogonal (non-diagonal) same-team neighbors for any disabled SwitchBlock.
     */
    public static boolean hasDisabledSwitch(Building b) {
        int size = b.block.size;
        int offset = -(size - 1) / 2;
        int minX = b.tileX() + offset;
        int minY = b.tileY() + offset;
        int maxX = minX + size - 1;
        int maxY = minY + size - 1;

        for (int x = minX; x <= maxX; x++) {
            if (isDisabledSwitch(Vars.world.build(x, minY - 1), b.team)) return true;
            if (isDisabledSwitch(Vars.world.build(x, maxY + 1), b.team)) return true;
        }
        for (int y = minY; y <= maxY; y++) {
            if (isDisabledSwitch(Vars.world.build(minX - 1, y), b.team)) return true;
            if (isDisabledSwitch(Vars.world.build(maxX + 1, y), b.team)) return true;
        }
        return false;
    }

    private static boolean isDisabledSwitch(Building n, Team team) {
        return n != null && n.team == team && n instanceof SwitchBlock.SwitchBuild sw && !sw.enabled;
    }

    /**
     * Scans strictly orthogonal (non-diagonal) same-team Unloader neighbors around building footprint.
     */
    public static RequestProfile scanUnloaders(Building b, Item op) {
        RequestProfile prof = new RequestProfile();
        ObjectSet<Building> seen = new ObjectSet<>();
        int size = b.block.size;
        int offset = -(size - 1) / 2;
        int minX = b.tileX() + offset;
        int minY = b.tileY() + offset;
        int maxX = minX + size - 1;
        int maxY = minY + size - 1;

        for (int x = minX; x <= maxX; x++) {
            inspectUnloader(Vars.world.build(x, minY - 1), b.team, op, seen, prof);
            inspectUnloader(Vars.world.build(x, maxY + 1), b.team, op, seen, prof);
        }
        for (int y = minY; y <= maxY; y++) {
            inspectUnloader(Vars.world.build(minX - 1, y), b.team, op, seen, prof);
            inspectUnloader(Vars.world.build(maxX + 1, y), b.team, op, seen, prof);
        }
        return prof;
    }

    private static void inspectUnloader(Building n, Team team, Item op, ObjectSet<Building> seen, RequestProfile prof) {
        if (n == null || n.team != team || !(n instanceof Unloader.UnloaderBuild u)) return;
        if (!seen.add(u)) return;
        prof.hasAnyUnloader = true;
        if (!u.enabled) return;
        prof.hasEnabledUnloader = true;
        if (u.sortItem == null) {
            prof.hasWildcard = true;
        } else if (u.sortItem != op) {
            prof.designatedItems.add(u.sortItem);
        }
    }

    /**
     * Draws calm steady connection lines between directly linked or item-matched
     * Entangle Anchors and Vaults (no per-tick pulse/beam spam).
     */
    public static void drawMatchedLinks() {
        if (Vars.headless || Vars.state == null || !Vars.state.isPlaying()) return;
        Item op = getOperatorItem();
        if (op == null) return;

        Building selected = (Vars.control != null && Vars.control.input != null && Vars.control.input.config != null)
            ? Vars.control.input.config.getSelected() : null;

        for (int tid = 0; tid < TEAM_COUNT; tid++) {
            Seq<EntangleAnchorBuild> tAnchors = anchors[tid];
            Seq<EntangleVaultBuild> tVaults = vaults[tid];
            if (tAnchors.isEmpty() || tVaults.isEmpty()) continue;

            for (int ai = 0; ai < tAnchors.size; ai++) {
                EntangleAnchorBuild a = tAnchors.get(ai);
                if (!a.isValid() || !a.enabled) continue;
                EntangleVaultBuild directV = a.linkedVault();

                if (directV != null && directV.enabled && !(a.isMerged() && directV.isMerged())) {
                    boolean conflict = a.configItem != null && directV.configItem != null
                        && a.configItem != directV.configItem;
                    if (!conflict) {
                        boolean hl = (selected == a || selected == directV);
                        EntangleFx.drawLinkLine(a.x, a.y, directV.x, directV.y,
                            EntangleFx.COLOR_CYAN, hl ? 0.85f : 0.36f, hl);
                    }
                }

                // Auto-matched links when anchor has a direct item config
                if (a.configItem != null && a.configItem != op) {
                    for (int vi = 0; vi < tVaults.size; vi++) {
                        EntangleVaultBuild v = tVaults.get(vi);
                        if (!v.isValid() || !v.enabled || v == directV) continue;
                        if (a.isMerged() && v.isMerged()) continue;
                        boolean matched = (v.configItem == a.configItem);
                        if (!matched) {
                            RequestProfile prof = scanUnloaders(v, op);
                            matched = prof.designatedItems.contains(a.configItem);
                        }
                        if (matched) {
                            boolean hl = (selected == a || selected == v);
                            EntangleFx.drawLinkLine(a.x, a.y, v.x, v.y,
                                EntangleFx.COLOR_PURPLE, hl ? 0.78f : 0.24f, hl);
                        }
                    }
                }
            }
        }
    }

    public static final class RequestProfile {
        public boolean hasAnyUnloader;
        public boolean hasEnabledUnloader;
        public boolean hasWildcard;
        public final ObjectSet<Item> designatedItems = new ObjectSet<>();
    }
}
