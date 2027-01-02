package detunedstring;

import arc.Events;
import arc.util.Log;
import detunedstring.ai.DetunedMissileAI;
import detunedstring.ai.McvDeployCommand;
import detunedstring.content.DetunedBlockOrder;
import detunedstring.content.DetunedPlanets;
import detunedstring.content.DetunedSectors;
import detunedstring.content.DetunedTechTree;
import detunedstring.content.Embrittlement;
import detunedstring.content.UnsurveyedOre;
import detunedstring.core.VanillaPatchLoader;
import detunedstring.entities.abilities.DoraliaDissolveAbility;
import detunedstring.entities.abilities.DiveAbility;
import detunedstring.entities.abilities.MissileFuseAbility;
import detunedstring.entities.bullet.DetunedBulletType;
import detunedstring.entities.bullet.DetunedExplosionBulletType;
import detunedstring.entities.bullet.DetunedSpawnBulletType;
import detunedstring.entities.units.DetunedMcvUnit;
import detunedstring.graphics.InterplanetaryWarpFx;
import detunedstring.graphics.MeltdownFx;
import detunedstring.graphics.ParadoxLens;
import detunedstring.graphics.SubmergedHull;
import detunedstring.graphics.WaterRenderer;
import detunedstring.input.McvDeployPlacement;
import detunedstring.type.DetunedMcvUnitType;
import detunedstring.type.DetunedWeapon;
import detunedstring.type.LimitedTraverseWeapon;
import detunedstring.type.SonarWeapon;
import detunedstring.type.StealthAircraftType;
import detunedstring.type.SubmarineUnitType;
import detunedstring.type.WarpDamageStatus;
import detunedstring.ui.ChordaClock;
import detunedstring.ui.FleetDialog;
import detunedstring.ui.MarineQuotaRow;
import detunedstring.world.blocks.defense.PeregrineTurretBlock;
import detunedstring.world.blocks.entangle.EntangleAnchorBlock;
import detunedstring.world.blocks.entangle.EntangleNetwork;
import detunedstring.world.blocks.entangle.EntangleVaultBlock;
import detunedstring.world.blocks.entangle.OperatorSynthesizerBlock;
import detunedstring.world.blocks.heat.MantleDrill;
import detunedstring.world.blocks.liquid.LiquidSplitter;
import detunedstring.world.blocks.liquid.LiquidUnloader;
import detunedstring.world.blocks.storage.MarineCoreBlock;
import detunedstring.world.campaign.CampaignStorySystem;
import detunedstring.world.campaign.FleetVoyages;
import detunedstring.world.campaign.SkyRingMission;
import detunedstring.world.command.BuildingCommandSystem;
import detunedstring.world.doralia.DoraliaSystem;
import detunedstring.world.blocks.heat.DetunedHeatReleaserBlock;
import detunedstring.world.blocks.heat.DetunedHeatExchanger;
import detunedstring.world.blocks.heat.GeothermalCollector;
import detunedstring.world.heat.HeatProduction;
import detunedstring.world.heat.OverheatSystem;
import detunedstring.world.mcv.McvSystem;
import detunedstring.world.planet.SkyRingLayout;
import detunedstring.world.planet.TidalEphemeris;
import detunedstring.world.radar.AirRadar;
import detunedstring.world.radar.RadarStats;
import detunedstring.world.water.OceanCurrents;
import detunedstring.world.water.WaterSurface;
import detunedstring.graphics.CurrentOverlay;
import detunedstring.graphics.g3d.ChordaSkyProvider;
import detunedstring.world.blocks.power.CurrentGenerator;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.mod.ClassMap;
import mindustry.mod.Mod;

public class DetunedStringMod extends Mod {
    public static final String MOD_NAME = "detuned-string";

    public static String name(String suffix) {
        return MOD_NAME + "-" + suffix;
    }

    public DetunedStringMod() {
        Log.info("[@] Constructing Detuned String Mod.", MOD_NAME);

        Events.on(EventType.ContentInitEvent.class, e -> {
            VanillaPatchLoader.applyBundledPatches();
            HeatProduction.install();
            OverheatSystem.installStats();
            Embrittlement.install();
            AirRadar.load();
            BuildingCommandSystem.applyCommandable();
            DetunedTechTree.attach();
        });
        Events.on(EventType.ClientLoadEvent.class, e -> {
            if (!Vars.headless) {
                RadarStats.install();
                SubmergedHull.load();
                ParadoxLens.install();
                ChordaSkyProvider.register();
            }
            if (!Vars.headless && Vars.ui != null && Vars.ui.hudfrag != null) {
                McvDeployCommand.loadIcons();
                FleetDialog.install();
                MarineQuotaRow.install();
                ChordaClock.install();
                DetunedBlockOrder.install(Vars.ui.hudfrag.blockfrag);
            }
        });
        EntangleNetwork.registerEvents();
        detunedstring.world.blocks.payloads.WarpGateBlock.registerEvents();
        McvSystem.registerEvents();
        DoraliaSystem.registerEvents();
        TidalEphemeris.registerEvents();
        CampaignStorySystem.registerEvents();
        SkyRingMission.registerEvents();
        InterplanetaryWarpFx.registerEvents();
        WaterSurface.registerEvents();
        OceanCurrents.registerEvents();
        FleetVoyages.registerEvents();
        if (!Vars.headless) CurrentOverlay.install(new WaterRenderer(SubmarineUnitType::belowSurface,
            (u, viewer) -> u.type instanceof StealthAircraftType air && air.concealed(u, viewer),
            SkyRingLayout::lighting));
        OverheatSystem.registerEvents();
        McvDeployPlacement.registerEvents();
        BuildingCommandSystem.registerEvents();
    }

    @Override
    public void loadContent() {
        registerCustomClasses();
        new WarpDamageStatus();
        // Call.effect uses numeric IDs. Touch the same effect families on client and
        // server at content load, independently of which building first runs or draws.
        detunedstring.graphics.EntangleFx.load();
        detunedstring.graphics.McvFx.load();
        detunedstring.graphics.DoraliaFx.load();
        detunedstring.graphics.WarpPortal.load();
        MeltdownFx.load();
        McvDeployCommand.load();
        new UnsurveyedOre();
        DetunedPlanets.load();
        DetunedSectors.load();
        Log.info("[@] Registered native Java content classes and unit commands.", MOD_NAME);
    }

    public static void registerCustomClasses() {
        DetunedMcvUnit.registerEntity();
        SubmarineUnitType.register();
        StealthAircraftType.register();
        ClassMap.classes.put("DetunedSubmarine", SubmarineUnitType.class);
        ClassMap.classes.put("DetunedDiveAbility", DiveAbility.class);
        ClassMap.classes.put("DetunedSonarWeapon", SonarWeapon.class);
        ClassMap.classes.put("DetunedStealthAircraft", StealthAircraftType.class);
        ClassMap.classes.put("DetunedMcvUnit", DetunedMcvUnitType.class);
        ClassMap.classes.put("DetunedEntangleAnchor", EntangleAnchorBlock.class);
        ClassMap.classes.put("DetunedEntangleVault", EntangleVaultBlock.class);
        ClassMap.classes.put("DetunedOperatorSynthesizer", OperatorSynthesizerBlock.class);
        ClassMap.classes.put("DetunedMarineCore", MarineCoreBlock.class);
        ClassMap.classes.put("DetunedCurrentGenerator", CurrentGenerator.class);
        ClassMap.classes.put("DetunedMantleDrill", MantleDrill.class);
        ClassMap.classes.put("DetunedLiquidUnloader", LiquidUnloader.class);
        ClassMap.classes.put("DetunedLiquidSplitter", LiquidSplitter.class);
        ClassMap.classes.put("DetunedHeatReleaser", DetunedHeatReleaserBlock.class);
        ClassMap.classes.put("DetunedHeatExchanger", DetunedHeatExchanger.class);
        ClassMap.classes.put("DetunedGeothermalCollector", GeothermalCollector.class);
        ClassMap.classes.put("DetunedWarpGate", detunedstring.world.blocks.payloads.WarpGateBlock.class);
        ClassMap.classes.put("DetunedPeregrineTurret", PeregrineTurretBlock.class);
        ClassMap.classes.put("DoraliaDissolveAbility", DoraliaDissolveAbility.class);
        ClassMap.classes.put("MissileFuseAbility", MissileFuseAbility.class);
        ClassMap.classes.put("DetunedMissileAI", DetunedMissileAI.class);
        ClassMap.classes.put("DetunedBulletType", DetunedBulletType.class);
        ClassMap.classes.put("DetunedExplosionBulletType", DetunedExplosionBulletType.class);
        ClassMap.classes.put("DetunedSpawnBulletType", DetunedSpawnBulletType.class);
        ClassMap.classes.put("DetunedWeapon", DetunedWeapon.class);
        ClassMap.classes.put("DetunedLimitedTraverseWeapon", LimitedTraverseWeapon.class);
    }

    @Override
    public void init() {
        Log.info("[@] Detuned String Mod initialized.", MOD_NAME);
    }
}
