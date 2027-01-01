package detunedstring.world.campaign;

import detunedstring.world.doralia.DoraliaSystem;
import mindustry.content.Blocks;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MessageBlock.MessageBuild;

import java.util.function.UnaryOperator;

import static mindustry.Vars.*;

/** Used once by CampaignMapMigrator and once for each pre-chapter campaign save. */
public final class EbbMap {
    public static final String layout = "detuned-string-ebb-layout-v1";
    public static final String open = "detuned-string-ebb-open";
    static final int west = 208, south = 52, width = 240, height = 66;

    private EbbMap() {}

    public static int convert(Rules rules) {
        if (rules.tags.containsKey(layout)) return 0;
        if (world.width() != 512 || world.height() != 384) throw new IllegalArgumentException("Unexpected tutorial map");
        int removed = 0;
        for (int[] pos : new int[][]{{387, 100}, {423, 100}, {261, 89}}) {
            var tile = world.tile(pos[0], pos[1]);
            if (tile.block() == Blocks.worldProcessor) {
                tile.remove();
                removed++;
            }
        }
        EbbSupplies.convert(rules);
        for (int x : new int[]{373, 383}) {
            var tile = world.tile(x, 108);
            if (tile.block() == Blocks.liquidTank && tile.team() == Team.sharded && tile.isCenter()) tile.remove();
        }
        // Pre-native trials were harvested as live seeds. Only remove residue at the four
        // known sample spots, never a player structure or legitimate deposits elsewhere.
        for (int x : new int[]{373, 383, 409, 419}) {
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
                var tile = world.tile(x + dx, 108 + dy);
                if (Math.abs(dx) + Math.abs(dy) <= 1 && DoraliaSystem.isDoraliaOre(tile.overlay())) tile.clearOverlay();
            }
            var stray = world.tile(x + 2, 108);
            if (stray.team() == Team.green && stray.block().name.equals("detuned-string-activated-doralia")) stray.remove();
        }
        // Remove the former tank recipes from both the map protection list and the physical
        // maintenance station. Leave the other rooms and their reset protocols intact.
        rules.tags.put("asProtected", rules.tags.get("asProtected", "")
            .replaceAll("(?m)^3[78]3,108,liquid-tank\\r?\\n?", ""));
        edit(379, 98, s -> s.replaceAll("(?m)^set spec 3[78]31080300\\nset expected @liquid-tank\\nset param null\\nop add resume @counter 1\\njump inspect always 0 0\\n", ""));
        // Keep the original five signposts. Only Java is permitted to change map bounds.
        edit(219, 171, s -> s.replaceFirst("(?s)^.*?\\nsetrate", "setrate").replaceFirst("(?s)loop:\\n.*?reveal:\\n",
            "loop:\ngetflag powered \"" + open + "\"\nset docked 0\nreveal:\n"));
        edit(263, 89, s -> s.replace("pace:\n", "pace:\ngetflag canCross \"" + open + "\"\njump absent equal canCross 0\n")
            .replace("]原子物态  ", "]失准弦  ").replace("]Atomic States", "]Detuned String"));
        // The adjutant remains the existing map program (#17). Gate the old course cues,
        // including the B trigger that overlaps the new sea corridor, until the lab opens.
        edit(262, 89, s -> s.replaceFirst("(?s)# 只接管首次.*?\\ninput:\\n", "input:\n")
            .replace("jump westLab lessThan px 170",
                "getflag fieldOpen \"" + open + "\"\njump westLabGate equal fieldOpen 1\njump stable lessThan px 366\njump samples always 0 0\nwestLabGate:\njump westLab lessThan px 170")
            .replace("Compare the two. Tap for\\nAssimilation on the right.", "Watch the ore, then the wall.\\nOnly the right side is exposed.")
            .replace("左边那株留着对照。\\n按一下，看右边那株同化。", "左边留作对照。\\n看右边的矿层，再看铜墙。")
            .replace("Tap again to stop.\"", "Tap again to reset.\"")
            .replace("想停就再按一下。\"", "再按一下，能把两边复原。\"")
            .replace("Stack 31 copper or lead.\\nTake a sample for more.", "Send copper or lead.\\nTake the sample from the vault.")
            .replace("西边左铜右铅，攒到 31 才发。", "西边左铜右铅，有货就能发。")
            .replace("左边选浓缩钍，右边选铅。", "炉里有浓缩钍和铅。")
            .replace("两个料口都选钍。", "给两台离心机各送 24 份钍。")
            .replace("左边选铜，右边选铅。", "左边发铜，右边发铅。")
            .replace("上面选沙，下面选多诺晶。", "转化室里有沙和多诺晶。")
            .replace("第二条线选钛。", "看第二条线。")
            .replace("再去东南边选硅。", "再去东南边的重构厂。")
            .replace("东边选多诺莉安，\\n南边选巨浪合金。", "东罐装好多诺莉安了。\\n把巨浪合金送入炉子。")
            .replace("Now feed silicon southeast.", "Go southeast to the next line.")
            .replace("Titanium on the second line.", "Watch the second line.")
            .replace("Enriched Thorium left,\\nlead right. Watch the north.", "The chamber is loaded.\\nWatch the north bin.")
            .replace("Thorium in both feeds.", "Feed 24 thorium to each.")
            .replace("Sand above, Doralia below.", "Sand and Doralia are inside.")
            .replace("Doralian from the east.\\nSurge Alloy from the south.", "The east tank is full.\\nFeed the furnace Surge Alloy.")
            // Keep the first reef exchange on the optional trip to the bridge. With no
            // cutscene it can play in place, then yield to the ordinary packing cue.
            .replace("landingCheck:\n", "landingCheck:\njump checkDock equal knewReef 1\nset found 1\njump stable always 0 0\ncheckDock:\n")
            .replace("Wait. We need to take the core\\nat the bridge with us.", "For the bridge lesson, take\\nthe eastern core north.")
            .replace("等等。桥头那座核心，\\n咱们得一起带过去。", "想试试移动核心吗？\\n带桥头这座去北岸吧。"));

        sign(257, 178, 255, 95, "[#8abcd1]南堤[]\n沿海面向东飞往隔离岛，按下西舱北侧的开关。\n全岛开放后可将桥头核心移到北岸，西侧核心留作重生点。");
        sign(311, 119, 298, 123, "[#ffad73]B1  双路发货[]\n左侧送铜，右侧送铅。到东仓查看装卸器的筛选。");
        sign(379, 98, 378, 101, "[#4fb648]同化[]\n铜墙外形未变，所属阵营已经改变。比较两侧的矿层和墙体标记。");
        sign(379, 98, 379, 115, "[#83d981]F1  同化对照[]\n按左侧开关。左舱保持原样，右舱接触活化晶。\n观察 8 秒。再按可中止或复位。");
        sign(379, 98, 395, 132, "[#8abcd1]F  隔离岛[]\n西舱观察矿层和建筑同化，东舱比较凋零前后的生命值。两舱独立运行。");
        sign(415, 98, 414, 101, "[#ffb6c1]凋零[]\n比较两个样本在第一秒受到的损伤。");
        sign(415, 98, 415, 115, "[#ffb6c1]F2  凋零对照[]\n按左侧开关。只对右侧样本施加短暂凋零。\n首秒读数保留到第 10 秒。再按可中止或复位。");
        for (int x : new int[]{378, 414}) {
            var button = world.build(x, 115);
            if (button != null && button.block == Blocks.switchBlock) button.enabled = false;
        }

        rules.winWave = 0;
        rules.infiniteResources = rules.teams.get(Team.sharded).cheat = false;
        rules.waves = rules.waveTimer = rules.attackMode = false;
        rules.disableWorldProcessors = false;
        rules.worldProcessorPlayerLink = true;
        rules.deconstructRefundMultiplier = 0f;
        rules.tags.put(layout, "1");
        return removed;
    }

    static void edit(int x, int y, UnaryOperator<String> change) {
        if (world.build(x, y) instanceof LogicBuild logic && logic.block == Blocks.worldProcessor) {
            String updated = change.apply(logic.code.replace("\r\n", "\n"));
            if (!updated.equals(logic.code)) logic.updateCode(updated);
        }
    }

    static void sign(int mx, int my, int x, int y, String value) {
        if (world.build(x, y) instanceof MessageBuild message && message.team == Team.sharded) {
            message.message.setLength(0);
            message.message.append(value);
        }
        edit(mx, my, code -> {
            int slot = code.indexOf("set spec " + (x * 1000 + y) + "0105\n");
            if (slot < 0) return code;
            int start = code.indexOf("set param \"", slot), end = code.indexOf("\nop add resume", slot);
            if (start < 0 || end < start) return code;
            return code.substring(0, start) + "set param \"" + value.replace("\n", "\\n") + "\"" + code.substring(end);
        });
    }
}
