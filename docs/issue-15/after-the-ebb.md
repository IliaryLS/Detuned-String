# 退潮以后　第二章

[主线任务 #15](https://github.com/IliaryLS/Detuned-String/issues/15) 从[碎月群岛](README.md)接到克罗多 15 号区块。南堤与隔离岛之间可以直接飞行。新局唯一必做的是 F1。已经登陆过旧图的存档在载入时开放全岛和蚀月沙洲，可补做实验。

## 从南堤到隔离岛

跟随核心机旁的箭头向东飞。上方按钮显示下一步和距离。点开可定位，飞到西舱北侧开关 12 格内即可操作。队友可以接手，中途离开不影响计时。

舰队先行登陆时保留海岸通道。没有核心和可操控单位时，可在 RTS 视角远程操作 F1。普通舰队完成实验后仍需发射核心或派入水上 MCV 才能占领。等待期间可以存档离开。

| 位置 | 操作 | 观察结果 |
| --- | --- | --- |
| F1 西舱 (378, 115) | 按一次开关。再次按下可中止或复位 | 两侧起初都是铜矿与铜墙。第 2 秒右舱接触活化晶，第 4 秒出现多诺晶，第 6 秒铜墙改变归属，第 8 秒核对样本并保留结果 |
| F2 东舱 (414, 115) | 独立开关，可选 | 右侧晶种短暂凋零。首秒读数保留到第 10 秒，可提前复位 |

[实验](../../src/detunedstring/world/campaign/EbbExperiment.java)使用隔离的样本模型和原生贴图，铜墙与野外同化共用伤害计算。试验格不产生可开采矿物、可摧毁墙体或活体单位。开关和起始刻由主机保存。只有首次确认 F1 才结算任务。右舱变化与旧海图上采样点的记录吻合，玩家可立即前往蚀月沙洲。

## 留在岛上实习

[导航](../../src/detunedstring/ui/EbbGuide.java)可随时停止和重选。完整路线按现场设备和携带的物品给出下一步。西侧核心留作重生点，桥头练习车丢失且原址空闲时，约 6 秒后补回初代核心。

1. 把桥头核心从 (248, 92) 搬到 (248, 162)。向浓缩机投入 24 份钍，在西侧缺口放热交换器。
2. 在 (195, 201) 补巨浪合金墙，从西翼北箱取 3 份多诺晶，再从东翼北箱取 1 份銰，送入旧站东侧熔炉。
3. 在 (190, 241) 补朝北的脉冲导管。把巨浪合金送入淬相炉。北箱收集万象合金，东南备件箱可补足用量。
4. 带回 4 份万象合金，备好 8 份巨浪合金。将声子传输机朝北放在 (248, 176)，看北罐进汽，回南堤听「礁石」尾声。

六区分别为 A 热能工程、B 纠缠物流、C 材料防御、D 试射岬、E 机库与船坞、F 隔离岛。可以直接去任一区。喻晓暮的头像、对白、施工虚影与现场仪表仍由地图脚本提供，通信系统迁移另由 [#17](https://github.com/IliaryLS/Detuned-String/issues/17) 跟进。

[物资改造](../../src/detunedstring/world/campaign/EbbSupplies.java)移除 23 个物品源、28 个液体源、29 个电力源、8 个载荷源、3 个电力节点与 9 个销毁器，同时清除维护清单里的重建条目。教学仓、储液罐和电池预装有限物资。机库首次靠近时装入一批练习载荷。12 处维护台保留，复位不补货，拆除不返料。练习设施和改装所需的临时许可离开地图时撤回。

## 重建和验证

在仓库根目录使用 PowerShell。重建时从改版前的测试底图开始，只取第二章输出。

```powershell
New-Item -ItemType Directory -Force -Path build/ebb-input
Copy-Item -Path assets/maps/*.msav -Destination build/ebb-input
Copy-Item -LiteralPath test/fixtures/after-the-ebb-before-15.msav -Destination build/ebb-input/after-the-ebb.msav
.\gradlew.bat migrateCampaignMaps "-PcampaignInputDir=build/ebb-input" "-PcampaignOutputDir=build/ebb-output"
Copy-Item -LiteralPath build/ebb-output/after-the-ebb.msav -Destination assets/maps/after-the-ebb.msav
.\gradlew.bat verifyMod checkMod
.\gradlew.bat testClientUi testEbbUi "-PmindustryClientJar=$env:MINDUSTRY_CLIENT_JAR"
```

[无头回归](../../test/detunedstring/EbbMissionTest.java)覆盖地图清单、实验、存读档、一次性占领、移动核心、生产设备与维护台。[桌面回归](../../test-client/detunedstring/EbbUiTest.java)需要 v160.8 客户端，使用隔离档案，截图保存在 `build/ebb-ui/`。
