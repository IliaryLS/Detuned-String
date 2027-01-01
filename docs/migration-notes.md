# DataPatcher → 原生 Mod 迁移说明（失准弦 · Detuned String）

## 命名空间与基线变化

- 项目由 `AtomicStatesMod`（`atomic-states`）重命名升级为 **失准弦 · Detuned String**（目录 `D:\Develop\DetunedString`，Mod ID `detuned-string`，主类 `detunedstring.DetunedStringMod`，输出产物 `build/libs/DetunedString.jar`）。
- 内容基线同步至原仓库 `AtomicStates` 的 `origin/main`（`148a853`，V3.31+ / PR #296）：
  - 141 个内容 JSON：74 方块（已移除旧 DP 占位提示块 `AtomicStates`）、5 物品、2 液体、15 状态、44 单位、1 天气。
  - 6 份原版扩展补丁（`assets/patches/*.json`）。
  - 681 张非缓存贴图（覆盖根目录、`blocks/environment/`、`blocks/props/`），彻底排除 `sprites/generated/` 与旧 `AtomicStates.png`。
  - 16 条音效（15 `.ogg` + `sonar.mp3`，保留原 `as-*` 与 `sonar` 文件名及引用）。
  - 2 份中英文双语包（`assets/bundles/*.properties`）。
  - 83 份旧版世处脚本（归档于 `docs/legacy-wp-scripts/`）。
- 原 DataPatcher 固定使用 `dp-` 前缀；迁移时统一将小写 `dp-`（正则 `(?<![A-Za-z0-9_])dp-(?=[A-Za-z0-9])`）重写为 `detuned-string-`，保留 `as-*` 音效名。
- 已移除所有内容 JSON 顶层冗余的旧 DataPatcher `"credit"` 字段（共 114 个文件），由 Mindustry 原生 Mod 归属显示替代。
- 已移除旧 DP 的 `AtomicStates` 占位块与双语文案，并清理双语包中残留的“世处依赖 / 世处可选 / DP”提示语。
- `assets/patches/*.json` 由 `VanillaPatchLoader` 在 `EventType.ContentInitEvent` 触发时通过 `DataPatcher` 自动应用。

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
  - `EntangleAnchorBlock` / `EntangleVaultBlock`（继承 `StorageBlock`）：通过 `add()`/`remove()` 与 `changeTeam(Team)` 钩子实时维护队伍索引，支持核心合并判断（`linkedCore != null`）及状态菱形绘制。
  - `EntangleVaultBlock` 跨 Mod 与存档安全：使用 `ObjectSet<Item>`（`sampledItems` / `activeItems`）替代 `long` 64 位位掩码，避免与大型 Mod 同装时总物品数超过 64 导致失效；存档序列化（`version = 1`）按物品 `name` 读写，免疫 Mod 加载顺序或 `item.id` 漂移。
  - `EntangleNetwork`：全 256 队伍 20 Hz 调度，无世界单元及 96/208 建筑上限；完整保留 Pass 1（普通锚点 >30 → 普通仓库 100→200 / 通配符采样→消耗→激活批量→禁用重置 → 兜底核心回收并保留 30 算子与开关阻断）、Pass 2（核心锚点 → 普通仓库双倍算子消耗）、Pass 3 状态指示与 `Call.setItem` 联机同步；使用 `ObjectSet<Item>` 存储卸载器过滤集。
  - `OperatorSynthesizerBlock`（继承 `GenericCrafter`）：保留 Track A 对数被动算力（禁用紧邻同阵营处理器）与 Track B 61 槽迷你区块链 PoW（紧邻 `MemoryCell`，正确解奖励 `+8` 算子）双轨逻辑与 `MessageBlock` 指南文本填充。
- **验证覆盖**：`EntangleBehaviorTest`（`./gradlew.bat testEntangle`）覆盖全部 6 项无头行为测试（普通定向传输与 30/31 阈值、通配符采样/批量/重置、核心回收与 30 算子保留/开关阻断、核心锚点双倍算子消耗与禁止核心↔核心、算子合成器双轨独立验证、仓库按物品名存档读档），并通过 `verifyMod` 全量校验（141 项内容、6 份补丁 0 错误、681 张贴图）。无头测试不等同于桌面客户端渲染与实机联机验收。

### 已完成：MCV 基地车变形核心原生 Java 化

- **替换脚本**：`mcv-core-wp.mlog` 与 `mcv-display-wp.mlog`（不再依赖世界单元、爆炸碾压与私有用例标记）。
- **核心类与指令**：
  - `detunedstring.ai.McvDeployCommand` / `McvDeployAI`：注册专用 RTS 指令 `detuned-string-mcv-deploy`（展开核心 / Deploy Core），挂接至 `aleph`、`bet`、`gimel`；支持原地展开或驶入目标点 3 格范围内蓄力展开。
  - `detunedstring.world.mcv.McvSystem`：全 256 队伍支持；使用 `ObjectIntMap<Item>` 保存打包核心时的溢出物资（不受 64 物品限制），并在重新展开核心或定时回收时自动补回；默认 `keepLastCores = 1` 防止打包最后一座核心；保留手控接管蓄力收起（0.5s）/展开（1.0s）及地形/建筑/敌方非实心建筑/地面单位占位检测（允许浅水与友方非实心传送带）。
  - `detunedstring.graphics.McvFx`：提供原生 `packEffect` / `deployEffect`（无头服务端通过 `Call.effect` 广播）、展开占地预览框与蓄力进度环。
- **单位配置调整**：`aleph.json`、`bet.json`、`gimel.json` 加入 `"detuned-string-mcv-deploy"` 指令、原生 `crushDamage`（2.5 / 4.0 / 6.0），并设置 `"useUnitCap": false` 防止满人口打包核心时 MCV 被单位上限直接销毁。
- **验证覆盖**：`McvBehaviorTest`（`./gradlew.bat testMcv`）覆盖全部 6 项无头行为测试（指令注册、保底核心保护与血量/溢出物资守恒、原地 CommandAI 展开与库存恢复、地形/障碍/敌方建筑/单位占位检测、远距 6 格移动展开、三阶核心双向往返），并同步通过 `verifyMod` 与 `testEntangle`。无头测试不等同于桌面客户端渲染与实机联机验收。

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

## 水域交互与空中雷达

[水域交互与空中雷达 #4](issue-4/README.md) 记录舰船与落水飞机沉没、波纹传播、航迹、岸边倒影、黑藻潜航和掠影分队探测的实现、旧档处理与实测范围。
