# 原子物态 · Atomic States (Native Mod)

《原子物态》原生 Mindustry Java + JSON Mod（目标版本 Mindustry `v160.8`，由原 DataPatcher 内容包 `AtomicStates` 迁移升级）。

## 项目结构

- `mod.hjson`：Mod 元信息与 Java 入口声明（`name: "atomic-states"`，`main: "atomicstates.AtomicStatesMod"`）。
- `src/atomicstates/`：Java 源码（阶段一包含主入口与原版补丁加载器；阶段二起承接纠缠物流、多诺莉安生态、MCV、反导、辐射等原生机制）。
- `assets/content/`：全量迁移并适配为 `atomic-states-` 命名空间的方块、物品、液体、状态、单位与天气 JSON 定义。
- `assets/bundles/`：中英文 i18n 本地化包。
- `assets/patches/`：原 DP 对原版方块/单位的扩展补丁（运行时由 `VanillaPatchLoader` 通过 `DataPatcher` 自动应用）。
- `assets/sprites/`、`assets/sounds/`：贴图与音效资源（已去除旧版 `generated/` 过期缓存，由游戏原生打包生成）。
- `test/atomicstates/HeadlessModVerify.java`：基于本地 Mindustry v160.8 的无头 Mod 加载与校验测试。

## 构建与校验

需要 JDK 17（本地可使用 Gradle 8.14.6 Wrapper）：

```powershell
# 编译并打包 build/libs/AtomicStatesMod.jar
.\gradlew.bat jar

# 使用 Mindustry v160.8 无头加载校验全部内容与补丁
.\gradlew.bat verifyMod
```

生成的 `build/libs/AtomicStatesMod.jar` 可直接放入 Mindustry 的 `mods/` 目录加载。
