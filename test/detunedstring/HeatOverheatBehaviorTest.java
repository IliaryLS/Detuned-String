package detunedstring;

import arc.struct.StringMap;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.Weathers;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.io.SaveIO;
import mindustry.logic.LAccess;
import mindustry.logic.LReadable;
import mindustry.logic.LVar;
import mindustry.logic.LWritable;
import mindustry.mod.Mods;
import mindustry.type.Liquid;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.Attributes;
import mindustry.world.blocks.heat.HeatBlock;
import mindustry.world.blocks.power.ConsumeGenerator;
import mindustry.world.blocks.power.ThermalGenerator;
import mindustry.world.blocks.power.VariableReactor;
import mindustry.world.blocks.production.AttributeCrafter;
import mindustry.world.blocks.production.HeatCrafter;
import mindustry.world.blocks.production.HeatCrafter.HeatCrafterBuild;
import mindustry.world.meta.Attribute;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.lang.reflect.Method;

/**
 * Headless Mindustry v160.8 behavioral test suite for OverheatSystem
 * and logic-configurable DetunedHeatReleaserBlock (infinite-heat-releaser).
 */
public class HeatOverheatBehaviorTest {
    private static Block releaserBlock;
    private static Block exchangerBlock;
    private static Block infiniteExchangerBlock;
    private static Block stirlingBlock;
    private static Block conductorBlock;
    private static Liquid steamWater;

    private static Method stepMethod;
    private static Method clearAllMethod;
    private static Method computeFullMethod;
    private static Method meltdownHeatMethod;
    private static Method isOverheatedMethod;
    private static Method getOverheatRatioMethod;

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: HeatOverheatBehaviorTest <path-to-DetunedString.jar>");
        }
        Mods.LoadedMod loaded = HeadlessTestEnv.bootstrap(new File(args[0]), "headless-heat-test-data");
        releaserBlock = Vars.content.block("detuned-string-infinite-heat-releaser");
        exchangerBlock = Vars.content.block("detuned-string-heat-exchanger");
        infiniteExchangerBlock = Vars.content.block("detuned-string-infinite-heat-exchanger");
        stirlingBlock = Vars.content.block("detuned-string-stirling-generator");
        conductorBlock = Vars.content.block("detuned-string-phonon-transmitter");
        steamWater = Vars.content.liquid("detuned-string-steam-water");

        assertTrue(releaserBlock != null, "infinite-heat-releaser missing");
        assertTrue(exchangerBlock instanceof HeatCrafter, "heat-exchanger must be HeatCrafter");
        assertTrue(infiniteExchangerBlock instanceof HeatCrafter, "infinite-heat-exchanger must be HeatCrafter");
        assertTrue(stirlingBlock instanceof VariableReactor, "stirling-generator must be VariableReactor");
        assertTrue(steamWater != null, "steam-water missing");

        Class<?> overheatClass = loaded.loader.loadClass("detunedstring.world.heat.OverheatSystem");
        stepMethod = overheatClass.getMethod("step");
        clearAllMethod = overheatClass.getMethod("clearAll");
        computeFullMethod = overheatClass.getMethod("computeFullEfficiencyHeat", Building.class);
        meltdownHeatMethod = overheatClass.getMethod("meltdownHeat", Block.class);
        isOverheatedMethod = overheatClass.getMethod("isOverheated", Building.class);
        getOverheatRatioMethod = overheatClass.getMethod("getOverheatRatio", Building.class);

        testSteamTurbineGenerator();
        testExchanger(exchangerBlock, 8f, 32f);
        testExchanger(infiniteExchangerBlock, 10f, 400f);
        testExchangerLimits(exchangerBlock, 32f);
        testExchangerLimits(infiniteExchangerBlock, 400f);
        testCappedConsumer(stirlingBlock, 4f, 1f);
        testCappedConsumer(Blocks.fluxReactor, 150f, 1f);
        testCappedConsumer(Vars.content.block("detuned-string-doralian-melter"), 44.8f, 3.2f);
        testCappedConsumer(Blocks.carbideCrucible, 40f, 1f);
        testCappedConsumer(Blocks.surgeCrucible, 40f, 1f);
        testCappedConsumer(Blocks.cyanogenSynthesizer, 20f, 1f);
        testCappedConsumer(Blocks.phaseSynthesizer, 32f, 1f);
        testCappedConsumer(Blocks.atmosphericConcentrator, 24f, 1f);
        testCappedConsumer(Vars.content.block("detuned-string-annealing"), 20f, 4f);
        testCappedConsumer(Vars.content.block("detuned-string-meridian"), 28.8f, 2.4f);
        testCappedConsumer(Vars.content.block("detuned-string-sundial"), 105f, 3f);
        testCappedConsumer(Blocks.afflict, 20f, 1f);
        testCappedConsumer(Blocks.malign, 144f, 1f);
        testIndependentThreshold();
        testNonConsumers();
        testReleaserAutoModeMatchesConsumers();
        testReleaserLogicOverrideAndPersistence();
        testVanillaWeatherAttributes();
        testOverlappingRainAndSnow();
        testGeothermalSource();
        testMantleDrilling();
        testGeothermalCrafter(Vars.content.block("detuned-string-mantle-drill"), steamWater, Liquids.slag);
        testGeothermalCrafter(Blocks.siliconCrucible, null, null);
        testProductionFloor();
        testMeltdownWeather(false);
        testMeltdownWeather(true);
        testMeltdownReload();

        System.out.println("ALL 32 HEAT & OVERHEAT BEHAVIORAL TESTS PASSED!");
    }

    private static void testSteamTurbineGenerator() throws Exception {
        resetWorld();
        var original = (ConsumeGenerator)Blocks.steamGenerator;
        var turbine = (ConsumeGenerator)Vars.content.block("detuned-string-steam-turbine-generator");
        assertTrue(turbine != null && turbine != original && turbine.size == 2 && !turbine.alwaysUnlocked
            && turbine.techNode != null && turbine.techNode.parent.content == exchangerBlock
            && turbine.techNode.requirements.length > 0, "Missing independent research after the heat exchanger");
        assertTrue(Vars.content.block("steam-generator") == original && original.techNode.content == original
            && original.consumesLiquid(Liquids.water) && original.consumesItem(Items.coal)
            && !original.consumesLiquid(steamWater), "Original steam generator recipe changed");
        Building old = place(original, 7, 12, Team.sharded, 0);
        old.items.add(Items.coal, 1);
        old.liquids.add(Liquids.water, 1f);
        old.update();
        assertNear(old.getPowerProduction(), 5.5f, .001f, "Original turbine cannot run on coal and water");
        assertTrue(turbine.consumers.length == 1 && turbine.consumesLiquid(steamWater)
            && !turbine.consumesLiquid(Liquids.water) && !turbine.consumesItem(Items.coal),
            "Expected only critical steam in the turbine recipe");
        Building gen = place(turbine, 12, 12, Team.sharded, 0);
        assertTrue(!gen.acceptLiquid(gen, Liquids.water) && gen.acceptLiquid(gen, steamWater)
            && !gen.acceptItem(gen, Items.coal), "Turbine input filters did not refresh");
        gen.liquids.add(Liquids.water, 1f);
        if (gen.items != null) gen.items.add(Items.coal, 1);
        gen.update();
        assertNear(gen.getPowerProduction(), 0f, .001f, "Legacy water and coal should not generate power");
        gen.liquids.clear();
        if (gen.items != null) gen.items.clear();
        gen.liquids.add(steamWater, 7f);
        float power = 0f;
        for (int i = 0; i < 60; i++) {
            gen.update();
            power += gen.getPowerProduction();
        }
        assertNear(gen.liquids.get(steamWater), 1f, .001f, "Expected 6 critical steam per second");
        assertNear(power, 330f, .01f, "Expected 330 power per second without fuel");
        gen.liquids.clear();
        gen.update();
        assertNear(gen.getPowerProduction(), 0f, .001f, "Generator kept running without steam");
        System.out.println("[PASS] Vanilla generator unchanged, steam turbine converts 6 steam to 330 power per second");
    }

    private static void resetWorld() throws Exception {
        clearAllMethod.invoke(null);
        HeadlessTestEnv.resetWorld(32, 32);
    }

    private static Building place(Block block, int x, int y, Team team, int rotation) {
        Tile tile = Vars.world.tile(x, y);
        tile.setBlock(block, team, rotation);
        return tile.build;
    }

    private static float computeRated(Building b) throws Exception {
        return (float) computeFullMethod.invoke(null, b);
    }

    private static HeatCrafterBuild heated(Block block, float heat) throws Exception {
        resetWorld();
        var ex = (HeatCrafterBuild) place(block, 10, 10, Team.sharded, 0);
        // Feed the actual heat network. Each 1x1 source supplies up to 400 heat.
        for (int i = 0; heat > 0f; i++) {
            assertTrue(i < 4, "Fixture supports up to four heat sources");
            var source = place(releaserBlock, i < 2 ? 9 : 12, 10 + i % 2, Team.sharded, i < 2 ? 0 : 2);
            float amount = Math.min(heat, 400f);
            source.control(LAccess.config, amount, 0, 0, 0);
            source.liquids.set(steamWater, source.block.liquidCapacity);
            source.update();
            assertNear(((HeatBlock) source).heat(), amount, 0.001f, "Source output");
            // Keep the source full so no steam can leave the measured tank.
            source.liquids.set(steamWater, source.block.liquidCapacity);
            heat -= amount;
        }
        ex.liquids.clear();
        return ex;
    }

    private static void exchange(HeatCrafterBuild ex, float water, float steam, float expected) {
        ex.liquids.set(Liquids.water, water);
        ex.liquids.set(steamWater, steam);
        ex.update();
        String at = ex.block.name + " at heat " + ex.heat;
        assertNear(ex.liquids.get(Liquids.water), water - expected, 0.0002f, "Water consumed by " + at);
        assertNear(ex.liquids.get(steamWater), steam + expected, 0.0002f, "Steam produced by " + at);
    }

    private static void testExchanger(Block block, float requirement, float threshold) throws Exception {
        for (float heat : new float[]{0f, requirement, threshold - 0.25f, threshold, threshold + 0.25f,
                                      threshold * 2f, threshold * 4f}) {
            var ex = heated(block, heat);
            float hp = ex.health;
            boolean over = heat > threshold;
            float effective = over ? threshold * (1f + (float) Math.log(heat / threshold)) : heat;
            assertNear((float) meltdownHeatMethod.invoke(null, block), threshold, 0f, "Exchanger meltdown heat");
            assertNear(computeRated(ex), threshold, 0f, "Automatic target must be the melt threshold");
            exchange(ex, block.liquidCapacity, 0f, effective / 20f);
            assertNear((float) ex.sense(LAccess.heat), heat, 0.0001f, "Mlog must report raw heat");
            assertNear(ex.efficiencyScale(), effective / requirement, 0.0001f, "Uncapped heat curve");
            assertTrue((boolean) isOverheatedMethod.invoke(null, ex) == over, "Strict threshold at " + heat);
            assertNear((float) getOverheatRatioMethod.invoke(null, ex), Math.max(0f, heat / threshold - 1f),
                0.0001f, "Raw heat excess at " + heat);
            assertTrue(over ? ex.health < hp : ex.health == hp, "Incorrect damage at " + heat);

            float after = ex.health;
            stepMethod.invoke(null);
            assertNear(ex.health, after, 0f, "Global step must not repeat melt damage");
            assertNear(ex.timeScale(), 1f, 0f, "Global step must not slow the exchanger");
            assertNear(ex.efficiency, effective / requirement, 0.0001f, "No double penalty");
        }
        System.out.println("[PASS] " + block.name + " linear and logarithmic steam output, raw heat and threshold damage");
    }

    private static void testExchangerLimits(Block block, float threshold) throws Exception {
        var ex = heated(block, threshold * 2f);
        float hp = ex.health;
        for (int i = 0; i < 60; i++) ex.update();
        assertNear(hp - ex.health, Math.max(4f, ex.maxHealth * 0.03f), 0.003f,
            "Dry exchanger must take one second of continuous damage");
        assertNear(ex.liquids.get(steamWater), 0f, 0f, "Dry exchanger produced steam");
        exchange(ex, 0.25f, 0f, 0.25f);
        exchange(ex, block.liquidCapacity, block.liquidCapacity - 0.25f, 0.25f);
        hp = ex.health;
        exchange(ex, block.liquidCapacity, block.liquidCapacity, 0f);
        assertTrue(ex.health < hp, "A blocked outlet must not prevent overheating");

        for (var source : ex.proximity) {
            source.control(LAccess.config, 0, 0, 0, 0);
            source.update();
        }
        hp = ex.health;
        exchange(ex, block.liquidCapacity, 0f, 0f);
        assertNear(ex.heat, 0f, 0f, "Removed heat source left residual heat");
        assertNear(ex.health, hp, 0f, "Damage continued after cooling");
        assertTrue(!(boolean) isOverheatedMethod.invoke(null, ex), "Stale overheat on cooldown");
        System.out.println("[PASS] " + block.name + " dry damage, water and steam conservation, immediate cooldown");
    }

    private static void testVanillaWeatherAttributes() {
        assertNear(Weathers.rain.attrs.get(Attribute.heat), -0.25f, 0f, "Rain heat");
        assertNear(Weathers.snow.attrs.get(Attribute.heat), -0.5f, 0f, "Snow heat");
        assertNear(Weathers.sandstorm.attrs.get(Attribute.heat), 0.25f, 0f, "Sandstorm heat");
        assertNear(Weathers.rain.attrs.get(Attribute.light), -0.2f, 0f, "Rain light");
        assertNear(Weathers.rain.attrs.get(Attribute.water), 0.2f, 0f, "Rain water");
        assertNear(Weathers.snow.attrs.get(Attribute.light), -0.15f, 0f, "Snow light");
        assertNear(Weathers.sandstorm.attrs.get(Attribute.light), -0.1f, 0f, "Sandstorm light");
        assertNear(Weathers.sandstorm.attrs.get(Attribute.water), -0.1f, 0f, "Sandstorm water");
        for (var other : new mindustry.type.Weather[]{Weathers.sporestorm, Weathers.fog, Weathers.suspendParticles}) {
            assertNear(other.attrs.get(Attribute.heat), 0f, 0f, "Unexpected heat from " + other.name);
        }
        System.out.println("[PASS] Rain, snow and sandstorm heat with original light and water attributes intact");
    }

    private static void testOverlappingRainAndSnow() throws Exception {
        resetWorld();
        var previousEnv = Vars.state.envAttrs;
        try {
            Vars.state.envAttrs = new Attributes();
            Vars.world.tile(10, 10).setFloor(Blocks.hotrock.asFloor());
            var generator = (ThermalGenerator.ThermalGeneratorBuild) place(Blocks.thermalGenerator, 10, 10, Team.sharded, 0);
            record Phase(float output, Attributes... weather) {}
            for (var phase : new Phase[]{new Phase(0.25f, Weathers.rain.attrs), new Phase(0f, Weathers.snow.attrs),
                new Phase(0f, Weathers.rain.attrs, Weathers.snow.attrs), new Phase(0.5f)}) {
                Vars.state.envAttrs.clear();
                for (var attrs : phase.weather()) Vars.state.envAttrs.add(attrs);
                generator.update();
                assertNear(generator.productionEfficiency, phase.output(), 0f, "Wrong thermal efficiency");
                assertNear(generator.getPowerProduction(), phase.output() * ((ThermalGenerator)generator.block).powerProduction,
                    0.0001f, "Wrong output with weather heat " + Attribute.heat.env());
            }
        } finally {
            Vars.state.envAttrs = previousEnv;
        }
        System.out.println("[PASS] One hot rock in rain, snow, overlap and clear weather without negative power");
    }

    private static void checkGeothermalHeat(Building source, float expected) {
        source.update();
        assertNear(((HeatBlock)source).heat(), expected, 0.0001f, "Geothermal output");
        assertNear((float)source.sense(LAccess.heat), expected, 0.0001f, "Geothermal logic heat");
    }

    private static void testGeothermalSource() throws Exception {
        resetWorld();
        var block = Vars.content.block("detuned-string-thermal-steamgenerator");
        var floor = Attribute.get("detuned-string-min-production-multiplier");
        assertNear(block.attributes.get(floor), 0f, 0f, "Default geothermal floor");
        var previousEnv = Vars.state.envAttrs;
        float previousMapHeat = Vars.state.rules.attributes.get(Attribute.heat);
        try {
            var env = new Attributes();
            Vars.state.envAttrs = env;
            Vars.world.tile(10, 10).setFloor(Blocks.hotrock.asFloor());
            assertTrue(block.canPlaceOn(Vars.world.tile(10, 10), Team.sharded, 0), "One hot tile should allow placement");
            var source = place(block, 10, 10, Team.sharded, 0);
            assertTrue(source instanceof HeatBlock && block.rotate, "Expected a directional heat source");
            assertTrue(!block.hasLiquids && source.liquids == null, "Geothermal source retained a water/steam tank");
            var east = place(exchangerBlock, 12, 10, Team.sharded, 0);
            var north = place(exchangerBlock, 10, 12, Team.sharded, 0);
            var neighbors = new Building[]{east, north, place(exchangerBlock, 8, 10, Team.sharded, 0),
                place(exchangerBlock, 10, 8, Team.sharded, 0)};
            var sides = new float[4];
            for (int facing = 0; facing < 4; facing++) {
                source.rotation = facing;
                checkGeothermalHeat(source, 5f);
                for (int direction = 0; direction < 4; direction++) {
                    assertNear(neighbors[direction].calculateHeat(sides), facing == direction ? 5f : 0f, 0f,
                        "Wrong heat on side " + direction + " when facing " + facing);
                }
            }
            source.rotation = 1;
            source.enabled = false;
            assertNear(north.calculateHeat(sides), 0f, 0f, "Disabled source still supplied heat");
            checkGeothermalHeat(source, 0f);
            source.enabled = true;

            env.add(Weathers.rain.attrs);
            checkGeothermalHeat(source, 2.5f);
            env.clear();
            env.add(Weathers.snow.attrs);
            checkGeothermalHeat(source, 0f);
            env.add(Weathers.rain.attrs);
            checkGeothermalHeat(source, 0f);
            block.attributes.set(floor, -1f);
            checkGeothermalHeat(source, 0f);
            block.attributes.set(floor, 0.25f);
            checkGeothermalHeat(source, 2.5f);

            env.clear();
            Vars.state.rules.attributes.set(Attribute.heat, 0.5f);
            env.add(Vars.state.rules.attributes);
            env.add(Weathers.sandstorm.attrs);
            checkGeothermalHeat(source, 12.5f);
            assertTrue(!block.canPlaceOn(Vars.world.tile(5, 5), Team.sharded, 0), "Placement without geothermal terrain");
            checkGeothermalHeat(place(block, 5, 5, Team.sharded, 0), 0f);
            for (int x = 20; x <= 21; x++) for (int y = 20; y <= 21; y++) {
                Vars.world.tile(x, y).setFloor(Blocks.slag.asFloor());
            }
            // Four slag tiles provide 3.4 heat. Only the terrain term is capped at 3.
            checkGeothermalHeat(place(block, 20, 20, Team.sharded, 0), 37.5f);

            // The old AttributeCrafter stored a liquid module, then progress and warmup (revision 0).
            east.liquids.set(Liquids.water, 3f);
            east.liquids.set(steamWater, 2f);
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) {
                east.writeBase(new Writes(out));
                out.writeFloat(0.4f);
                out.writeFloat(0.7f);
            }
            try (var in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                source.readAll(new Reads(in), (byte)0);
                assertTrue(in.available() == 0 && source.liquids == null, "Legacy geothermal data not fully discarded");
                assertTrue(source.sense(LAccess.progress) == 0 && source.warmup() == 0f, "Legacy steam state retained");
            }
            checkGeothermalHeat(source, 12.5f);
        } finally {
            block.attributes.set(floor, 0f);
            Vars.state.rules.attributes.set(Attribute.heat, previousMapHeat);
            Vars.state.envAttrs = previousEnv;
        }
        System.out.println("[PASS] Geothermal collection, one-sided heat, weather, floor, logic and legacy liquids");
    }

    private static void finishBore(Building drill) {
        drill.power.status = 1f;
        for (int i = 0; i < drill.block.buildTime * 3.5f; i++) drill.update();
        assertTrue(drill.acceptLiquid(drill, steamWater), "Completed drill does not accept critical steam");
    }

    private static void testMantleDrilling() throws Exception {
        resetWorld();
        Block block = Vars.content.block("detuned-string-mantle-drill");
        float normalTicks = 0f;
        for (var stack : block.requirements) normalTicks += stack.item.cost * stack.amount;
        assertNear(block.buildCostMultiplier, 1f, 0f, "Mantle drill construction multiplier");
        assertNear(block.buildTime, normalTicks, .001f, "Mantle drill construction time");
        float boreTicks = normalTicks * 3.5f;

        Building drill = place(block, 8, 8, Team.sharded, 0);
        drill.power.status = 0f;
        drill.update();
        assertTrue(!drill.acceptLiquid(drill, steamWater), "Unfinished bore accepted steam");
        assertTrue(drill.shouldConsumePower, "Missing steam blocked drilling power demand");
        assertNear(block.consPower.requestedPower(drill), 7.5f, 0f, "Drilling power demand");
        assertNear(drill.progress(), 0f, 0f, "Drilled without power");
        drill.power.status = .5f;
        for (int i = 0; i < 60; i++) drill.update();
        assertNear((float)drill.sense(LAccess.progress), 30f / boreTicks, .000001f, "Half-power drilling");
        drill.enabled = false;
        drill.update();
        assertNear(drill.progress(), 30f / boreTicks, .000001f, "Disabled drill advanced");
        assertNear(block.consPower.requestedPower(drill), 0f, 0f, "Disabled drill demanded power");
        drill.enabled = true;

        // Even steam injected directly into the module must wait for breakthrough.
        drill.liquids.set(steamWater, 2f);
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            drill.writeAll(new Writes(out));
        }
        Building resumed = place(block, 16, 8, Team.sharded, 0);
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            resumed.readAll(new Reads(in), drill.version());
            assertTrue(in.available() == 0, "Unread drilling data");
        }
        assertNear(resumed.progress(), drill.progress(), .000001f, "Drilling progress lost on reload");
        resumed.power.status = 1f;
        for (int tick = 30; tick < Math.ceil(boreTicks) - 1; tick++) resumed.update();
        assertTrue(!resumed.acceptLiquid(resumed, steamWater), "Bore finished early");
        resumed.update();
        assertTrue(resumed.acceptLiquid(resumed, steamWater) && !resumed.acceptLiquid(resumed, Liquids.water),
            "Wrong post-drilling input filter");
        assertNear(resumed.liquids.get(steamWater), 2f, .001f, "Drilling consumed steam");
        assertNear(resumed.liquids.get(Liquids.slag), 0f, 0f, "Drilling produced slag");
        resumed.update();
        assertNear(resumed.liquids.get(steamWater), 1.9f, .001f, "Steam recipe did not start");
        assertNear(resumed.liquids.get(Liquids.slag), .3f, .001f, "Slag recipe did not start");

        // Revision 0 wrote only the ordinary AttributeCrafter progress and warmup.
        bytes.reset();
        try (var out = new DataOutputStream(bytes)) {
            out.writeFloat(.4f);
            out.writeFloat(.7f);
        }
        Building legacy = place(block, 24, 8, Team.sharded, 0);
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            legacy.read(new Reads(in), (byte)0);
            assertTrue(in.available() == 0, "Legacy drill data not fully read");
        }
        assertTrue(legacy.acceptLiquid(legacy, steamWater), "Legacy drill must already be bored");
        assertNear(legacy.progress(), .4f, 0f, "Legacy production progress");
        assertNear(legacy.warmup(), .7f, 0f, "Legacy production warmup");
        System.out.println("[PASS] Mantle drill construction, powered bore, breakthrough, save and old recipe state");
    }

    private static void testGeothermalCrafter(Block block, Liquid input, Liquid output) throws Exception {
        resetWorld();
        var previousEnv = Vars.state.envAttrs;
        try {
            Vars.state.envAttrs = new Attributes();
            Vars.world.tile(10, 10).setFloor(Blocks.hotrock.asFloor());
            var crafter = (AttributeCrafter.AttributeCrafterBuild) place(block, 10, 10, Team.sharded, 0);
            var recipe = (AttributeCrafter) block;
            float clear = recipe.baseEfficiency + Math.min(recipe.maxBoost, recipe.boostScale * 0.5f);
            if (crafter.power != null) crafter.power.status = 1f;
            if (input != null) {
                finishBore(crafter);
                crafter.liquids.set(input, block.liquidCapacity);
            } else {
                crafter.items.add(Items.coal, 4);
                crafter.items.add(Items.sand, 6);
                crafter.items.add(Items.pyratite, 1);
            }

            // Negative weather heat alone must not stop a recipe with positive net efficiency.
            Vars.state.envAttrs.add(Weathers.rain.attrs);
            assertNear(crafter.efficiencyMultiplier(), clear - 0.25f, 0.0001f, "Rain offset for " + block.name);
            for (int i = 0; i < 4; i++) crafter.update();
            float progress = crafter.progress;
            assertTrue(progress > 0f, "Rain incorrectly stopped " + block.name);
            float remaining = input == null ? 0f : crafter.liquids.get(input);
            float produced = output == null ? 0f : crafter.liquids.get(output);
            for (float heat : new float[]{-clear, -clear - 0.25f}) {
                Vars.state.envAttrs.set(Attribute.heat, heat);
                for (int i = 0; i < 4; i++) crafter.update();
                assertNear(crafter.efficiencyMultiplier(), 0f, 0f, "Negative speed on " + block.name);
                assertNear(crafter.outputMultiplier(), 0f, 0f, "Negative output on " + block.name);
                assertTrue(!crafter.shouldConsume(), "Idle consumer active on " + block.name);
                if (block.consPower != null)
                    assertNear(block.consPower.requestedPower(crafter), 0f, 0f, "Idle power demand on " + block.name);
                assertNear(crafter.progress, progress, 0f, "Idle progress changed on " + block.name);
                if (input != null) {
                    assertNear(crafter.liquids.get(input), remaining, 0f, "Input changed on " + block.name);
                    assertNear(crafter.liquids.get(output), produced, 0f, "Output changed on " + block.name);
                } else {
                    assertTrue(crafter.items.get(Items.coal) == 4 && crafter.items.get(Items.sand) == 6
                        && crafter.items.get(Items.pyratite) == 1 && !crafter.items.has(Items.silicon), "Idle crucible changed items");
                }
            }

            Vars.state.envAttrs.clear();
            crafter.update();
            assertNear(crafter.efficiencyMultiplier(), clear, 0.0001f, "Lost heat bonus on " + block.name);
            assertTrue(crafter.progress > progress, "No recovery on " + block.name);
            if (input != null) {
                assertTrue(crafter.liquids.get(input) < remaining && crafter.liquids.get(output) > produced,
                    "Liquid conversion failed to resume on " + block.name);
            } else {
                for (int i = 0; i < recipe.craftTime; i++) crafter.update();
                assertTrue(crafter.items.total() == 8 && crafter.items.get(Items.silicon) == 8, "Crucible failed to resume");
            }
        } finally {
            Vars.state.envAttrs = previousEnv;
        }
        System.out.println("[PASS] " + block.name + " net heat, idle inventory and production recovery");
    }

    private static void testProductionFloor() throws Exception {
        resetWorld();
        var attr = Attribute.get("detuned-string-min-production-multiplier");
        var previousEnv = Vars.state.envAttrs;
        var mantle = Vars.content.block("detuned-string-mantle-drill");
        var blocks = new Block[]{Blocks.thermalGenerator, mantle, Blocks.siliconCrucible};
        for (var block : blocks) assertNear(block.attributes.get(attr), 0f, 0f, "Default floor on " + block.name);
        try {
            Vars.state.envAttrs = new Attributes();
            Vars.state.envAttrs.set(Attribute.heat, -2f);
            var generator = (ThermalGenerator.ThermalGeneratorBuild)place(blocks[0], 5, 5, Team.sharded, 0);
            generator.productionEfficiency = -0.5f;
            assertNear(generator.getPowerProduction(), 0f, 0f, "Previously saved negative rate");
            blocks[0].attributes.set(attr, 0.25f);
            generator.update();
            assertNear(generator.productionEfficiency, 0.25f, 0f, "Generator floor");
            generator.enabled = false;
            assertNear(generator.getPowerProduction(), 0f, 0f, "Disabled generator produced power");
            for (int i = 1; i < blocks.length; i++) {
                var block = blocks[i];
                var b = (AttributeCrafter.AttributeCrafterBuild)place(block, 5 + i * 6, 5, Team.sharded, 0);
                assertNear(b.efficiencyMultiplier(), 0f, 0f, "Floor leaked from another block");
                block.attributes.set(attr, -1f);
                assertNear(b.efficiencyMultiplier(), 0f, 0f, "Negative floor");
                block.attributes.set(attr, 0.25f);
                assertNear(b.efficiencyMultiplier(), 0.25f, 0f, "Configured multiplier on " + block.name);
                assertNear(b.outputMultiplier(), 0.25f, 0f, "Configured output on " + block.name);
                if (block == mantle) {
                    finishBore(b);
                    b.update();
                    assertNear(b.liquids.get(Liquids.slag), 0f, 0f, "Production without steam");
                    b.liquids.set(steamWater, 2f);
                    b.update();
                    assertNear(b.liquids.get(Liquids.slag), 0.075f, 0.0001f, "Quarter-rate slag");
                    assertNear(b.liquids.get(steamWater), 1.9f, 0.0001f, "Native steam consumption");
                    b.liquids.set(Liquids.slag, block.liquidCapacity);
                    float stored = b.liquids.get(steamWater);
                    b.update();
                    assertNear(b.liquids.get(steamWater), stored, 0f, "Blocked slag outlet consumed steam");
                }
                Vars.state.envAttrs.set(Attribute.heat, 0.5f);
                assertNear(b.efficiencyMultiplier(), ((AttributeCrafter)block).baseEfficiency + 0.5f,
                    0.0001f, "Minimum capped normal production");
                Vars.state.envAttrs.set(Attribute.heat, -2f);
            }
        } finally {
            for (var block : blocks) block.attributes.set(attr, 0f);
            Vars.state.envAttrs = previousEnv;
        }
        System.out.println("[PASS] Per-block production floors, zero input, liquid conservation and disabled power");
    }

    private static void testMeltdownWeather(boolean overloaded) throws Exception {
        float ratio = overloaded ? 2f : 1f;
        var ex = heated(exchangerBlock, 32f * ratio);
        var st = (VariableReactor.VariableReactorBuild) place(stirlingBlock, 18, 18, Team.sharded, 0);
        var heater = place(releaserBlock, 17, 18, Team.sharded, 0);
        heater.control(LAccess.config, 4f * ratio, 0, 0, 0);
        heater.liquids.set(steamWater, heater.block.liquidCapacity);
        heater.update();
        st.liquids.set(Liquids.cryofluid, st.block.liquidCapacity);
        st.update(); // Sample heat before the first native reactor consumption pass.

        var winter = Vars.content.weather("detuned-string-nuclear-winter");
        assertNear(winter.attrs.get(Attribute.heat), 0.5f, 0f, "Nuclear winter heat");
        var cold = new Attributes();
        cold.set(Attribute.heat, -1f);
        record Phase(String name, float multiplier, float opacity, Attributes... weather) {}
        var phases = new Phase[]{
            new Phase("clear", 1f, 0f),
            new Phase("rain", 0.75f, 1f, Weathers.rain.attrs),
            new Phase("snow", 0.5f, 1f, Weathers.snow.attrs),
            new Phase("sandstorm", 1.25f, 1f, Weathers.sandstorm.attrs),
            new Phase("rain and snow", 0.25f, 1f, Weathers.rain.attrs, Weathers.snow.attrs),
            new Phase("rain and sandstorm", 1f, 1f, Weathers.rain.attrs, Weathers.sandstorm.attrs),
            new Phase("nuclear winter", 1.5f, 1f, winter.attrs),
            new Phase("fading nuclear winter", 1.25f, 0.5f, winter.attrs),
            new Phase("overlap", 0.75f, 0.5f, winter.attrs, cold),
            new Phase("cold", 0.5f, 0.5f, cold),
            new Phase("cold floor", 0.1f, 1f, cold),
            new Phase("clear again", 1f, 0f)
        };

        var previousEnv = Vars.state.envAttrs;
        float mapHeat = Vars.state.rules.attributes.get(Attribute.heat);
        try {
            Vars.state.rules.attributes.set(Attribute.heat, 0.75f);
            var env = new Attributes();
            Vars.state.envAttrs = env;
            for (var phase : phases) {
                // Mirror Logic.update's map and weather composition without rendering or wall-clock fades.
                env.clear();
                env.add(Vars.state.rules.attributes);
                for (var attrs : phase.weather()) env.add(attrs, phase.opacity());

                float exHp = ex.health, stHp = st.health;
                float gain = 1f + (float) Math.log(ratio);
                exchange(ex, ex.block.liquidCapacity, 0f, 1.6f * gain);
                st.update();
                stepMethod.invoke(null);

                float scale = overloaded ? phase.multiplier() : 0f;
                assertNear(ex.health, exHp - Math.max(4f, ex.maxHealth * 0.03f) * scale / 60f,
                    Math.ulp(exHp), "Exchanger damage in " + phase.name());
                assertNear(st.health, stHp - Math.max(4f, st.maxHealth * 0.03f) * scale / 60f,
                    Math.ulp(stHp), "Reactor damage in " + phase.name());
                assertNear(ex.efficiency, 4f * gain, 0.0001f, "Conversion changed in " + phase.name());
                assertNear(st.productionEfficiency, 1f, 0.0001f, "Generation changed in " + phase.name());
                for (var build : new Building[]{ex, st}) {
                    assertNear((float) getOverheatRatioMethod.invoke(null, build), ratio - 1f, 0f,
                        "Weather changed heat excess of " + build.block.name + " in " + phase.name());
                }
            }
        } finally {
            Vars.state.rules.attributes.set(Attribute.heat, mapHeat);
            Vars.state.envAttrs = previousEnv;
        }
        System.out.println("[PASS] Weather and map heat at " + ratio + "x rated heat on exchanger and reactor");
    }

    private static void testMeltdownReload() throws Exception {
        HeadlessTestEnv.initSaveServices();
        Vars.state.map = new mindustry.maps.Map(StringMap.of("name", "meltdown"));
        var ex = heated(infiniteExchangerBlock, 800f);
        place(Blocks.coreShard, 5, 5, Team.sharded, 0);
        var st = place(stirlingBlock, 18, 18, Team.sharded, 0);
        var heater = place(releaserBlock, 17, 18, Team.sharded, 0);
        heater.control(LAccess.config, 8f, 0, 0, 0);
        heater.liquids.set(steamWater, heater.block.liquidCapacity);
        heater.update();
        st.liquids.set(Liquids.cryofluid, st.block.liquidCapacity);
        st.update();
        stepMethod.invoke(null);
        float stHp = st.health;
        assertTrue(st.damaged(), "Stirling must be hot before reload");
        float perTick = 20f * (1f + (float)Math.log(2d));
        float start = ex.health;
        Time.delta = 0.5f;
        exchange(ex, 300f, 0f, perTick / 2f);
        assertNear(ex.health, start - ex.maxHealth * 0.03f / 120f, 0.0001f, "Half-tick damage");
        Time.delta = 1f;
        float hp = ex.health, water = ex.liquids.get(Liquids.water), steam = ex.liquids.get(steamWater);
        var file = Vars.saveDirectory.child("heat-meltdown.msav");
        SaveIO.write(file);
        Vars.logic.reset();
        SaveIO.load(file);
        ex = (HeatCrafterBuild)Vars.world.build(10, 10);
        assertNear(ex.health, hp, 0.001f, "Reload changed exchanger health");
        assertNear(ex.liquids.get(Liquids.water), water, 0.001f, "Reload changed water");
        assertNear(ex.liquids.get(steamWater), steam, 0.001f, "Reload changed steam");
        for (var source : ex.proximity) {
            source.update();
            source.liquids.set(steamWater, source.block.liquidCapacity);
        }
        exchange(ex, water, steam, perTick);
        assertNear(ex.heat, 800f, 0f, "Reload lost heat source configuration");
        assertNear(ex.health, hp - ex.maxHealth * 0.03f / 60f, 0.001f, "Reload missed or doubled damage");
        st = Vars.world.build(18, 18);
        Vars.world.build(17, 18).update();
        st.update();
        stepMethod.invoke(null);
        assertNear(st.health, stHp - st.maxHealth * 0.03f / 60f, 0.001f, "Reload failed to reindex reactor");
        assertNear(ex.health, hp - ex.maxHealth * 0.03f / 60f, 0.001f, "Reload indexed the exchanger twice");
        System.out.println("[PASS] Half-tick exchange and mid-meltdown save/load for exchanger and reactor");
    }

    private static void testIndependentThreshold() throws Exception {
        // A map can raise the safety margin without changing the production cap or heat requirement.
        var attribute = Attribute.get("detuned-string-meltdown-heat");
        var block = (HeatCrafter)Vars.content.block("detuned-string-doralian-melter");
        float limit = block.attributes.get(attribute);
        try {
            block.attributes.set(attribute, 56f);
            testCappedConsumer(block, 56f, 3.2f);
            assertNear(block.heatRequirement, 14f, 0f, "Safety margin changed the recipe");
        } finally {
            block.attributes.set(attribute, limit);
        }
    }

    private static void testCappedConsumer(Block block, float threshold, float cap) throws Exception {
        resetWorld();
        var consumer = place(block, 16, 16, Team.sharded, 0);
        var source = place(releaserBlock, 16 - (block.size + 1) / 2, 16, Team.sharded, 0);
        assertTrue(source.front() == consumer, "Heat source must face " + block.name);
        assertNear((float) meltdownHeatMethod.invoke(null, block), threshold, 0.0001f, "Meltdown heat for " + block.name);
        assertNear(computeRated(consumer), threshold, 0.0001f, "Automatic target for " + block.name);
        if (consumer instanceof VariableReactor.VariableReactorBuild) {
            consumer.liquids.set(block == stirlingBlock ? Liquids.cryofluid : Liquids.cyanogen, block.liquidCapacity);
        }

        // Start in automatic mode, cross the old 2% tolerance, then cool down.
        for (float ratio : new float[]{1f, 1.01f, 2f, 0f}) {
            String at = block.name + " at " + ratio + "x";
            if (ratio != 1f) source.control(LAccess.config, threshold * ratio, 0, 0, 0);
            source.liquids.set(steamWater, source.block.liquidCapacity);
            source.update();
            assertNear(((HeatBlock) source).heat(), threshold * ratio, 0.0001f, "Source output for " + at);
            float hp = consumer.health;
            consumer.update();
            if (consumer instanceof VariableReactor.VariableReactorBuild) {
                // Native reactors sample heat in updateTile, after the first consumption pass.
                consumer.update();
            } else {
                // Exercise the native heat multiplier independently of ammo, power and recipe inputs.
                consumer.efficiency = 1f;
                consumer.updateEfficiencyMultiplier();
            }
            stepMethod.invoke(null);

            float expectedCap = ratio == 0f ? 0f : cap;
            assertNear(consumer.efficiency, expectedCap, 0.0001f, "Changed native efficiency at " + at);
            if (consumer instanceof VariableReactor.VariableReactorBuild reactor) {
                assertNear(reactor.productionEfficiency, expectedCap, 0.0001f, "Changed power generation at " + at);
            }
            assertNear(consumer.timeScale(), 1f, 0f, "Extra slowdown at " + at);
            assertTrue((boolean) isOverheatedMethod.invoke(null, consumer) == (ratio > 1f), "Wrong melt state at " + at);
            assertNear((float) getOverheatRatioMethod.invoke(null, consumer), Math.max(0f, ratio - 1f),
                0.0001f, "Wrong heat excess at " + at);
            float damage = ratio > 1f ? Math.max(4f, consumer.maxHealth * 0.03f) * Math.max(0.05f, ratio - 1f) / 60f : 0f;
            assertNear(consumer.health, hp - damage, Math.ulp(hp), "Incorrect melt damage at " + at);
        }
        System.out.println("[PASS] " + block.name + " auto heat, strict meltdown, native cap and cooldown");
    }

    private static void testNonConsumers() throws Exception {
        resetWorld();
        for (Block block : new Block[]{conductorBlock, Blocks.heatRedirector, Blocks.duo, releaserBlock}) {
            assertNear((float) meltdownHeatMethod.invoke(null, block), 0f, 0f, "False threshold on " + block.name);
        }
        var relay = place(conductorBlock, 11, 10, Team.sharded, 0);
        var source = place(releaserBlock, 10, 10, Team.sharded, 0);
        source.liquids.set(steamWater, source.block.liquidCapacity);
        source.control(LAccess.config, 400f, 0, 0, 0);
        source.update();
        relay.update();
        stepMethod.invoke(null);
        assertNear(computeRated(relay), 0f, 0f, "Heat relay treated as a consumer");
        assertNear(relay.health, relay.maxHealth, 0f, "Heat transfer damaged the relay");
        assertTrue(!(boolean) isOverheatedMethod.invoke(null, relay), "Relay flagged as melting");
        System.out.println("[PASS] Heat sources, conductors and unheated turrets have no melt threshold");
    }

    private static void testReleaserAutoModeMatchesConsumers() throws Exception {
        for (var block : new Block[]{exchangerBlock, infiniteExchangerBlock}) {
            var ex = heated(block, 0f);
            Building rel = place(releaserBlock, 9, 10, Team.sharded, 0);
            rel.liquids.add(steamWater, rel.block.liquidCapacity);
            rel.update();
            float expected = block == exchangerBlock ? 32f : 400f;
            assertNear(((HeatBlock) rel).heat(), expected, 0.001f, "Auto-mode must target melt threshold");
            ex.update();
            stepMethod.invoke(null);
            assertNear(ex.heat, expected, 0.001f, "Exchanger did not receive automatic heat");
            assertNear(ex.health, ex.maxHealth, 0f, "Auto-mode damaged the exchanger");
            assertTrue(!(boolean) isOverheatedMethod.invoke(null, ex), "Auto-mode triggered meltdown");
        }

        // Test facing VariableReactor (stirling-generator)
        resetWorld();
        VariableReactor.VariableReactorBuild st = (VariableReactor.VariableReactorBuild) place(stirlingBlock, 12, 12, Team.sharded, 0);
        int rx = st.tileX() - (st.block.size + 1) / 2;
        Building rel2 = place(releaserBlock, rx, st.tileY(), Team.sharded, 0);
        assertTrue(rel2.front() == st, "Releaser must face stirling-generator");
        rel2.liquids.add(steamWater, rel2.block.liquidCapacity);
        rel2.update();

        float expectedSt = computeRated(st);
        assertNear(((HeatBlock) rel2).heat(), expectedSt, 0.05f, "Auto-mode releaser must match VariableReactor maxHeat");

        // Test through a HeatConductor hop (size-1 conductor at 10,10 facing size-2 exchanger at 11,10)
        if (conductorBlock != null) {
            resetWorld();
            HeatCrafterBuild ex3 = (HeatCrafterBuild) place(exchangerBlock, 11, 10, Team.sharded, 0);
            Building cond = place(conductorBlock, 10, 10, Team.sharded, 0);
            Building rel3 = place(releaserBlock, 9, 10, Team.sharded, 0);
            assertTrue(rel3.front() == cond, "Releaser must face conductor");
            assertTrue(cond.front() == ex3, "Conductor must face exchanger");
            rel3.liquids.add(steamWater, rel3.block.liquidCapacity);
            rel3.update();
            assertNear(((HeatBlock) rel3).heat(), computeRated(ex3), 0.05f, "Auto-mode releaser must resolve through HeatConductor hop");
        }

        // Test facing nothing -> idle (0 heat)
        resetWorld();
        Building idleRel = place(releaserBlock, 5, 5, Team.sharded, 0);
        idleRel.liquids.add(steamWater, idleRel.block.liquidCapacity);
        idleRel.update();
        assertNear(((HeatBlock) idleRel).heat(), 0f, 0.01f, "Auto-mode releaser facing nothing must output 0 heat");

        System.out.println("[PASS] Auto-mode releaser matches HeatCrafter, VariableReactor, and conductor hops without overheat");
    }

    private static void testReleaserLogicOverrideAndPersistence() throws Exception {
        resetWorld();
        HeatCrafterBuild ex = (HeatCrafterBuild) place(exchangerBlock, 10, 10, Team.sharded, 0);
        Building rel = place(releaserBlock, 9, 10, Team.sharded, 0);
        rel.liquids.add(steamWater, rel.block.liquidCapacity);
        assertTrue(rel instanceof LReadable && rel instanceof LWritable, "Releaser must implement LReadable and LWritable");

        // Override via LAccess.config
        rel.control(LAccess.config, 25.0, 0, 0, 0);
        rel.update();
        assertNear(((HeatBlock) rel).heat(), 25f, 0.05f, "control(LAccess.config, 25) must set output to 25");
        assertNear((float) rel.sense(LAccess.config), 25f, 0.05f, "sense(LAccess.config) must return 25");
        assertNear((float) rel.sense(LAccess.heat), 25f, 0.05f, "sense(LAccess.heat) must return 25");

        // Override via LWritable.write(0, 50)
        LVar addr = new LVar("addr");
        LVar val = new LVar("val");
        LVar out = new LVar("out");
        addr.setnum(0);
        val.setnum(50);
        ((LWritable) rel).write(addr, val);
        rel.update();
        assertNear(((HeatBlock) rel).heat(), 50f, 0.05f, "write(0, 50) must set output to 50");

        // Read addresses 0..3
        addr.setnum(0); ((LReadable) rel).read(addr, out);
        assertNear((float) out.num(), 50f, 0.05f, "read(0) must return current heat");
        addr.setnum(1); ((LReadable) rel).read(addr, out);
        assertNear((float) out.num(), 50f, 0.05f, "read(1) must return configuredHeat");
        addr.setnum(2); ((LReadable) rel).read(addr, out);
        assertNear((float) out.num(), 50f, 0.05f, "read(2) must return targetHeat");
        addr.setnum(3); ((LReadable) rel).read(addr, out);
        assertNear((float) out.num(), 400f, 0.05f, "read(3) must return heatOutput (400)");

        // Save/load persistence
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (DataOutputStream dos = new DataOutputStream(baos)) {
            rel.write(new Writes(dos));
        }
        byte ver = rel.version();
        Building relLoaded = place(releaserBlock, 9, 15, Team.sharded, 0);
        try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
            relLoaded.read(new Reads(dis), ver);
        }
        assertNear((float) relLoaded.sense(LAccess.config), 50f, 0.05f, "Save/load must preserve configuredHeat=50");

        // Restore Auto mode via write(0, -1)
        addr.setnum(0);
        val.setnum(-1);
        ((LWritable) rel).write(addr, val);
        rel.update();
        assertNear((float) rel.sense(LAccess.config), -1f, 0.05f, "write(0, -1) must restore Auto mode (-1)");
        assertNear(((HeatBlock) rel).heat(), computeRated(ex), 0.05f, "Restored Auto mode must match facing HeatCrafter");

        System.out.println("[PASS] Logic config/read/write, Auto restore, and save/load persistence verified");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("ASSERTION FAILED: " + msg);
        }
    }

    private static void assertNear(float actual, float expected, float eps, String msg) {
        if (!Float.isFinite(actual) || Math.abs(actual - expected) > eps) {
            throw new AssertionError("ASSERTION FAILED: " + msg + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }
}
