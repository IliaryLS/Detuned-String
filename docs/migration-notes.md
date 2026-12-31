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
