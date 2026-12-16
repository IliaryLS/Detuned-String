# 原子物态 Mod 开发约定

- 项目为 Mindustry `v160.8` 原生 Java + JSON 混合 Mod，Mod ID 为 `atomic-states`。
- 贴图风格与尺寸/光照/45° 规则继续遵循 `docs/art-style-contract.md`。
- 不在 `assets/sprites/` 下存放 `generated/` 过期缓存，由 Mindustry 原生图标/描边管线生成。
- 每次改动后运行 `.\gradlew.bat verifyMod`，确保 `AtomicStatesMod.jar` 编译通过且全部 JSON 内容、贴图、原版补丁在 Mindustry v160.8 无头环境下 0 报错加载。
- 阶段二起将 `docs/legacy-wp-scripts/` 中的 5 套世界处理器机制逐步迁移为 `src/atomicstates/` 下的原生 Java 类。
