package detunedstring.world.campaign;

import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.type.Liquid;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.payloads.UnitPayload;
import mindustry.world.blocks.units.Reconstructor.ReconstructorBuild;

import java.util.regex.Pattern;

import static detunedstring.world.campaign.EbbMap.*;
import static mindustry.Vars.*;

/** One-time refit of the tutorial map. No supply code runs on a maintenance reset. */
final class EbbSupplies {
    private static final String retired = "(?:(?:item|liquid|power|payload)-(?:source|void)|power-node(?:-large)?)";
    private static final Pattern fixture = Pattern.compile(retired);
    private static final Pattern recipe = Pattern.compile("(?m)^set spec \\d+\\nset expected @" + retired
        + "\\nset param [^\\n]*\\nop add resume @counter 1\\njump inspect always 0 0\\n");
    private static final int[] lines = {112, 119, 126, 135, 142, 149};

    private EbbSupplies() {}

    static void convert(Rules rules) {
        for (Tile t : world.tiles) {
            if (!t.isCenter() || t.build == null || t.team() != Team.sharded) continue;
            if (fixture.matcher(t.block().name).matches()) {
                // These three relays were supplied by the map. An existing player's
                // expansion elsewhere has no scripted replacement and should survive.
                if (rules.sector != null && t.block().name.startsWith("power-node")
                    && !(t.x == 257 && t.y == 89 || t.x == 189 && t.y == 205 || t.x == 165 && t.y == 257)) continue;
                t.remove();
            } else if (t.build instanceof LogicBuild l && l.code.contains("set expected @")) {
                edit(t.x, t.y, code -> recipe.matcher(code).replaceAll(""));
            }
        }
        rules.tags.put("asProtected", rules.tags.get("asProtected", "")
            .replaceAll("(?m)^\\d+,\\d+," + retired + "\\r?\\n?", ""));
        // WorldLoadEnd precedes proximity reconstruction. Discard obsolete power links too.
        for (Tile t : world.tiles) {
            var b = t.build;
            if (b == null || !t.isCenter() || b.power == null) continue;
            for (int i = b.power.links.size - 1; i >= 0; i--) {
                if (world.build(b.power.links.get(i)) == null) b.power.links.removeIndex(i);
            }
        }
        edit(128, 119, s -> s.replace("jump display greaterThan count 0",
                "jump display greaterThan count 0\ngetflag launched \"ebb-trial-ship\"\njump display equal launched 1")
            .replace("ship true\ndisplay:", "ship true\njump display equal ship null\nsetflag \"ebb-trial-ship\" 1\ndisplay:")
            .replace("jump active greaterThan count 0", "jump active greaterThan count 0\ngetflag spent \"ebb-trial-ship\"\njump ready equal spent 0\nprint \"[#8abcd1]试航[]  ·  本次载荷已用完\"\njump flush always 0 0\nready:"));
        applySigns();
        stock(rules.sector != null);
    }

    // The actual contents of each tank, crate, battery and payload are part of the map save.
    // The same conversion also runs on old slots. Never overwrite an occupied footprint.
    private static boolean place(int x, int y, Block block) {
        int offset = (block.size - 1) / 2;
        for (int i = 0; i < block.size; i++) for (int j = 0; j < block.size; j++) {
            if (world.tile(x + i - offset, y + j - offset).block() != Blocks.air) return false;
        }
        world.tile(x, y).setBlock(block, Team.sharded);
        return true;
    }

    private static void battery(int... coords) {
        for (int i = 0; i < coords.length; i += 2) {
            int x = coords[i], y = coords[i + 1];
            if (place(x, y, Blocks.battery)) world.build(x, y).power.status = 1f;
        }
    }

    private static void bank(int x, int y) {
        if (place(x, y, Blocks.batteryLarge)) world.build(x, y).power.status = 1f;
    }

    private static void tank(int x, int y, Liquid liquid) {
        if (place(x, y, Blocks.liquidContainer)) fill(x, y, liquid);
    }

    private static void fill(int x, int y, Liquid liquid) {
        var b = world.build(x, y);
        if (b != null && b.team == Team.sharded && b.liquids != null && b.liquids.currentAmount() < .01f)
            b.liquids.add(liquid, b.block.liquidCapacity);
    }

    private static void put(int x, int y, String name, int amount) {
        var b = world.build(x, y);
        if (b == null || b.items == null || b.team != Team.sharded || b instanceof mindustry.world.blocks.storage.CoreBlock.CoreBuild) return;
        var item = content.item(name);
        if (item == null) item = content.item("detuned-string-" + name);
        if (b.items.get(item) == 0) b.items.add(item, Math.min(amount, b.block.itemCapacity));
    }

    private static void stock(boolean old) {
        Liquid steam = content.liquid("detuned-string-steam-water"), melt = content.liquid("detuned-string-liquid-doralian");
        // Bridge and heat station. The east and west unloaders only draw down these two vaults.
        bank(255, 176);
        bank(258, 176);
        battery(250,175, 251,175, 252,175, 253,175);
        tank(245, 170, Liquids.water);
        if (place(242, 169, Blocks.liquidTank)) {
            fill(242, 169, Liquids.water);
            place(244, 170, Blocks.liquidRouter);
        }
        tank(241, 173, Liquids.water);
        tank(245, 178, Liquids.water);
        for (String item : new String[]{"graphite", "metaglass", "copper"}) put(243, 162, item, 240);
        for (String item : new String[]{"titanium", "surge-alloy", "lead"}) put(253, 162, item, 160);
        put(245, 168, "thorium", 240);
        // The bore and chamber, shaft and quench line each have an independent finite charge.
        fill(187, 200, steam);
        bank(289, 201);
        battery(291,201, 292,201);
        put(294, 201, "crystal-thorium", 8);
        put(294, 201, "lead", 4);
        fill(189, 238, steam);
        battery(188,244, 188,245, 188,243, 188,242);
        bank(237, 241);
        battery(239,242);
        fill(246, 244, melt);
        put(257, 238, "myriad-alloy", 8);
        put(257, 238, "surge-alloy", 60);
        put(135, 237, "myriad-alloy", 8);
        // A. Compare two real heat paths using the same fuel.
        for (int y : new int[]{179, 189}) {
            battery(110,y+1, 110,y+2, 110,y+3);
            tank(112, y+2, Liquids.water);
        }
        put(112, 175, "thorium", 96);
        put(112, 185, "thorium", 96);
        put(127, 187, "thorium", 48);
        battery(129,189, 129,190);
        tank(131, 190, Liquids.water);
        tank(134, 190, Liquids.water);
        tank(116, 191, Liquids.water);
        tank(116, 181, Liquids.water);
        tank(116, 175, Liquids.water);
        tank(122, 177, Liquids.water);
        tank(143, 190, Liquids.water);
        // B. A pair of loaded bins instead of configurable sandbox item emitters.
        for (int x : new int[]{295, 301}) {
            var item = x == 295 ? mindustry.content.Items.copper : mindustry.content.Items.lead;
            int bin = x == 295 ? 296 : 299;
            if (place(bin, 122, Blocks.container)) {
                put(bin, 122, item.name, 120);
                if (place(x, 123, Blocks.unloader)) world.build(x, 123).configured(null, item);
            }
        }
        put(315, 137, "phase-fabric", 120);
        // C and D. Charges are spent even if a player leaves the island or presses reset.
        fill(342, 197, steam);
        battery(348,197, 348,196, 347,208, 347,209, 365,207, 366,207);
        put(346, 205, "sand", 7);
        put(346, 205, "doralia", 4);
        put(363, 207, "thorium", 1);
        put(364, 197, "einsteinium", 10);
        put(335, 275, "einsteinium", 60);
        for (int x = 339; x <= 346; x++) fill(x, 274, melt);
        fill(350, 276, melt);
        bank(344, 279);
        battery(346,278);
        // E. Preload a single payload in each line, including the two-stage aircraft line.
        for (int x : lines) {
            tank(x - 2, 135, steam);
            put(x, 135, "titanium", 15);
        }
        battery(141,122, 141,121, 142,121);
        bank(144, 120);
        put(139, 120, "graphite", 120);
        put(140, 124, "silicon", 80);
        for (String item : new String[]{"metaglass", "silicon", "titanium"}) put(144, 129, item, 240);
        // Extra demonstration benches north of A.
        tank(107, 254, Liquids.water);
        tank(110, 259, Liquids.water);
        tank(159, 246, steam);
        if (!old) {
            for (Tile tile : world.tiles) {
                if (tile.isCenter() && tile.team() == Team.sharded && (tile.block() == Blocks.battery || tile.block() == Blocks.batteryLarge))
                    tile.build.power.status = 1f;
            }
        }
    }

    static void loadHangar() {
        String flag = "detuned-string-ebb-hangar";
        if (state.rules.objectiveFlags.contains(flag)) return;
        mindustry.gen.Call.setFlag(flag, true);
        String[] inputs = {"crawler", "flare", "retusa", "risso", "mono", "nova"};
        for (int i = 0; i < lines.length; i++) load(lines[i], 135, inputs[i]);
        load(140, 124, "detuned-string-glint");
    }

    private static void load(int x, int y, String name) {
        if (world.build(x, y) instanceof ReconstructorBuild machine && machine.team == Team.sharded && machine.payload == null) {
            var payload = new UnitPayload(content.unit(name).create(Team.sharded));
            if (machine.acceptPayload(machine, payload)) machine.handlePayload(machine, payload);
        }
    }

    private static void applySigns() {
        sign(128,172,108,185,"[#ffb578]A1  余热回收[]\n从出料箱里取钍，分别给两台浓缩机送 24 份。比较上排直送和下排三条支路。");
        sign(136,118,129,121,"[#8abcd1]潮痕  试航[]\n按左下开关，在正南方航道 (120, 89) 放下一艘潮痕。\n按住 Ctrl 点击舰体，或在触屏上双击接管。全队共用一次下水机会。");
        sign(136,118,114,122,"[#8abcd1]未央单位组装厂[]\n一艘潮极和 24 架天衡可以组装潮界。舰载机不能替代普通天衡。");
        sign(136,118,139,127,"[#8abcd1]飞行试验[]\n观察浮光在数增级改为掠影，再进倍乘级改为天衡。料仓只有一批练习材料。");
        String[] pairs = {"爬虫 → 赤蝻", "星辉 → 浮光", "潜螺 → 黑藻", "梭鱼 → 潮痕", "独影 → 车前草", "新星 → 序幕"};
        for (int i = 0; i < lines.length; i++)
            sign(136,118,lines[i]+2,133,"[#8abcd1]E" + (i+1) + "  " + pairs[i] + "[]\n每条线只有一件载荷。改装消耗 15 钛和临界蒸汽。成品停在挡墙前。");
        sign(257,178,245,166,"[#ffb6c1]01  电磁离心浓缩机[]\n从西侧箱子取钍，拖到浓缩机上。满 24 份后装卸器会接手，直到箱子用尽。");
        sign(257,178,253,171,"[#eac34f]04  熔融[]\n给东侧熔炉送 3 份多诺晶和 1 份銰。东罐收集熔液。");
        sign(202,195,188,198,"[#8abcd1]增速支路[]\n西罐供应临界蒸汽。可从南侧管路输入多诺莉安，比较出晶速度。");
        sign(305,195,294,196,"[#8abcd1]03B  点铅成銰[]\n炉内备有浓缩钍和铅。每轮消耗两份浓缩钍和一份铅。去北箱取銰。");
        sign(356,195,363,195,"[#8abcd1]C4  晶体复合墙[]\n墙内的銰能维持屏障。装料后还可拦截实弹和敌方空军。");
        sign(356,195,341,196,"[#8abcd1]C2  共振晶塔[]\n西侧储罐供应临界蒸汽。持续供汽约 15 秒后，靠近共振晶体感受变化。");
        sign(356,195,363,205,"[#8abcd1]C3  放射雷达站[]\n一份钍就能启动雷达。这里没有迷雾，留意雷达的启动状态。");
        sign(356,195,342,206,"[#8abcd1]C1  谐振转化室[]\n炉内的 7 份沙和 4 份多诺晶能制出一批水。观察东侧水箱。");
        sign(259,242,244,236,"[#8abcd1]06  淬相试车[]\n先接通西边的地幔井，再把东南箱里的巨浪合金送进炉子。东罐供应多诺莉安。");
        sign(259,242,253,237,"[#8abcd1]07  检修备件[]\n取 4 份万象合金和 8 份巨浪合金回旧站接通北线。东南箱留有一套备件。");
        sign(259,242,233,241,"[#8abcd1]供渣管[]\n沿橙色管道向西找到地幔井。左罐接收矿渣。");
        sign(259,242,247,248,"[#8abcd1]分样台[]\n万象合金直行入北箱，其他样品向东。副产物箱装满后请及时取走样品。");
        sign(128,172,155,246,"[#8abcd1]H  悖论反应堆试验台[]\n从西侧投入纠缠算子，南侧管路输送临界蒸汽。");
        sign(128,172,108,262,"[#8abcd1]I1  超临界钍堆供热示范[]\n接通西侧冷却水，再投入浓缩钍点火。");
        sign(128,172,137,276,"[#8abcd1]G  跃迁门试验区[]\n把载荷送上西侧传送带，观察它从东门出来。");
    }
}
