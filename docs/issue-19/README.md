# 远洋派遣与队伍管理

[失准弦 #19](https://github.com/IliaryLS/Detuned-String/issues/19) 第一阶段，基于 Mindustry v160.8。可以在单机战役里试编队和选点。**保存计划不会让舰船离开地图。** 切换区块、退出或读档会清除计划。

## 从基地派遣

1. 在克罗多有己方固定核心的地表区块进入指挥模式。框选舰船，点单位命令下方的「派遣」。
2. 暂时允许潮痕、潮汐、潮涌、潮极和潮界远洋。混选时，原版舰艇、黑藻、蓝藻、舰载机和陆上 MCV 都不编入新队。只有不符合条件的单位时，面板不显示「派遣」。
3. 拖动星球，点选海域或已解锁的主线区块。点出发地和目的地旁的图标可将视角转回对应区块。核对勾选的舰船和首站后点「保存计划」。点面板右上角的叉放弃本次编辑。

![混选七艘船，右下方显示派遣](dispatch.png)

示例从碎月群岛出发。七艘船中有五艘可以派遣，受损的潮痕剩余 205.2 / 360 生命。目标是 86 号区块，途中 40 号海域尚未探索，首站为 40。金色标出起点和首站，蓝色标出目标。

![航线经过 40 号海域抵达 86 号区块](route.png)

## 从星图管理

打开原版星图，点克罗多上方的「队伍管理」。左右箭头切换舰队，点舰船行切换勾选，数量旁的勾可全选或清空。每艘船用当前世界的单位编号区分，血条读取场上实体。

- 全选后另点目标，保存即可改派整队。只勾选一部分时，点「拆分为新舰队」将勾选的船分出，原舰队保留编号和目标。
- 混选时优先用未编队的船建队。若可派遣的船都已编队，打开选区内第一艘已编队舰船的队伍，仅勾选该队在框内的成员。点「解散舰队」后，原成员可以重新编队。
- 再次打开面板时，已阵亡、易主、被玩家或逻辑接管、进入载荷等已无法指挥的舰船会被移出。空队自动移除。

![原版星图的队伍管理入口](management.png)

![留下受损的潮痕，勾选四艘舰船另编一队](split.png)

## 接入点与限制

| 位置 | 实测与实现 |
| --- | --- |
| [指挥面板](../../src/detunedstring/world/command/BuildingCommandPanel.java) | 读取原版 `selectedUnits`。派遣是一次打开选图界面的操作，沿用单位当前的 AI、队列和姿态。建筑混选继续使用原有建筑行。 |
| [队伍管理](../../src/detunedstring/ui/FleetDialog.java) | 仅在原版星图 `look` 模式显示入口。v160.8 的 [`showSelect`](https://github.com/Anuken/Mindustry/blob/v160.8/core/src/mindustry/ui/dialogs/PlanetDialog.java#L376-L434) 只允许同星球已有基地，[原版双击](https://github.com/Anuken/Mindustry/blob/v160.8/core/src/mindustry/ui/dialogs/PlanetDialog.java#L625-L644) 可能直接进入发射流程。 |
| [派遣星图](../../src/detunedstring/ui/FleetMap.java) | 用独立的 `PlanetParams` 和点选监听器调用原版 `PlanetRenderer`、`Planet.getSector`。不改写原版星图的选择、监听器、加速器目标或编号区块发射开关。 |
| [航线](../../src/detunedstring/world/campaign/SeaChart.java) | 沿真实邻边按最少段数搜路。地表有 80 个六边形、12 个五边形。92 号枢纽没有地表邻边。锁定主线不能选取或借道，已解锁且未建基地的主线只可作为终点。 |
| [编队](../../src/detunedstring/world/campaign/FleetPlans.java) | 保存前重查区块、阵营、指挥权、单位引用、编号、编队归属与目标。不接管实体，不扣物资，不修改核心、主线进度和通行权。未增加存档字段或网络消息。 |

普通区块暂用克罗多地形数据的中心点海拔估计水陆。中心在海平面或以下即可预览，实际地图未必全是水。[现有生成器](../../src/detunedstring/world/planet/TideworldPlanetGenerator.java) 还会铺设中心陆地和发射核心。后续接入遭遇战时需单独处理纯水生成、无核心控制和判负。

航线可以读取独立的已通行集合。当前游戏传入空集，只有测试注入已通行海域。实际出界、先行出发、航行时间、伏击、撤退、跨区块持久化和通行权结算均留待后续阶段。

## 复验

```powershell
.\gradlew.bat verifyMod testFleetPlans --offline
.\gradlew.bat testFleetUi testFleetUiEn "-PmindustryClientJar=D:/Games/Mindustry.jar" --offline
```

- [无头测试](../../test/detunedstring/FleetPlanTest.java) 加载实际内容，覆盖远洋名单、跨队拒绝、重复提交、拆分、改派、解散及真实 `.msav` 重载。路径 41 → 40 → 86 → 10 中，将 40 标为已通行后，首站由 40 变为 86。
- [桌面测试](../../test-client/detunedstring/FleetUiTest.java) 在独立配置中生成测试海岸，挂接碎月群岛区块。使用原版矩形选区查询，向实际控件和星球投影坐标发送点击。覆盖锁定主线、双击海域、全选、拆分、取消改派、部分重选和解散。中文 1440×900 与英文 1088×680 的截图分别保存在 `build/fleet-ui/` 和 `build/fleet-ui-en/`。
- 联机时隐藏入口。未进行多人实机、移动设备或旧版战役档派遣验收。
