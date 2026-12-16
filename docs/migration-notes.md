# DataPatcher → 原生 Mod 迁移说明

## 命名空间与资源路径变化

- 原 DataPatcher 固定使用 `dp-` 前缀；原生 Mod 使用 `mod.hjson` 中的 `name: "atomic-states"`，对应 `atomic-states-` 前缀。
- 所有 `assets/content/**/*.json`、`assets/bundles/*.properties`、`assets/patches/*.json` 中的小写 `dp-` 引用均已迁移为 `atomic-states-`（保留大写 `"DP-原子物态"` 署名文案）。
- `assets/sprites/generated/` 已移除，不再随 Mod 打包旧版缓存，由 Mindustry 原生图标与描边管线在加载时统一生成。
- `assets/patches/*.json`（2 份原版方块/单位扩展补丁）由 `VanillaPatchLoader` 在 `EventType.ContentInitEvent` 触发时通过 `DataPatcher` 自动应用。

## 阶段二规划（世处原生 Java 化）

`docs/legacy-wp-scripts/` 已归档原 DP 的 5 套世界处理器脚本供阶段二逐项原生 Java 化：
1. `entangle-logistics-wp.mlog` → 纠缠物流网络（`EntangleAnchor` / `EntangleController` / `EntangleVault` / `OperatorSynthesizer`）
2. `doralia-ecology-wp.mlog` → 多诺莉安泰伯利亚生态（矿脉扩散、晶芽感染、同化换队）
3. `mcv-core-wp.mlog` → MCV 基地车变形核心
4. `scathe-antimissile-wp.mlog` → 反导拦截系统
5. `radiation-sickness-wp.mlog` → 辐射生态与活化多诺晶爆发事件
