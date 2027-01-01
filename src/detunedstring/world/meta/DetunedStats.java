package detunedstring.world.meta;

import mindustry.world.meta.Stat;
import mindustry.world.meta.StatCat;

/**
 * Custom database Stat definitions for Detuned String mechanics.
 */
public final class DetunedStats {
    public static final Stat crushSize = new Stat("detuned-string-crush-size", StatCat.general);
    public static final Stat targetPriority = new Stat("detuned-string-target-priority", StatCat.general);
    public static final Stat fogVision = new Stat("detuned-string-fog-vision", StatCat.general);

    public static final Stat deployCore = new Stat("detuned-string-deploy-core", StatCat.function);
    public static final Stat deployTime = new Stat("detuned-string-deploy-time", StatCat.function);
    public static final Stat coreUnitCap = new Stat("detuned-string-core-unit-cap", StatCat.function);
    public static final Stat mobileCargo = new Stat("detuned-string-mobile-cargo", StatCat.items);

    public static final Stat powChallenge = new Stat("detuned-string-pow-challenge", StatCat.crafting);
    public static final Stat warpCost = new Stat("detuned-string-warp-cost", StatCat.function);
    public static final Stat heatMode = new Stat("detuned-string-heat-mode", StatCat.crafting);
    public static final Stat mantleDrillTime = new Stat("detuned-string-mantle-drill-time", StatCat.crafting);
    public static final Stat liquidTransfer = new Stat("detuned-string-liquid-transfer", StatCat.liquids);
    public static final Stat meltdownHeat = new Stat("detuned-string-meltdown-heat", StatCat.crafting);
    public static final Stat logicPorts = new Stat("detuned-string-logic-ports", StatCat.function);
    public static final Stat interceptTargets = new Stat("detuned-string-intercept-targets", StatCat.function);

    public static final StatCat radar = new StatCat("detuned-string-radar");
    public static final Stat radarStrength = new Stat("detuned-string-radar-strength", radar);
    public static final Stat targetRange = new Stat("detuned-string-target-range", radar);
    public static final Stat detectionRange = new Stat("detuned-string-detection-range", radar);

    private DetunedStats() {}
}
