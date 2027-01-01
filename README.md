# 失准弦 · Detuned String

《潮汐纪元》世界观下的硬物理与工业扩展原生 Mindustry Mod（目标版本 Mindustry `v160.8`，由原《原子物态》DataPatcher V3.31 内容包迁移升级，基线 `origin/main` `148a853`）。

## 项目结构

- `mod.hjson`：Mod 元信息与 Java 入口声明（`name: "detuned-string"`，`main: "detunedstring.DetunedStringMod"`）。
- `src/detunedstring/`：Java 源码（阶段一包含主入口与原版补丁加载器；阶段二起承接纠缠物流、多诺莉安生态、MCV、反导、恒存城/辐射事件等原生机制）。
- `assets/content/`：全量迁移并适配为 `detuned-string-` 命名空间的方块、物品、液体、状态、单位与天气 JSON 定义（共 141 项）。
- `assets/bundles/`：中英文 i18n 本地化包。
- `assets/patches/`：原 DP 对原版方块/单位的扩展补丁（共 6 份，运行时由 `VanillaPatchLoader` 通过 `DataPatcher` 自动应用）。
- `assets/sprites/`、`assets/sounds/`：贴图（681 张非缓存源图）与音效（16 条）资源，不含旧版 `generated/` 过期缓存，由游戏原生管线打包生成。
- `docs/legacy-wp-scripts/`：归档自 `AtomicStates` `origin/main:scripts/` 的世界处理器脚本，供阶段二原生 Java 化参考。
- `test/detunedstring/HeadlessModVerify.java`：基于本地 Mindustry v160.8 的无头 Mod 加载与校验测试。

## 构建与校验

需要 JDK 17（本地使用 Gradle 8.14.6 Wrapper）：

```powershell
# 编译并打包 build/libs/DetunedString.jar
.\gradlew.bat jar

# 使用 Mindustry v160.8 无头加载校验全部内容、补丁与贴图打包
.\gradlew.bat clean verifyMod --offline --no-daemon
```

生成的 `build/libs/DetunedString.jar` 可直接放入 Mindustry 的 `mods/` 目录加载。

## 水域交互和空中雷达

在「设置 → 光影」切换水面反射。用专精化重构厂将 Retusa 升级为黑藻，选中后在深水开启「潜航」，再按一次上浮。潮痕能用声呐发现潜艇。掠影巡航时由空中或地面雷达按队伍探测。详见[操作、强度配置、实机录像与联机验证](docs/issue-4/README.md)。
