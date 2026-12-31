package detunedstring.world.doralia;

import arc.math.Mathf;
import detunedstring.entities.abilities.DoraliaDissolveAbility;
import detunedstring.graphics.DoraliaFx;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.game.Teams;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.world.Block;
import mindustry.world.Tile;

/**
 * Native Java implementation of Doralia ore depletion, crystal-miner hover dissolve,
 * and background ore regrowth (replacing doralia-mining-wp.mlog).
 */
public final class DoraliaMiningSystem {
    public static final float MINING_INTERVAL = 30f; // 0.5s
    public static final float RECOVER_SECONDS = 180f;
    public static final float SETTLE_SPEED = 0.25f;
    public static final float DISSOLVE_RANGE_WORLD = 5f * Vars.tilesize;

    private static float mineTimer = 0f;
    private static float regrowCredit = 0f;

    private DoraliaMiningSystem() {}

    public static void clearAll() {
        mineTimer = 0f;
        regrowCredit = 0f;
    }

    public static void stepMining(float delta) {
        if (!DoraliaSystem.isReady()) return;

        mineTimer += delta;
        if (mineTimer >= MINING_INTERVAL) {
            mineTimer -= MINING_INTERVAL;
            stepMiners(false);
        }
        stepOreRegrowth(delta);
    }

    /**
     * Updates all non-doraliaTeam crystal miners (lilium, nelumbo, lycoris):
     * - Mining depletion (1/16 chance per 0.5s, guaranteed when forceRoll=true)
     * - Hover dissolve of nearby activated-doralia (2-observation dwell, 1/8 chance, guaranteed when forceRoll=true)
     */
    public static void stepMiners(boolean forceRoll) {
        DoraliaSystem.ensureResolved();
        if (Groups.unit == null) return;

        for (Unit u : Groups.unit) {
            if (u == null || u.dead || u.health <= 0f) continue;
            if (u.team == DoraliaSystem.doraliaTeam) continue;

            // Mining depletion (applies to any non-doraliaTeam unit mining Doralia ore)
            if (u.mining() && u.mineTile() != null) {
                Tile mt = u.mineTile();
                if (mt.block() == Blocks.air && DoraliaSystem.isDoraliaOre(mt.overlay())) {
                    if (forceRoll || Mathf.chance(1f / 16f)) {
                        DoraliaSystem.setOreSynced(mt, DoraliaSystem.degradeOre(mt.overlay()));
                    }
                }
            }

            // Hover dissolve (applies to units carrying DoraliaDissolveAbility)
            DoraliaDissolveAbility dissolve = DoraliaSystem.findDissolveAbility(u);
            if (DoraliaSystem.liliumDwellStatus != null && dissolve != null) {
                if (u.vel.len() <= dissolve.settleSpeed) {
                    Building crystal = findNearestCrystal(u.x, u.y, dissolve.range);
                    if (crystal != null) {
                        boolean wasDwelling = u.hasEffect(DoraliaSystem.liliumDwellStatus);
                        u.apply(DoraliaSystem.liliumDwellStatus, 54f);
                        if (wasDwelling && (forceRoll || Mathf.chance(1f / 8f))) {
                            Tile ct = crystal.tile;
                            DoraliaSystem.setOreSynced(ct, DoraliaSystem.oreDoralia);
                            DoraliaSystem.setBlockSynced(ct, Blocks.air, Team.derelict);
                            DoraliaFx.playEffect(DoraliaFx.crystalPulse, crystal.x, crystal.y, 1.1f, DoraliaFx.COLOR_DISSOLVE);
                        }
                    } else {
                        u.unapply(DoraliaSystem.liliumDwellStatus);
                    }
                } else {
                    u.unapply(DoraliaSystem.liliumDwellStatus);
                }
            }
        }
    }

    public static void stepOreRegrowth(float delta) {
        if (Vars.world == null || Vars.world.tiles == null) return;
        int w = Vars.world.width();
        int h = Vars.world.height();
        if (w <= 0 || h <= 0) return;

        float samplesPerTick = (w * (float) h) / (RECOVER_SECONDS * 60f);
        regrowCredit = Math.min(4096f, regrowCredit + samplesPerTick * delta);

        int probes = 0;
        while (regrowCredit >= 1f && probes < 64) {
            regrowCredit -= 1f;
            probes++;
            Tile t = Vars.world.tile(Mathf.random(w - 1), Mathf.random(h - 1));
            tryRegrowTile(t);
        }
    }

    /**
     * Upgrades a depleted Doralia ore tile by 1 grade unless covered or actively being mined.
     */
    public static boolean tryRegrowTile(Tile tile) {
        DoraliaSystem.ensureResolved();
        if (tile == null || tile.block() != Blocks.air) return false;
        Block ov = tile.overlay();
        if (ov != DoraliaSystem.oreNormal && ov != DoraliaSystem.orePoor && ov != DoraliaSystem.oreTrace) {
            return false;
        }
        if (Groups.unit != null) {
            for (Unit u : Groups.unit) {
                if (u != null && !u.dead && u.mineTile() == tile) {
                    return false;
                }
            }
        }
        Block higher = DoraliaSystem.upgradeOre(ov);
        if (higher != ov) {
            DoraliaSystem.setOreSynced(tile, higher);
            return true;
        }
        return false;
    }

    private static Building findNearestCrystal(float x, float y, float maxRange) {
        Teams.TeamData data = DoraliaSystem.doraliaTeam.data();
        if (data == null || data.buildings == null) return null;
        float bestD2 = maxRange * maxRange + 0.01f;
        Building best = null;
        for (Building b : data.buildings) {
            if (b == null || !b.isValid() || b.block != DoraliaSystem.activatedDoralia) continue;
            float d2 = Mathf.dst2(x, y, b.x, b.y);
            if (d2 <= bestD2) {
                bestD2 = d2;
                best = b;
            }
        }
        return best;
    }
}
