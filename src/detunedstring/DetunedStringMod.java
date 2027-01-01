package detunedstring;

import arc.Events;
import arc.util.Log;
import detunedstring.ai.DetunedMissileAI;
import detunedstring.ai.McvDeployCommand;
import detunedstring.content.DetunedBlockOrder;
import detunedstring.content.DetunedPlanets;
import detunedstring.content.DetunedSectors;
import detunedstring.content.DetunedTechTree;
import detunedstring.core.VanillaPatchLoader;
import detunedstring.entities.abilities.DoraliaDissolveAbility;
import detunedstring.entities.abilities.DiveAbility;
import detunedstring.entities.abilities.MissileFuseAbility;
import detunedstring.entities.bullet.DetunedBulletType;
import detunedstring.entities.bullet.DetunedExplosionBulletType;
import detunedstring.entities.bullet.DetunedSpawnBulletType;
import detunedstring.entities.units.DetunedMcvUnit;
import detunedstring.graphics.InterplanetaryWarpFx;
import detunedstring.graphics.SubmergedHull;
import detunedstring.graphics.WaterRenderer;
import detunedstring.input.McvDeployPlacement;
import detunedstring.type.DetunedMcvUnitType;
import detunedstring.type.DetunedWeapon;
import detunedstring.type.SonarWeapon;
import detunedstring.type.StealthAircraftType;
import detunedstring.type.SubmarineUnitType;
import detunedstring.world.blocks.defense.PeregrineTurretBlock;
import detunedstring.world.blocks.entangle.EntangleAnchorBlock;
import detunedstring.world.blocks.entangle.EntangleNetwork;
import detunedstring.world.blocks.entangle.EntangleVaultBlock;
import detunedstring.world.blocks.entangle.OperatorSynthesizerBlock;
import detunedstring.world.campaign.CampaignStorySystem;
import detunedstring.world.command.BuildingCommandSystem;
import detunedstring.world.doralia.DoraliaSystem;
import detunedstring.world.blocks.heat.DetunedHeatReleaserBlock;
import detunedstring.world.heat.OverheatSystem;
import detunedstring.world.mcv.McvSystem;
import detunedstring.world.radar.AirRadar;
import detunedstring.world.radar.RadarStats;
import detunedstring.world.water.WaterSurface;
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
            DetunedBlockOrder.apply();
            AirRadar.load();
            BuildingCommandSystem.applyCommandable();
            DetunedTechTree.attach();
        });
        Events.on(EventType.ClientLoadEvent.class, e -> {
            if (!Vars.headless) {
                RadarStats.install();
                SubmergedHull.load();
            }
        });
        EntangleNetwork.registerEvents();
        McvSystem.registerEvents();
        DoraliaSystem.registerEvents();
        CampaignStorySystem.registerEvents();
        InterplanetaryWarpFx.registerEvents();
        WaterSurface.registerEvents();
        if (!Vars.headless) new WaterRenderer(SubmarineUnitType::belowSurface,
            (u, viewer) -> u.type instanceof StealthAircraftType air && air.concealed(u, viewer));
        OverheatSystem.registerEvents();
        McvDeployPlacement.registerEvents();
        BuildingCommandSystem.registerEvents();
    }

    @Override
    public void loadContent() {
        registerCustomClasses();
        McvDeployCommand.load();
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
        ClassMap.classes.put("DetunedHeatReleaser", DetunedHeatReleaserBlock.class);
        ClassMap.classes.put("DetunedPeregrineTurret", PeregrineTurretBlock.class);
        ClassMap.classes.put("DoraliaDissolveAbility", DoraliaDissolveAbility.class);
        ClassMap.classes.put("MissileFuseAbility", MissileFuseAbility.class);
        ClassMap.classes.put("DetunedMissileAI", DetunedMissileAI.class);
        ClassMap.classes.put("DetunedBulletType", DetunedBulletType.class);
        ClassMap.classes.put("DetunedExplosionBulletType", DetunedExplosionBulletType.class);
        ClassMap.classes.put("DetunedSpawnBulletType", DetunedSpawnBulletType.class);
        ClassMap.classes.put("DetunedWeapon", DetunedWeapon.class);
    }

    @Override
    public void init() {
        Log.info("[@] Detuned String Mod initialized.", MOD_NAME);
    }
}
