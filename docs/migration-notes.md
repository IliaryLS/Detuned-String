# DataPatcher → 原生 Mod 迁移说明（失准弦 · Detuned String）

迁移依据见 [Mod 化契约](modding-contract.md) 和 [Issue #5](https://github.com/IliaryLS/Detuned-String/issues/5)。

[水域交互与空中雷达 #4](issue-4/README.md) 记录舰船与落水飞机沉没、波纹传播、航迹、岸边倒影、黑藻潜航和掠影分队探测的实现、旧档处理与实测范围。

## 命名空间与基线变化

- 项目由 `AtomicStatesMod`（`atomic-states`）重命名升级为 **失准弦 · Detuned String**（目录 `D:\Develop\DetunedString`，Mod ID `detuned-string`，主类 `detunedstring.DetunedStringMod`，输出产物 `build/libs/DetunedString.jar`）。
- 内容基线同步至原仓库 `AtomicStates` 的 `origin/main`（`148a853`，V3.31+ / PR #296）：
  - 现有 153 个内容 JSON，含 78 方块、11 物品、2 液体、16 状态、45 单位、1 天气。
  - 7 份原版扩展补丁（`assets/patches/*.json`）。
  - 722 张非缓存贴图，排除 `sprites/generated/`。其中 `sprites/ui/mcv-deploy.png` 和 `sprites/ui/mcv-pack.png` 分别用于展开和收起核心。战役装饰 `campaign-emblem.png` 沿用原子物态 `148a853` 的徽标原图。
  - 16 条音效（15 `.ogg` + `sonar.mp3`，保留原 `as-*` 与 `sonar` 文件名及引用）。
  - 2 份中英文双语包（`assets/bundles/*.properties`）。
  - 83 份旧版世处脚本（归档于 `docs/legacy-wp-scripts/`）。
- 原 DataPatcher 固定使用 `dp-` 前缀；迁移时统一将小写 `dp-`（正则 `(?<![A-Za-z0-9_])dp-(?=[A-Za-z0-9])`）重写为 `detuned-string-`，保留 `as-*` 音效名。
- 已移除所有内容 JSON 顶层冗余的旧 DataPatcher `"credit"` 字段（共 114 个文件），由 Mindustry 原生 Mod 归属显示替代。
- 已移除旧 DP 的 `AtomicStates` 占位块与双语文案，并清理双语包中残留的“世处依赖 / 世处可选 / DP”提示语。
- `assets/patches/*.json` 由 `VanillaPatchLoader` 在 `EventType.ContentInitEvent` 触发时通过 `DataPatcher` 自动应用。

## 原生机制回归与战役地图

四图最初以失准弦 `8e336b7` 中的地图为输入。[碎月群岛 #15](issue-15/README.md) 移除了第一章的 5 个旧事件世处。第一章的敌方建筑和电网已写入底图，任务、出舰、停援和旧存档补奖改由 Java 处理。[退潮以后 #15](issue-15/after-the-ebb.md) 移除了自动补货和两座实验舱的 3 个世处。四图现保留 129 个处理器。

迁移器在载入世界之前转换规则与内容表中的名称，保留原有槽位，跳过旧 DP 资源区。原子物态 #14 合并的两种旧铜管对应 `copper-junction`，南堤桥头的实体徽标及恒存城标题引用对应编辑器装饰 `campaign-emblem`。该装饰保留原来 2×2 的占地和脚本链接。

重跑迁移时可以指定输入和输出目录。输入接受目前的四个英文文件名或迁移器中列出的旧文件名。默认在 `assets/maps` 读写。下面的命令把结果放入独立目录。

```powershell
.\gradlew.bat migrateCampaignMaps -PcampaignInputDir=assets/maps -PcampaignOutputDir=build/migrated --offline
```

- 战役测试逐图验证资源、初始物资、波次、天气、剧情符号与处理器数量，走默认 `World.loadSector`、`Sector.saveInfo` 和游戏存读档流程。
- 建造菜单及快捷键仅调整界面列表。原版内容 ID 保持注册顺序。未提供游戏数据的离线构建用原版方块名构造逻辑编号测试表，可通过 `-PmindustryClientJar` 指定 v160.8 客户端。
- 基地车按 `mcv-core-wp.mlog` 的顺序先取出共享库存，再拆核心，按新容量回填。溢出物资仍由车携带，展开后剩余的队伍暂存物资按物品名写入 `detuned-string-mcv-reserves` 存档区。切换展开指令需要新的蓝图坐标。
- 四张战役图将规则标签 `detuned-string-doralia-team` 设为 `4`，沿用原脚本的生态专用队。其他地图可填入预留的 1 到 255 号阵营。无标签时若绿队已被玩家或规则占用，系统从 6 号起寻找空闲阵营。矿层变化仅更新露天矿点索引。
- 算子发生器按 `entangle-operator-wp.mlog` 每 3 刻结算一次，倍率只影响单次产额。详情页按处理器的 IPS 展示常速单台产量。多台先合计 IPS，再除以 60 代入原公式。原生制导引信仅在同一目标上比较最近距离。
- `testNativeIntegration` 覆盖原版指令入口、敌方指令拒绝、蓝图确认、仓库分离与存读档、晶种重复落点、阵营隔离、产量倍率和目标切换。
- `testClientUi` 使用 v160.8 桌面客户端检查混选分行、炮台模式切换与撤销、两种收起方式的进度条与移动时序、基地车到位与展开动画、指挥面板重建及算子详情。仅选中核心时才允许点地收起并移动。混选时可主动点击收起按钮，点地仍会向单位和其他建筑下令。停火会清除原集火目标并持续阻止自动射击，玩家手动接管时保留操作权。重新读图会清空停火状态。移动端、多人联机和完整战役通关仍需实机验收。

### 星图通信记录

`CommunicationLog` 统一展示已解锁的剧情。后续条目在这里登记列表文字、进度条件和回放方法。首次播放由剧情事件处理，回放方法只重现画面和对白，不能发奖励、切时钟或重写关卡状态。隐藏记录只在解锁后出现，存档中无需再维护一份剧情进度。

### 铬矿与钇矿

编辑器保留两种矿脉原图。对局加载时，`UnsurveyedOre` 在矿点索引建立前将未探明的矿层换为同一个无掉落物的覆盖层。原版 `Tile.overlayData` 中的 1、2 分别对应铬、钇，原版存档同时保存覆盖层和编号。服务端按玩家所控单位的位置揭示八方向连通矿脉，使用原版地块同步刷新钻头和采矿索引。探明结果在当前地图上共享。

## 阶段二规划（世处原生 Java 化）

`docs/legacy-wp-scripts/` 已归档原 DP 的 83 份世界处理器脚本供阶段二逐项原生 Java 化（核心机制涵盖纠缠物流、多诺莉安泰伯利亚生态与采矿、MCV 基地车变形核心、反导拦截、辐射病事件、恒存城叙事与地貌/潮汐等）。

### 已完成：项目结构与跨 Mod 兼容性对齐（参考 New Horizon / Saturation Firepower）

- **包结构对齐 Mindustry V8 Mod 惯例**：
  - `detunedstring.DetunedStringMod`：新增 `name(String suffix)` 命名辅助方法（统一拼接 `detuned-string-` 前缀）。
  - `detunedstring.core.VanillaPatchLoader`：对 `DataPatcher.apply(...)` 增加异常捕获，避免第三方 Mod 补丁冲突中断启动。
  - `detunedstring.graphics.EntangleFx`：修正独立无头服务端（dedicated server）下 `Call.effect(...)` 的广播判断。
  - `detunedstring.world.blocks.entangle.*`：纠缠物流与算子合成器独立成包，镜像 `mindustry.world.blocks.*`。
- **命名空间与资源打包**：
  - `ClassMap.classes` 使用带 Mod 前缀的键名（`DetunedEntangleAnchor`、`DetunedEntangleVault`、`DetunedOperatorSynthesizer`），同步更新对应方块 JSON `"type"`，防止与其他 Mod 冲突。
  - `build.gradle` 的 `jar` 任务支持在根目录存在 `icon.png` 时自动打包 Mod 图标。

### 已完成：纠缠物流与算子合成器原生 Java 化

- **替换脚本**：`entangle-logistics-wp.mlog`（v0.17）与 `entangle-operator-wp.mlog`（v1.3）。
- **核心类**：
  - `EntangleNodeBlock` 共用配置和工作状态。发送节点只设置自动匹配与直连，接收仓可以多选物品。两端均可增删直连，不限制数量。旋转矩形显示工作状态，只有直连传输成功时才闪现橙紫双色细线。
  - `EntangleNetwork` 改为逐游戏刻结算，有一件货物或仅余一个空位也能传输。保留核心的 30 算子储备、开关阻断、从核心取货的双倍费用以及核心间禁运。自动调度保留卸载器需求与通配采样。明确筛选优先于采样。
  - 第 3 版节点数据按名称保存物品。旧发送端筛选字段只读取，原直连继续有效。读档后按最终队伍重建节点及反向链接索引。
  - `OperatorSynthesizerBlock`（继承 `GenericCrafter`）：保留 Track A 对数被动算力（禁用紧邻同阵营处理器）与 Track B 61 槽迷你区块链 PoW（紧邻 `MemoryCell`，正确解奖励 `+8` 算子）双轨逻辑与 `MessageBlock` 指南文本填充。
- `EntangleBehaviorTest` 和 `NativeIntegrationTest` 验证调度、物品守恒、连接与真实存读档。`testClientUi` 验证多选筛选、切回自动和实机效果。

### 用热建筑与熔毁

- `DetunedHeatReleaserBlock` 允许手动输入小数，滑块刷新不覆盖输入精度。自动模式最多追踪四段热传导器，失去下游目标时归零。
- `DetunedHeatExchanger` 沿用原子物态两种换热器的水汽配比和热量接口。原满效点 32 和 400 改作熔毁热值 T，也是自动释热的目标值。输入 H 在阈值内按 H/20 每刻产汽，超过后按 `T × (1 + ln(H/T)) / 20` 产汽。水量和蒸汽仓剩余空间限制实际转化量。逻辑读取原始热量。
- 7 种模组建筑在方块 JSON 中声明独立属性 `attributes.detuned-string-meltdown-heat`，8 种原版用热建筑在 [原版补丁](../assets/patches/patch-meltdown-heat.json) 中声明。数据库、自动供热和熔毁判定共用这一热值。其他用热建筑保留各自的效率上限。纯热源和传导器不参与熔毁。
- 输入 H 严格超过熔毁热值 T 时，基础每秒损伤为 `max(4, 最大生命值 × 0.03) × clamp((H − T) / T, 0.05, 4)`，由单机或服务端按游戏时间结算。缺水或出口堵塞不会阻止损伤。取消旧的 2% 容差和额外降速。反应堆的冷却和失稳机制保持原样。
- 熔毁损伤乘以 `max(0.1, 1 + 天气热量)`。天气热量取原版按各天气透明度加权叠加的 `heat`，扣除地图规则的固定值。熔毁判定不改变热网供热、熔毁热值和效率上限。
- [原版天气补丁](../assets/patches/patch-meltdown-heat.json) 只修改 `attrs.heat`。降雨为 −0.25，降雪为 −0.5，沙尘暴为 +0.25。[核冬天](../assets/content/weather/nuclear-winter.json) 保留 +0.5。
- 热能发电机、热能坩埚、[地热采集器](../assets/content/blocks/thermal-steamgenerator.json)和[地幔钻机](../assets/content/blocks/mantle-drill.json)各自使用 `attributes.detuned-string-min-production-multiplier` 设置最低生产倍率。前两种在[原版补丁](../assets/patches/patch-meltdown-heat.json)中配置。默认值为 0，负值按 0 处理。
- 地热采集器沿用热能蒸汽机的 ID、占地、造价和科技树位置。需要覆盖至少一格有地热的地块。输出热量为 `10 × max(最低生产倍率, min(地块热量之和, 3) + 环境热量)`。朝前方按接触宽度传热。停用即断热，逻辑可用 `@heat` 读取输出。读取旧存档时清除旧配方的进度、预热值和机内的水与临界蒸汽。
- 出热口只复用燃烧锅炉贴图边缘的接口和发光层。中间两道缝隙随产热量由原底色渐变为矿渣色，达到 30 热量时完全显色。停产即恢复底色，出热口熄灭。地图上的建造预览按地形与环境估算颜色，静态图标使用原底色。
- `HeatProduction` 先按原版合计基础倍率、地块加成和环境热量，再应用下限。默认配置下，倍率小于等于零就停产，保留进度与库存，回暖后恢复。设为 `0.25` 可让生产倍率至少达到 25%，原料、电力和出口限制仍然生效。该属性不改变天气或熔毁速度。
- 过热时仅原版裂纹发光。裂纹与夜间光照共用同一张纹理和朝向，降温后恢复普通裂纹。熔毁破裂由服务端触发。沿用原版存档格式，读档时重建用热建筑索引。回归见 `testHeatOverheat`、`testHeatUi`。

- 地幔钻机的建造倍率从 4.5 恢复为 1。建成后首次钻进需要 3.5 倍标准建造时间，进度随供电比例增长，断电或禁用时暂停。贯通后才接收临界蒸汽并启用原有热量配方。存档记录钻进比例，旧版已建成的钻机视作已贯通。

### 跃迁门

- `WarpGateBlock` 继承 `PayloadBlock`，保留原贴图。双向配对不需要引导线、炮口、后坐或飞行载荷。建筑 RTS 负责配对、换目标和清除，普通点击不打开配置面板。旧驱动器存档读取旧链接和暂存载荷，读图后校正配对。
- 预览维持优先使用电网供给，余量为折跃储能。双方门完全展开后，出发门按载荷边长向上取整后的面积扣费。空地只接收单位，普通门蓄力 180 刻，重型门 300 刻。刻度表示算子数，外侧弧线表示蓄力。镜头仅随本人折跃切换。
- 载荷传送带和装卸器从后方或两侧送入，载荷沿原版 `payVector` 移向门心。正面只出料，方向匹配时才使用已有进出口贴图。门未就绪时载荷留在上游，进料后断电则保留门内载荷，出口堵塞时不回传。存档保留进度与出料状态。移动、结算和联网快照均由服务端驱动。
- `WarpGroundGuide` 在指挥选中、悬停或蓄力时为己方空地目标绘制引导线和落点，移开入口视角仍可观察。
- 只在单位成功落到空地后清空随身物品，施加折跃损伤和 90 刻迷乱。`WarpDamageStatus` 按门心到指定落点的直线距离计算，同批共享 `min(720, 120 + round(格数 × 2))` 刻。生命倍率为 0.3，装填倍率为 0，启用原版缴械，落地时中断持续光束。状态自身不扣血。橙色断环随剩余时间淡出。回归见 `testNativeIntegration`、`testClientUi`。
- `WarpNavigation` 在单机或服务端为普通移动命令比较直达和经过一对门的预计耗时。飞行按距离，地面考虑通行性、地板速度和障碍绕行。入圈时复核两端与费用，沿用原实体和命令队列。出门后重新选路。临时入口只在本刻单位更新时使用，读档按原命令重新计算。攻击、巡逻、手动入仓和空地折跃保持原操作。
- `GroundJump` 只用于空地目标。实际进入的载荷占据中心，其他友军按距离和单位编号排序。建筑指令和主动入仓共享筛选与计价。没有选择进入载荷、改令离场、费用不足或落点不通的单位不计费。
- `WarpMissiles` 在服务端核对导弹飞行轨迹与有效敌方锁定。通过配对门时保留原实体、目标、剩余寿命与逻辑标志，重置引信的最近距离，用隐藏状态 `warp-spent` 记录本枚导弹已折跃。该标记随存档保存。
- `WarpPortal` 限定同队和迷雾视野，在独立帧缓冲中绘制目标地形、建筑与单位。出口门只绘制本体，防止循环渲染。

### 已完成：MCV 基地车变形核心原生 Java 化

- **替换脚本**：`mcv-core-wp.mlog` 与 `mcv-display-wp.mlog`（不再依赖世界单元、爆炸碾压与私有用例标记）。
- **核心类与指令**：
  - `detunedstring.ai.McvDeployCommand` / `McvDeployAI` 为 `aleph`、`bet`、`gimel` 注册 RTS 指令 `detuned-string-mcv-deploy`。基地车驶到蓝图中心并停稳后才开始蓄力，偶数边长的核心计入半格偏移。改变落点、离开中心或占地受阻会重置进度。手动驾驶保留原有的 3 格瞄准范围。
  - `detunedstring.world.mcv.McvSystem`：全 256 队伍支持；使用 `ObjectIntMap<Item>` 保存打包核心时的溢出物资（不受 64 物品限制），并在重新展开核心或定时回收时自动补回；允许收起最后一座核心；保留手控接管蓄力收起（0.5s）/展开（1.0s）及地形/建筑/敌方非实心建筑/地面单位占位检测（允许浅水与友方非实心传送带）。
  - `McvSystem.commandPack` 为每座核心记录一条收起命令。收起按钮和纯核心选中时的点地命令都蓄力 30 个游戏刻。重复点地只更新目的地。完成前保留建筑，完成时核对原建筑、队伍与解锁状态，再按当时的血量与库存收起。只有点地命令会给新车下达移动指令。读图后清空未完成的命令。
  - `McvRespawn` 为玩家建造对应核心机，耗时 180 刻。车辆不提供物品接口。`McvVictory` 在原版胜负检查与 PvP 败方清理时计入存活基地车，保留地图主动关闭结算的设置。
  - `detunedstring.graphics.McvFx` 提供原生 `packEffect` / `deployEffect`。命令展开时，蓝图逐渐显现，方框向外扩大，底部进度条同步填充。命令收起时，方框向内收缩，进度条同步缩短。联机客户端按转发的建筑命令显示收起动画，根据同步的目标和位置估算展开进度。服务端决定实际收放时机。手动驾驶保留蓄力进度环。
- **单位配置调整**：`aleph.json`、`bet.json`、`gimel.json` 加入 `"detuned-string-mcv-deploy"` 指令、原生 `crushDamage`（2.5 / 4.0 / 6.0），并设置 `"useUnitCap": false` 防止满人口打包核心时 MCV 被单位上限直接销毁。
- 只选中核心后点空地，收起完成时，最终下令的玩家会自动选中新生成的 MCV。取消选择、改选其他目标和原地收起都不会触发转选。
- 占领碎月群岛后可在初代核心下研究陆上三级基地车及独立的海上分支。初代海上核心消耗 1000 铜、800 铅和 400 钢化玻璃，可在完整的 2×2 水面建造，无需核心区。海陆核心不能互相升级。研究岛风后可收起海上核心。
- 每座已展开的陆上核心为同队在本区块提供一个海上核心建造名额。已建成的海上核心和岛风都计入已有数量，施工时预留名额，取消后归还。陆核收起或丢失只影响新建，已有岛风仍能展开。编辑器和无限资源模式免除配额。星图在区块名称下显示可建和已有数量，离线区块取最近一次保存的记录。
- 敌方没有展开的核心时，常规进攻单位会追击场上的 MCV。舰船和地面单位按地形寻路，空军在缺少原有目标时追击，RTS 电脑只给空闲战斗单位补充攻击命令。载荷内的 MCV 不作为目标。
- 初代海上核心 `core-marine` 有 1800 生命，移动形态「岛风」`breeze` 有 1100 生命。收放需要完整的 2×2 水面。岛风按海军路线航行，重生时建造蓝藻。旧存档里已展开的海上核心按原有的 160 生命上限换算。
- 初代海上核心按 2×2 水面的平均流场修正双月潮汐发电，每秒 30 至 90 电，开阔深海平均每秒 60 电，单座蓄电 3000。核心不参与尾流干扰。电量随岛风封存，展开后重新接入电网，洋流不改变岛风航速。
- 洋流发电机占地 1×1，首次登陆碎月群岛解锁。与火力发电机同价，消耗 25 铜、15 铅。开阔深海每秒 24 至 48 电，平均 36 电，浅水和小型封闭水域减产，两岸收窄的水道增产。双月潮汐决定涨退方向。同队机组沿流向干扰下游五格，正后方逐格损失 25%、20%、15%、10%、5%，多台按比例叠加。停机、拆除和断水解除干扰。
- 洋流发电机自动连接电力节点，向相邻建筑导电。敌方不会自动瞄准它，炮弹可直接穿过，爆炸仍能造成范围伤害。
- 选择建造或点选已建成的洋流发电机、亲自驾驶岛风、用展开命令选择海上核心落点时显示洋流。水下流线由蓝紫、青绿渐变到金色，箭头沿线移动。普通 RTS 框选不触发。持续波浪、倒影和流线共用局部流速，关闭水面特效仍保留选址流线和发电。
- 同队海上核心每座为每种液体提供 1000 容量。管道直接输入，收起时优先保留其余海上核心能容纳的库存，余量随岛风封存，展开后归还。
- 1×1 液体装卸器在四邻同队建筑之间每秒最多输送 120 单位液体。未设筛选时轮换可转移的液体。优先从海上核心和储罐抽取，遵循原版允许装卸核心的规则。核心和储罐只作为来源，优先向只能接收的一侧输出，可双向交换的工厂按液位比例均衡。堵塞时不扣库存。
- 核心与 MCV 按收放完成时的剩余生命比例换算，保留小数。受损的移动核心展开后，建筑会进入原版维修索引并同步血量。
- `McvBehaviorTest` 覆盖三阶陆上核心及海上核心往返、末核收放、库存、血量换算与维修、地形和占位、解锁、存档、人口上限、战争迷雾、碾压、中心对齐及中断后重新蓄力。另有电网、液体装卸器和桌面端转选回归。

### 已完成：多诺莉安泰伯利亚生态与采矿原生 Java 化

- **替换脚本**：`doralia-ecology-wp.mlog`（v2.4）与 `doralia-mining-wp.mlog`（取消原 1..6 队伍上限，改为遍历全活跃阵营）。
- **核心类**：
  - `detunedstring.world.doralia.DoraliaSystem`：
    - 日晷晶种回收（`harvestSeeds`）：回收任意阵营 `doralia-seed`，跳过深水/太空/空地板，铺设十字 5 格 `ore-doralia` 与 1 格 `activated-doralia`（默认 `Team.green`）。
    - 全局单位同化（`stepGlobalUnitAssimilation`）：濒死（≤20% HP）且带 `assimtherizing` 的非玩家、非采矿机单位转为 `doraliaTeam`（50% HP 并清除同化/腐蚀状态），豁免 `lilium`、`nelumbo`、`lycoris`。
    - 晶体生态（`stepEcology` / `stepBuildingEcology`）：拥挤度消散（1×1 孤立节点）、共振塔压制（活跃 `resonance` 将扩散降至 0.22）、治疗电弧链（8 格最多 3 跳）、敌方核心趋化、近场感染/同化、矿脉腐化与渗出、长距跃迁（6..9 格）。
    - 建筑同化与保护（`strikeBuilding`）：低血量敌方建筑被同化为 `doraliaTeam`，核心（`CoreBuild`）与共振塔（`resonance`）免疫同化。
  - `detunedstring.world.doralia.DoraliaMiningSystem`：
    - 采矿枯竭：三款晶矿采集机按 `cluster -> normal -> poor -> trace -> air` 阶梯消耗矿脉（0.5s 周期，1/16 概率）。
    - 悬停解离：晶矿采集机在 `activated-doralia` 5 格内静止悬停两次观测（`lilium-dwell`）后将晶簇解离为 `ore-doralia` 矿脉（1/8 概率）。
    - 后台矿脉再生：按地图面积与时间均匀采样升级枯竭矿脉，跳过被建筑覆盖或正被开采的格子。
  - `detunedstring.graphics.DoraliaFx`：提供原生 `assimilationWave`、`crystalPulse`（无头服务端通过 `Call.effect` 广播）及治疗弧/跃迁瞬态光束。
- **验证覆盖**：`DoraliaBehaviorTest`（`./gradlew.bat testDoralia`）覆盖全部 6 项无头行为测试（晶种十字种矿与深水跳过、全局单位同化与采矿机豁免、建筑同化与核心/共振塔免疫、采矿枯竭四阶梯队、双次观测悬停解离、矿脉再生与在采保护），并同步通过 `verifyMod`、`testEntangle` 与 `testMcv`。无头测试不等同于桌面客户端渲染与实机联机验收。

### 已完成：游隼反导拦截原生 Java 化

- **替换脚本**：`scathe-antimissile-wp.mlog`（v2.8，移除 16 炮位接管锁与 1..6 队伍上限）。
- **核心类**：`detunedstring.world.blocks.defense.PeregrineTurretBlock`（继承 `ItemTurret`，`ClassMap` 注册名 `DetunedPeregrineTurret`）。
  - 仅在装填 `Items.titanium`（对位拦截弹）且 `hasAmmo()` 时启用反导索敌；装填銰等战略弹头时不会自动对导弹开火。
  - 识别全部 7 种战略导弹：`scathe-missile`、`scathe-missile-phase`、`scathe-missile-surge`、`meridian-missile-oblivion`、`peregrine-missile-requiem`、`peregrine-missile-photolysis`、`peregrine-missile-fractal`；忽略己方导弹、超射程导弹、普通单位与反导拦截弹本身。
  - `updateTile()` 在空闲且装填钛弹时每 3 tick（20 Hz）自动扫描最近敌方战略导弹；`validateTarget()` 在目标失效、超射程或弹药清空/切换时立即失锁。
- **验证覆盖**：`AntiMissileBehaviorTest`（`./gradlew.bat testAntiMissile`）覆盖全部 4 项无头行为测试（类类型与 7 种导弹注册、最近敌方导弹锁定与忽略友方/步兵/超距目标、`validateTarget` 生命周期、銰弹头不自动反导），并同步通过 `verifyMod`、`testEntangle`、`testMcv` 与 `testDoralia`。无头测试不等同于桌面客户端渲染与实机联机验收。

### 已完成：数据驱动与可维护性重构

- **免疫同化改为原生属性判定**：`DoraliaSystem.isImmuneToAssimilation(Unit)` 不再写死 `lilium` / `nelumbo` / `lycoris` 单位名，统一读取单位原生 `immunities`（`u.isImmune(assimStatus)`）。任何在 JSON 中声明免疫 `detuned-string-assimtherizing` 的单位（包括 `resonance-crystal` 及后续新增/第三方单位）均自动豁免同化。
- **悬停解离改为声明式技能 `DoraliaDissolveAbility`**：由于 Mindustry v160.8 的 `ContentParser.unitType()` 不通过 `ClassMap` 解析自定义 `UnitType`，改为注册 `Ability` 子类 `detunedstring.entities.abilities.DoraliaDissolveAbility`（可配置 `range` 与 `settleSpeed`），直接在 `lilium.json`、`nelumbo.json`、`lycoris.json` 的 `"abilities"` 中声明，并补充中英文技能名。
- **采矿枯竭放开硬编码**：任何非 `doraliaTeam` 单位在开采多诺晶矿时均遵循 `cluster -> normal -> poor -> trace -> air` 阶梯枯竭。
- **游隼反导参数 JSON 化**：`PeregrineTurretBlock` 新增可配置字段 `interceptAmmo`、`interceptScanInterval`、`interceptTargetNames`（默认 7 种导弹仅作为未配置时的兜底），由 `peregrine.json` 驱动。
- **MCV 与算子合成器注册表化**：`McvSystem` 提供 `registerPair(core, unit)` 映射表；`OperatorSynthesizerBlock` 提供 `registerProcessorWeight(block, weight)` 权重表，便于后续扩展新核心或新处理器。
- **测试基础设施**：新增共享 `HeadlessTestEnv`（统一无头启动与世界重置）与聚合任务 `./gradlew.bat checkMod`（一键跑通 `verifyMod` + `testEntangle` + `testMcv` + `testDoralia` + `testAntiMissile` + `testNeutralDamage`）。

### 脆变

沿用原子物态 v3.31 的状态与互斥关系，补上[先退火再冻结的反应](https://github.com/IliaryLS/AtomicStates/issues/290)。`Embrittlement` 在内容加载完成后注册单向状态转换。退火尚未结束时受到冻结，原状态转为脆变，持续时间取本次冻结时长，生命倍率为 0.6。反向施加和免疫脆变的单位保留原版时长抵消。状态随单位存档和同步，沿用原有裂纹与碎片特效。回归见 `testEmbrittlement`。

### 已完成：武器伤害中立化属性（`DetunedWeapon.neutralDamage`）

- **核心类**：`detunedstring.type.DetunedWeapon`（继承 `Weapon`，`ClassMap` 注册名 `DetunedWeapon`），新增 JSON 布尔属性 `neutralDamage`（默认 `false`）。
- **实现方式**：开启 `neutralDamage` 时，重写 `bullet(...)` 直接向 `bullet.create(...)` 传入 `NEUTRAL_TEAM = Team.derelict`（Team 0），**全程不修改发射单位的 `unit.team`**。根弹体及其所有嵌套 `fragBullet`、`spawnBullets`、`intervalBullet` 自动继承 Team 0，对友军与敌军均造成伤害；并在单位图鉴属性栏显示 `stat.detuned-string-neutral-damage`。
- **已接入武器**：
  - `assets/content/units/meridian-missile-oblivion.json`（寂灭）Weapon #0
  - `assets/content/units/peregrine-missile-requiem.json`（镇魂曲）Weapon #0
- **验证覆盖**：`NeutralDamageBehaviorTest`（`./gradlew.bat testNeutralDamage`）覆盖全部 4 项无头行为测试（两枚核弹配置加载、镇魂曲中立伤害及子破片 Team 0 继承与友/敌建筑单位受损、寂灭中立伤害且 `unit.team` 始终保持不变、`neutralDamage=false` 保留友军免疫）。
- **不迁移项**：`radiation-sickness-wp.mlog`（辐射病世处事件）按需求跳过迁移。

### 已完成：导弹定点引信与制导引信组件

- **核心组件**（已全部注册至 `ClassMap.classes`，可按需直接在导弹与发射井 JSON 中启用）：
  - `detunedstring.entities.abilities.MissileFuseAbility`：声明式引信配置（`mode`: `"point"` 定点引信 / `"guided"` 制导引信；支持 `detonateRadius`、`armTime`、`armDistance`、`overshootFuse`、`impactFuse`、`seekRange`、`seekAir`、`seekGround`）。
  - `detunedstring.ai.DetunedMissileAI`（继承 `MissileAI`）：
    - **定点引信（`"point"`）**：锁定发射瞬间坐标（若非 `DetunedSpawnBulletType` 发射则首帧回退读取 `shooter.aimX/aimY`），无视 `impactFuse=false` 时的中间墙体，飞抵 `detonateRadius` 或过冲时触发 `unit.kill()` 引爆。
    - **制导引信（`"guided"`）**：实时追踪目标（失效时在 `seekRange` 内重新搜敌，无目标时回退至 `shooter` 实时准星或锁定点），并在武装后进入 `detonateRadius` 或过冲时引爆。
    - **出井保险**：仅在服务端/单机且同时满足 `armTime` 与 `armDistance` 后解除保险。
  - `detunedstring.entities.bullet.DetunedSpawnBulletType`（继承 `BasicBulletType`）：生成 `spawnUnit` 时将发射瞬间的 `(aimX, aimY, target)` 直接传入 `DetunedMissileAI`，避免发射后移动鼠标导致落点漂移。
- **验证覆盖**：`MissileFuseBehaviorTest`（`./gradlew.bat testMissileFuse`）覆盖全部 5 项无头行为测试（`ClassMap` 注册、定点引信锁点与飞越墙体起爆、出井保险拦截、过冲起爆、制导引信追踪移动目标起爆），并纳入 `./gradlew.bat checkMod` 一键回归（共 7 项任务、31 项行为测试全过）。

### 已完成：弹体级静默反导（`disarmMissiles`）与普通子弹拦截

- **核心组件**（已注册至 `ClassMap.classes`）：
  - `detunedstring.entities.bullet.AntiMissileSupport`：提供静默解体（`Call.unitDespawn` / `remove()`，跳过 `destroy()`/`shootOnDeath` 避免空中核爆）及蓝白拦截特效；同步支持拦截普通可击中且可吸收（`hittable && absorbable`）的敌方子弹（`eb.absorb()` 或扣减伤害）。
  - `detunedstring.entities.bullet.DetunedBulletType`（继承 `BasicBulletType`）与 `DetunedExplosionBulletType`（继承 `ExplosionBulletType`）：新增 JSON 属性 `disarmMissiles`、`interceptBullets`、`antiMissileDamageMultiplier`、`disarmRadius`、`bulletInterceptDamage`。
  - `MissileFuseAbility` / `DetunedMissileAI` 新增 `seekMissilesOnly`：制导拦截弹仅追踪 `TimedKillc` 导弹单位。
- **游隼对位拦截弹全链路升级**：
  - `peregrine.json` 钛弹切换为 `DetunedSpawnBulletType`。
  - `peregrine-missile-counterpoint.json` 移除旧 `ShieldArcAbility` 护盾顶导弹方案，改为 `DetunedMissileAI` + `MissileFuseAbility(mode="guided", seekMissilesOnly=true)` + `DetunedExplosionBulletType(disarmMissiles=true, interceptBullets=true, disarmRadius=40, antiMissileDamageMultiplier=250)`。
- **验证覆盖**：`AntiMissileBehaviorTest` 扩充至 7 项测试（新增全链路配置校验、静默解除镇魂曲核爆与 `destroy()` 对照起爆、普通可吸收敌方子弹拦截与 `absorbable=false` 保护）；`./gradlew.bat clean checkMod` 全部 7 项任务、**34 项行为测试**通过。

### 已完成：全系列导弹制导引信装配与发射井适配

- **全 5 枚导弹统一接入 `DetunedMissileAI` + `MissileFuseAbility(mode="guided", impactFuse=false)`**：
  - `peregrine-missile-counterpoint`（对位拦截弹，`seekMissilesOnly=true`）
  - `peregrine-missile-fractal`（分形，`detonateRadius=20`、`armTime=20`、`armDistance=32`、`seekRange=320`、仅对地）
  - `peregrine-missile-photolysis`（光解，`detonateRadius=20`、`armTime=20`、`armDistance=32`、`seekRange=320`、对空对地）
  - `peregrine-missile-requiem`（镇魂曲，`detonateRadius=24`、`armTime=25`、`armDistance=48`、`seekRange=360`、仅对地，加大保险距离避免中立伤害误伤发射井）
  - `meridian-missile-oblivion`（寂灭，`detonateRadius=28`、`armTime=30`、`armDistance=64`、`seekRange=400`、仅对地，加大保险距离避免中立伤害误伤发射井）
- **发射井同步切换为 `DetunedSpawnBulletType`**：
  - `peregrine.json`：钛弹（已有）、銰（光解）、多诺晶簇（分形）及晶体钍 `spawnBullets[0]`（镇魂曲）。
  - `meridian.json`：晶体钍（寂灭）。
- **验证覆盖**：`MissileFuseBehaviorTest` 新增 Test 6 校验全部 5 枚导弹加载后均挂载 `DetunedMissileAI` 与 `guided` 模式 `MissileFuseAbility`（共 35 项行为测试）。
