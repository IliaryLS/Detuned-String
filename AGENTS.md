# 失准弦 · Detuned String 开发约定

- 项目为 Mindustry `v160.8` 原生 Java + JSON 混合 Mod，Mod ID 为 `detuned-string`，主类 `detunedstring.DetunedStringMod`。
- 贴图风格与尺寸/光照/45° 规则继续遵循 `docs/art-style-contract.md`。
- 游戏内文案遵循 `docs/writing-style-contract.md`。机制迁移参照 `docs/modding-contract.md`。
- 不在 `assets/sprites/` 下存放 `generated/` 过期缓存，由 Mindustry 原生图标/描边管线生成。
- 每次改动后运行 `.\gradlew.bat verifyMod`，确保 `DetunedString.jar` 编译通过且全部 JSON 内容、贴图、原版补丁在 Mindustry v160.8 无头环境下 0 报错加载。
- 阶段二起将 `docs/legacy-wp-scripts/` 中的世界处理器机制逐步迁移为 `src/detunedstring/` 下的原生 Java 类。
