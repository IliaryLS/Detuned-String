package detunedstring.world.doralia;

import arc.Events;
import arc.math.Mathf;
import arc.struct.IntSeq;
import arc.struct.ObjectIntMap;
import arc.struct.Seq;
import arc.util.Reflect;
import arc.util.Time;
import detunedstring.DetunedStringMod;
import detunedstring.content.ChordaSea;
import detunedstring.entities.abilities.DoraliaDissolveAbility;
import detunedstring.graphics.DoraliaFx;
import mindustry.Vars;
import mindustry.ai.BlockIndexer;
import mindustry.content.Blocks;
import mindustry.content.StatusEffects;
import mindustry.entities.abilities.Ability;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.game.Teams;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.type.StatusEffect;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.storage.CoreBlock;

/**
 * Native Java implementation of Doralia Tiberium Ecology & Assimilation
 * (replacing doralia-ecology-wp.mlog v2.4). Supports all teams with no 1..6 team cap.
 */
public final class DoraliaSystem {
    public static final String TEAM_TAG = "detuned-string-doralia-team";
    private static final String AUTO_TEAM_TAG = TEAM_TAG + "-auto";
    private static boolean mapReserved;
    public static Team doraliaTeam = Team.green;

    public static final float P_DIFFUSION = 0.88f;
    public static final float P_DIFFUSION_ORE = 1.0f;
    public static final float P_DIFFUSION_SUPPRESSED = 0.22f;
    public static final float P_DISSIPATE = 0.04f;
    public static final float P_DISSIPATE_ORE = 0.14f;
    public static final float P_DISSIPATE_CROWD = 0.28f;
    public static final float P_CHEMOTAXIS = 0.80f;
    public static final float P_ORE_CORRUPT = 0.85f;
    public static final float P_SEEP = 0.35f;
    public static final float P_LEAP = 0.28f;
    public static final float ORE_DMG_MULT = 1.5f;
    public static final int CROWD_HI = 9;
    public static final int CROWD_ORE_CAP = 4;
    public static final int MAX_HOP = 4;
    public static final int TICK_BUDGET = 6;
    public static final float HEARTBEAT_TICKS = 60f;
    public static final float ARC_RANGE_WORLD = 8f * Vars.tilesize;
    public static final int ARC_MAX_HOPS = 3;
    public static final float ARC_HEAL_FLAT = 45f;
    public static final float ARC_HEAL_PCT = 0.08f;

    private static final int[][] SEED_OFFSETS = {
        {0, 0}, {1, 0}, {0, 1}, {-1, 0}, {0, -1},
        {2, 0}, {0, 2}, {-2, 0}, {0, -2}
    };

    public static Block activatedDoralia;
    public static Block oreDoralia;
    public static Block oreNormal;
    public static Block orePoor;
    public static Block oreTrace;
    public static Block resonanceTower;

    public static UnitType doraliaSeedUnit;

    public static StatusEffect assimStatus;
    public static StatusEffect resonancingStatus;
    public static StatusEffect liliumDwellStatus;

    private static int scanIndex = 0;
    private static float workAccum = 0f;
    private static float beatAccum = 0f;
    private static boolean eventsRegistered = false;

    private static final Seq<Unit> tmpSeeds = new Seq<>();
    private static final Seq<Unit> tmpUnits = new Seq<>();

    private DoraliaSystem() {}

    public static void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;

        Events.on(EventType.ContentInitEvent.class, e -> resolveContent());
        Events.on(EventType.ResetEvent.class, e -> clearAll());
        Events.on(EventType.WorldLoadEvent.class, e -> selectTeam());
        Events.on(EventType.TileOverlayChangeEvent.class, DoraliaSystem::refreshOreIndex);
        Events.run(EventType.Trigger.update, () -> {
            if (Vars.state == null || !Vars.state.isPlaying() || Vars.state.isPaused()) return;
            if (Vars.net.client()) return;
            stepTick(Time.delta);
        });
        Events.run(EventType.Trigger.draw, DoraliaFx::drawBeams);
    }

    public static void resolveContent() {
        if (Vars.content == null) return;
        activatedDoralia = Vars.content.block(DetunedStringMod.name("activated-doralia"));
        oreDoralia = Vars.content.block(DetunedStringMod.name("ore-doralia"));
        oreNormal = Vars.content.block(DetunedStringMod.name("ore-doralia-normal"));
        orePoor = Vars.content.block(DetunedStringMod.name("ore-doralia-poor"));
        oreTrace = Vars.content.block(DetunedStringMod.name("ore-doralia-trace"));
        resonanceTower = Vars.content.block(DetunedStringMod.name("resonance"));

        doraliaSeedUnit = Vars.content.unit(DetunedStringMod.name("doralia-seed"));

        assimStatus = Vars.content.statusEffect(DetunedStringMod.name("assimtherizing"));
        resonancingStatus = Vars.content.statusEffect(DetunedStringMod.name("resonancing"));
        liliumDwellStatus = Vars.content.statusEffect(DetunedStringMod.name("lilium-dwell"));
    }

    public static void ensureResolved() {
        if (activatedDoralia == null && Vars.content != null) {
            resolveContent();
        }
    }

    public static void clearAll() {
        doraliaTeam = Team.green;
        mapReserved = false;
        scanIndex = 0;
        workAccum = 0f;
        beatAccum = 0f;
        DoraliaMiningSystem.clearAll();
        DoraliaFx.clearBeams();
    }

    // The WP reserves a team per map. Untagged maps can already have green players.
    private static void selectTeam() {
        var tags = Vars.state.rules.tags;
        int configured = tags.getInt(TEAM_TAG, -1);
        mapReserved = configured > 0 && configured < Team.all.length;
        int saved = tags.getInt(AUTO_TEAM_TAG, -1);
        doraliaTeam = mapReserved ? Team.get(configured)
            : saved >= 6 && saved < Team.all.length ? Team.get(saved) : Team.green;
    }

    private static boolean selectUnusedTeam() {
        for (int id = 6; id < Team.all.length; id++) {
            Team candidate = Team.get(id);
            if (!occupied(candidate) && candidate.data().buildings.isEmpty() && candidate.data().units.isEmpty()) {
                doraliaTeam = candidate;
                // An automatically chosen team can still be claimed by a later player.
                Vars.state.rules.tags.put(AUTO_TEAM_TAG, Integer.toString(id));
                return true;
            }
        }
        return false;
    }

    private static boolean occupied(Team team) {
        return team == Vars.state.rules.defaultTeam || team == Vars.state.rules.waveTeam
            || team.data().hasCore() || team.data().players.any();
    }

    public static boolean isReady() {
        ensureResolved();
        return activatedDoralia != null
            && oreDoralia != null
            && oreNormal != null
            && orePoor != null
            && oreTrace != null
            && resonanceTower != null
            && doraliaSeedUnit != null
            && assimStatus != null;
    }

    public static boolean isDoraliaOre(Block ore) {
        ensureResolved();
        return ore != null
            && (ore == oreDoralia || ore == oreNormal || ore == orePoor || ore == oreTrace);
    }

    public static Block degradeOre(Block ore) {
        ensureResolved();
        if (ore == oreDoralia) return oreNormal;
        if (ore == oreNormal) return orePoor;
        if (ore == orePoor) return oreTrace;
        return Blocks.air;
    }

    public static Block upgradeOre(Block ore) {
        ensureResolved();
        if (ore == oreTrace) return orePoor;
        if (ore == orePoor) return oreNormal;
        if (ore == oreNormal) return oreDoralia;
        return ore;
    }

    public static boolean isImmuneToAssimilation(Unit u) {
        ensureResolved();
        return u == null || (assimStatus != null && u.isImmune(assimStatus));
    }

    public static DoraliaDissolveAbility findDissolveAbility(Unit u) {
        if (u == null || u.type == null || u.type.abilities == null) return null;
        for (Ability ab : u.type.abilities) {
            if (ab instanceof DoraliaDissolveAbility d) {
                return d;
            }
        }
        return null;
    }

    public static boolean canDissolveDoralia(Unit u) {
        return findDissolveAbility(u) != null;
    }

    private static void refreshOreIndex(EventType.TileOverlayChangeEvent event) {
        Tile tile = event.tile;
        // addIndex also registers buildings. The normal tile-change event will
        // discover covered deposits when the occupying structure is removed.
        if (Vars.indexer == null || tile.block() != Blocks.air
            || !(isDoraliaOre(event.previous) || isDoraliaOre(event.overlay))) return;
        Item previous = event.previous.itemDrop == null ? tile.floor().itemDrop : event.previous.itemDrop;
        Item current = tile.drop();
        if (previous == current) return; // all four Doralia grades drop the same item
        if (previous != null && Vars.indexer.hasOre(previous)) removeOldDrop(tile, previous);
        if (current != null) Vars.indexer.addIndex(tile);
    }

    // v160.8 removeIndex only unregisters buildings. Its ore removal pass runs
    // on block placement and reads the *new* drop, so it cannot remove the old
    // entry on an overlay-only change. Mirror just that pass for the affected tile.
    private static void removeOldDrop(Tile tile, Item item) {
        BlockIndexer index = Vars.indexer;
        IntSeq[][][] ores = Reflect.get(BlockIndexer.class, index, "ores");
        int size = Reflect.get(BlockIndexer.class, "quadrantSize");
        if (ores == null || item.id >= ores.length || ores[item.id] == null) return;
        IntSeq bucket = ores[item.id][tile.x / size][tile.y / size];
        if (bucket == null || !bucket.removeValue(tile.pos())) return;
        ObjectIntMap<Item> counts = Reflect.get(BlockIndexer.class, index, "allOres");
        if (counts.increment(item, -1) == 1 && !index.hasWallOre(item)) {
            index.getAllPresentOres().remove(item, true);
        }
    }

    public static void setOreSynced(Tile tile, Block ore) {
        if (tile == null || ore == null || tile.overlay() == ore) return;
        if (Vars.net.server()) {
            tile.setOverlayNet(ore);
        } else {
            tile.setOverlay(ore);
        }
    }

    public static void setBlockSynced(Tile tile, Block block, Team team) {
        if (tile == null || block == null || team == null) return;
        if (Vars.net.server()) {
            Call.setTile(tile, block, team, 0);
        } else {
            tile.setBlock(block, team, 0);
        }
    }

    public static void stepTick(float delta) {
        if (!isReady() || Vars.world == null || Vars.world.tiles == null) return;
        if (!mapReserved && occupied(doraliaTeam) && !selectUnusedTeam()) return;
        harvestSeeds();
        stepGlobalUnitAssimilation();
        stepEcology(delta);
        DoraliaMiningSystem.stepMining(delta);
    }

    /**
     * Harvests Sundial-spawned doralia-seed units across all teams into a 5-tile ore cross + 1 activated-doralia node.
     */
    public static int harvestSeeds() {
        ensureResolved();
        if (doraliaSeedUnit == null || activatedDoralia == null || oreDoralia == null || Groups.unit == null) return 0;

        tmpSeeds.clear();
        for (Unit u : Groups.unit) {
            if (u != null && !u.dead && u.health > 0f && u.type == doraliaSeedUnit) {
                tmpSeeds.add(u);
            }
        }

        int harvested = 0;
        for (Unit seed : tmpSeeds) {
            int sx = Math.round(seed.x / Vars.tilesize);
            int sy = Math.round(seed.y / Vars.tilesize);

            if (Vars.net.server()) {
                Call.unitDespawn(seed);
            } else {
                seed.remove();
            }

            boolean placedNode = false;
            for (int k = 0; k < SEED_OFFSETS.length; k++) {
                if (k >= 5 && placedNode) break;
                int tx = sx + SEED_OFFSETS[k][0];
                int ty = sy + SEED_OFFSETS[k][1];
                if (tx < 0 || ty < 0 || tx >= Vars.world.width() || ty >= Vars.world.height()) continue;
                Tile t = Vars.world.tile(tx, ty);
                if (t == null) continue;
                Block flr = t.floor();
                if (flr == Blocks.empty || flr == Blocks.space
                    || flr == Blocks.deepwater || flr == ChordaSea.deep || flr == Blocks.deepTaintedWater) {
                    continue;
                }

                if (t.block() == Blocks.air) {
                    setOreSynced(t, oreDoralia);
                    if (!placedNode) {
                        setBlockSynced(t, activatedDoralia, doraliaTeam);
                        DoraliaFx.playEffect(DoraliaFx.assimilationWave, t.worldx(), t.worldy(), 2.6f, DoraliaFx.COLOR_WAVE);
                        placedNode = true;
                    }
                } else if (k < 5 && t.build != null) {
                    setOreSynced(t, oreDoralia);
                }
            }
            harvested++;
        }
        tmpSeeds.clear();
        return harvested;
    }

    /**
     * Converts low-HP non-player, non-miner units afflicted with assimtherizing into doraliaTeam.
     */
    public static int stepGlobalUnitAssimilation() {
        ensureResolved();
        if (assimStatus == null || Groups.unit == null) return 0;

        tmpUnits.clear();
        for (Unit u : Groups.unit) {
            if (u == null || u.dead || u.health <= 0f) continue;
            if (u.team == doraliaTeam) continue;
            if (u.isPlayer() || isImmuneToAssimilation(u)) continue;
            if (u.health <= u.maxHealth * 0.2f && u.hasEffect(assimStatus)) {
                tmpUnits.add(u);
            }
        }

        int converted = 0;
        for (Unit u : tmpUnits) {
            u.team(doraliaTeam);
            u.health = u.maxHealth * 0.5f;
            u.unapply(assimStatus);
            u.unapply(StatusEffects.corroded);
            DoraliaFx.playEffect(DoraliaFx.assimilationWave, u.x, u.y, 2.4f, DoraliaFx.COLOR_WAVE);
            converted++;
        }
        tmpUnits.clear();
        return converted;
    }

    public static void stepEcology(float delta) {
        if (!isReady()) return;

        Teams.TeamData data = doraliaTeam.data();
        if (data == null || data.buildings == null || data.buildings.isEmpty()) return;

        // Subtle heartbeat pulse on a sampled subset of crystals (client/host visual)
        beatAccum += delta;
        if (beatAccum >= HEARTBEAT_TICKS) {
            beatAccum -= HEARTBEAT_TICKS;
            if (!Vars.headless) {
                int step = Math.max(1, Mathf.ceil(data.buildings.size / 40f));
                for (int i = 0; i < data.buildings.size; i += step) {
                    Building b = data.buildings.get(i);
                    if (b != null && b.isValid() && b.block == activatedDoralia) {
                        DoraliaFx.playEffect(DoraliaFx.crystalPulse, b.x, b.y, 1.0f, DoraliaFx.COLOR_LIGHT);
                    }
                }
            }
        }

        // Rotate through doraliaTeam buildings with budget matching WP heartbeat cadence
        float rate = Math.min(TICK_BUDGET, Math.max(0.1f, data.buildings.size / HEARTBEAT_TICKS));
        workAccum += rate * delta;
        int quota = Math.min(TICK_BUDGET, (int) workAccum);
        if (quota <= 0) return;
        workAccum -= quota;

        for (int i = 0; i < quota; i++) {
            int size = data.buildings.size;
            if (size <= 0) break;
            scanIndex %= size;
            Building b = data.buildings.get(scanIndex++);
            if (b != null && b.isValid()) {
                stepBuildingEcology(b, 0);
            }
        }
    }

    public static void stepBuildingEcology(Building curBuild, int hop) {
        if (curBuild == null || !curBuild.isValid() || !isReady()) return;
        boolean isNode = (curBuild.block == activatedDoralia);
        Tile curTile = curBuild.tile;
        boolean onOre = isDoraliaOre(curTile.overlay());
        // An ordinary green building in an unrelated map must not seed an outbreak.
        // Explicit WP-style reservations retain the original all-buildings behavior.
        if (!isNode && !onOre && !mapReserved
            && doraliaTeam.data().getCount(activatedDoralia) == 0) return;
        boolean onOtherOre = (curTile.overlay() != Blocks.air && !onOre);

        int cx = curBuild.tileX();
        int cy = curBuild.tileY();

        // Count nearby activated-doralia nodes within 3 tiles (crowd pressure)
        int crowdN = countNearbyNodes(cx, cy, 3, CROWD_HI);

        // Scan nearby non-doraliaTeam buildings within 5 tiles (resonance suppression & chemotaxis)
        boolean enemyLocal = false;
        boolean suppressed = false;
        float navX = 0f, navY = 0f;
        boolean hasNav = false;
        float bestD2 = Float.MAX_VALUE;

        if (Vars.state != null && Vars.state.teams != null) {
            float rangeW = 5f * Vars.tilesize;
            float rangeW2 = rangeW * rangeW;
            for (Teams.TeamData td : Vars.state.teams.active) {
                if (td == null || td.team == doraliaTeam || td.buildings == null) continue;
                for (Building eb : td.buildings) {
                    if (eb == null || !eb.isValid()) continue;
                    float d2 = curBuild.dst2(eb);
                    if (d2 > rangeW2) continue;
                    enemyLocal = true;
                    if (eb.block == resonanceTower && eb.efficiency > 0f) {
                        suppressed = true;
                    } else if (d2 < bestD2) {
                        bestD2 = d2;
                        navX = eb.x;
                        navY = eb.y;
                        hasNav = true;
                    }
                }
            }
        }

        // Compute dissipation probability on isolated 1x1 activated-doralia nodes
        float pDissipate = enemyLocal ? 0f : (crowdN >= CROWD_HI ? P_DISSIPATE_CROWD : (onOre ? P_DISSIPATE_ORE : P_DISSIPATE));
        if (isNode && hop == 0 && curBuild.block.size == 1 && pDissipate > 0f && Mathf.chance(pDissipate)) {
            setOreSynced(curTile, oreDoralia);
            setBlockSynced(curTile, Blocks.air, doraliaTeam);
            DoraliaFx.playEffect(DoraliaFx.crystalPulse, curBuild.x, curBuild.y, 1.1f, DoraliaFx.COLOR_DISSOLVE);
            return;
        }

        // Healing arc chains when crowded or sitting on Doralia ore without nearby enemies
        if (!enemyLocal && isNode && hop == 0 && (crowdN >= CROWD_HI || onOre)) {
            fireHealingArc(curBuild);
        }

        // Enemy core chemotaxis across all active teams
        boolean nearCore = false;
        if (Vars.state != null && Vars.state.teams != null) {
            float coreBestD2 = Float.MAX_VALUE;
            float coreX = 0f, coreY = 0f;
            boolean foundCore = false;
            for (Teams.TeamData td : Vars.state.teams.active) {
                if (td == null || td.team == doraliaTeam || td.cores == null) continue;
                for (CoreBlock.CoreBuild core : td.cores) {
                    if (core == null || !core.isValid()) continue;
                    float d2 = curBuild.dst2(core);
                    if (d2 < coreBestD2) {
                        coreBestD2 = d2;
                        coreX = core.x;
                        coreY = core.y;
                        foundCore = true;
                    }
                }
            }
            if (foundCore) {
                if (coreBestD2 <= 144f * Vars.tilesize * Vars.tilesize) {
                    nearCore = true;
                }
                if (!hasNav) {
                    navX = coreX;
                    navY = coreY;
                    hasNav = true;
                }
            }
        }

        // Local unit infection / assimilation within 5 tiles
        if (isNode || onOre) {
            infectNearbyUnits(curBuild);
        }

        // Compute diffusion chance
        float pDiff = suppressed ? P_DIFFUSION_SUPPRESSED : ((onOtherOre || nearCore) ? P_DIFFUSION_ORE : P_DIFFUSION);
        if (!Mathf.chance(pDiff)) {
            if (isNode && curBuild.health < curBuild.maxHealth) {
                curBuild.health = Math.min(curBuild.maxHealth, curBuild.health + 1f);
            }
            return;
        }

        // Choose perimeter candidate (chemotaxis-biased or random)
        int radius = (curBuild.block.size + 1) / 2;
        Tile target = pickSpreadTile(cx, cy, radius, hasNav ? Math.round(navX / Vars.tilesize) : -1, hasNav ? Math.round(navY / Vars.tilesize) : -1);
        if (target == null) {
            // Try long-range energy leap toward chemotaxis target
            if (isNode && hasNav && Mathf.chance(P_LEAP)) {
                tryLeap(curBuild, navX, navY, onOre);
            }
            return;
        }

        if (target.block() == Blocks.air) {
            Block flr = target.floor();
            if (flr == Blocks.empty || flr == Blocks.space
                || flr == Blocks.deepwater || flr == ChordaSea.deep || flr == Blocks.deepTaintedWater) {
                return;
            }
            boolean tgtOnOre = isDoraliaOre(target.overlay());
            if (!tgtOnOre && target.overlay() != Blocks.air && Mathf.chance(P_ORE_CORRUPT)) {
                setOreSynced(target, oreDoralia);
                tgtOnOre = true;
            }
            if (tgtOnOre && countNearbyNodes(target.x, target.y, 3, CROWD_ORE_CAP) >= CROWD_ORE_CAP) {
                return;
            }
            setBlockSynced(target, activatedDoralia, doraliaTeam);
            if (!isNode && !onOre && tgtOnOre && Mathf.chance(P_SEEP)) {
                setOreSynced(curTile, oreDoralia);
            }
            if (tgtOnOre && hop < MAX_HOP && target.build != null) {
                stepBuildingEcology(target.build, hop + 1);
            }
        } else if (target.build != null && target.build.team != doraliaTeam) {
            strikeBuilding(curBuild, target.build, onOre);
        } else if (!isNode && !onOre && isDoraliaOre(target.overlay()) && Mathf.chance(P_SEEP)) {
            setOreSynced(curTile, oreDoralia);
        }
    }

    public static float strikeDamage(float maxHealth, int size, boolean onOre) {
        return maxHealth * 0.10f + 500f * size * (onOre ? ORE_DMG_MULT : 1.0f);
    }

    /** Strikes or assimilates an enemy building. Never assimilates cores or resonance towers. */
    public static void strikeBuilding(Building attacker, Building target, boolean onOre) {
        if (attacker == null || target == null || !target.isValid()) return;
        ensureResolved();
        float damage = strikeDamage(target.maxHealth, attacker.block.size, onOre);
        if (target.health - damage <= 0f
            && target.block != resonanceTower
            && !(target instanceof CoreBlock.CoreBuild)) {
            target.changeTeam(doraliaTeam);
            target.health = target.maxHealth * Mathf.random(0.5f, 1.0f);
            DoraliaFx.playEffect(DoraliaFx.assimilationWave, target.x, target.y, target.block.size, DoraliaFx.COLOR_WAVE);
        } else {
            target.damage(doraliaTeam, damage);
        }
    }

    private static void infectNearbyUnits(Building source) {
        if (Groups.unit == null || assimStatus == null) return;
        float range2 = (5f * Vars.tilesize) * (5f * Vars.tilesize);
        tmpUnits.clear();
        for (Unit u : Groups.unit) {
            if (u == null || u.dead || u.health <= 0f) continue;
            if (u.team == doraliaTeam || u.isPlayer() || isImmuneToAssimilation(u)) continue;
            if (source.dst2(u) <= range2) {
                tmpUnits.add(u);
            }
        }
        for (Unit u : tmpUnits) {
            if (u.health <= u.maxHealth * 0.2f) {
                u.team(doraliaTeam);
                u.health = u.maxHealth * Mathf.random(0.2f, 1.0f);
                u.unapply(assimStatus);
                u.unapply(StatusEffects.corroded);
                DoraliaFx.playEffect(DoraliaFx.assimilationWave, u.x, u.y, 2.4f, DoraliaFx.COLOR_WAVE);
            } else {
                u.apply(assimStatus, 600f);
                u.apply(StatusEffects.corroded, 300f);
            }
        }
        tmpUnits.clear();
    }

    private static void fireHealingArc(Building start) {
        Building cur = start;
        Building prev = null;
        float range2 = ARC_RANGE_WORLD * ARC_RANGE_WORLD;
        Teams.TeamData data = doraliaTeam.data();
        if (data == null || data.buildings == null) return;

        for (int hop = 0; hop < ARC_MAX_HOPS; hop++) {
            Building best = null;
            float bestRatio = 1.0f;
            for (Building cand : data.buildings) {
                if (cand == null || !cand.isValid() || cand == cur || cand == prev || cand == start) continue;
                if (cand.maxHealth <= 0f || cur.dst2(cand) > range2) continue;
                float ratio = cand.health / cand.maxHealth;
                if (ratio < bestRatio) {
                    bestRatio = ratio;
                    best = cand;
                }
            }
            if (best == null) break;
            float heal = best.maxHealth * ARC_HEAL_PCT + ARC_HEAL_FLAT;
            best.health = Math.min(best.maxHealth, best.health + heal);
            DoraliaFx.recordBeam(cur.x, cur.y, best.x, best.y, DoraliaFx.COLOR_LIGHT);
            prev = cur;
            cur = best;
        }
    }

    private static void tryLeap(Building source, float navX, float navY, boolean onOre) {
        float dx = navX - source.x;
        float dy = navY - source.y;
        float len = Mathf.len(dx, dy);
        if (len <= 4f) return;
        float distTiles = Math.min(len / Vars.tilesize, Mathf.random(6, 9));
        int tx = Math.round(source.x / Vars.tilesize + (dx / len) * distTiles + Mathf.random(-1, 1));
        int ty = Math.round(source.y / Vars.tilesize + (dy / len) * distTiles + Mathf.random(-1, 1));
        if (tx < 0 || ty < 0 || tx >= Vars.world.width() || ty >= Vars.world.height()) return;
        Tile t = Vars.world.tile(tx, ty);
        if (t == null) return;

        DoraliaFx.recordBeam(source.x, source.y, t.worldx(), t.worldy(), DoraliaFx.COLOR_LEAP);
        if (t.block() == Blocks.air) {
            Block flr = t.floor();
            if (flr != Blocks.empty && flr != Blocks.space && flr != Blocks.deepwater && flr != ChordaSea.deep && flr != Blocks.deepTaintedWater) {
                setBlockSynced(t, activatedDoralia, doraliaTeam);
            }
        } else if (t.build != null && t.build.team != doraliaTeam) {
            strikeBuilding(source, t.build, onOre);
        }
    }

    private static Tile pickSpreadTile(int cx, int cy, int radius, int navTx, int navTy) {
        if (navTx >= 0 && Mathf.chance(P_CHEMOTAXIS)) {
            int dx = navTx - cx;
            int dy = navTy - cy;
            int tx = cx + Mathf.clamp(dx, -radius, radius);
            int ty = cy + Mathf.clamp(dy, -radius, radius);
            if (tx != cx || ty != cy) {
                Tile t = Vars.world.tile(tx, ty);
                if (t != null && (t.block() == Blocks.air || (t.build != null && t.build.team != doraliaTeam))) {
                    return t;
                }
            }
        }

        for (int tries = 0; tries < 6; tries++) {
            int ox = Mathf.random(-radius, radius);
            int oy = Mathf.random(-radius, radius);
            if (Math.abs(ox) != radius && Math.abs(oy) != radius) continue;
            int tx = cx + ox;
            int ty = cy + oy;
            if (tx < 0 || ty < 0 || tx >= Vars.world.width() || ty >= Vars.world.height()) continue;
            Tile t = Vars.world.tile(tx, ty);
            if (t != null && (t.block() == Blocks.air || (t.build != null && t.build.team != doraliaTeam))) {
                return t;
            }
        }
        return null;
    }

    private static int countNearbyNodes(int cx, int cy, int radius, int limit) {
        int count = 0;
        for (int x = cx - radius; x <= cx + radius; x++) {
            for (int y = cy - radius; y <= cy + radius; y++) {
                Tile t = Vars.world.tile(x, y);
                if (t != null && t.build != null && t.build.team == doraliaTeam && t.build.block == activatedDoralia) {
                    count++;
                    if (count >= limit) return count;
                }
            }
        }
        return count;
    }
}
