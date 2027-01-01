# 失准弦 · Mod 化契约

在 [GitHub Issue #5](https://github.com/IliaryLS/Detuned-String/issues/5) 讨论修订。迁移现状见[迁移说明](migration-notes.md)。

## 适用范围

失准弦以 Mindustry `v160.8` 为运行基线，使用原子物态的内容和玩法作为迁移依据。每迁移一项机制，都要能回答三个问题。原来由谁结算，迁移后谁拥有状态，怎样证明玩家看到的行为与约定一致？

默认保留原有配方、数值、目标选择、队伍边界和资源守恒。明确要求重做的机制单独记录差异、操作方式和回归用例。例如纠缠物流改成逐刻匹配，跃迁门改成双向配对并按载荷面积收费。世界处理器的槽位、轮询周期和模拟实体只在承担明确玩法时保留。

## 对照 NewHorizon 的取舍

对照固定在 NewHorizonMod 的 `1bf68582e1`，只参考代码组织和生命周期。失准弦保留 Java + JSON 混合结构及自己的素材。

| 参考实现 | 失准弦的约定 |
| --- | --- |
| [入口与加载顺序](https://github.com/Yuria-Shikibe/NewHorizonMod/blob/1bf68582e1d80158741569f93ffe542e0899853a/src/newhorizon/NewHorizon.java#L281-L351) 和 [实体注册](https://github.com/Yuria-Shikibe/NewHorizonMod/blob/1bf68582e1d80158741569f93ffe542e0899853a/src/newhorizon/expand/entities/EntityRegister.java#L71-L79) | 在 `DetunedStringMod.loadContent` 先注册实体、类型和命令。客户端和服务端按相同顺序注册实体及联网特效，避免首次绘制决定编号。 |
| [物流内容声明](https://github.com/Yuria-Shikibe/NewHorizonMod/blob/1bf68582e1d80158741569f93ffe542e0899853a/src/newhorizon/content/blocks/DistributionBlock.java#L417-L437) 与 [节点行为和配置](https://github.com/Yuria-Shikibe/NewHorizonMod/blob/1bf68582e1d80158741569f93ffe542e0899853a/src/newhorizon/expand/block/distribution/delivery/CargoDeliveryNode.java#L35-L92) | 配方、尺寸、基础参数放入 `assets/content`。单体行为放入方块与建筑类，跨节点调度放入对应世界系统。配置可保存、可同步、可清空。 |
| [世界服务和渲染初始化](https://github.com/Yuria-Shikibe/NewHorizonMod/blob/1bf68582e1d80158741569f93ffe542e0899853a/src/newhorizon/NHVars.java#L24-L47) | 无头端能独立运行世界逻辑。HUD、贴图、着色器、镜头和帧缓冲只在有图形环境的客户端使用。 |
| [网络调用](https://github.com/Yuria-Shikibe/NewHorizonMod/blob/1bf68582e1d80158741569f93ffe542e0899853a/src/newhorizon/expand/net/NHCall.java#L38-L53) 与 [后处理](https://github.com/Yuria-Shikibe/NewHorizonMod/blob/1bf68582e1d80158741569f93ffe542e0899853a/src/newhorizon/content/NHPostProcess.java#L367-L377) | 优先使用原版配置、命令和同步接口。原版补丁、科技树挂接和命令能力在内容就绪后集中处理，避免重复修改。 |

## 实现约定

1. **标识与兼容性**　保持 Mod ID `detuned-string` 和既有内容名稳定。新增 JSON 类型使用有命名空间的 `ClassMap` 键。注册顺序与建造菜单排序分离。改名时提供旧地图、蓝图、脚本和存档引用的迁移办法。原版改动集中在 `assets/patches`，列清影响的对象和字段。
2. **机制归属**　每项机制只有一个结算入口。迁移前记录 DP 定义、旧世处脚本和地图例外。迁移后停用对应的模拟器，保留地图剧情及专用规则。归档脚本留在 `docs/legacy-wp-scripts` 供复查。
3. **世界与存档**　建筑创建、拆除、换队、入载荷、释放和重载都要考虑索引变化。读档用最终队伍重建索引，切图清空旧引用。持久化稳定名称和位置，跨版本读写使用版本号。说明未完成的生产、传送、控制命令和库存如何恢复或取消。
4. **权威与联机**　服务端或单机验证下令者、阵营、目标、尺寸、资源与占用。成功才结算一次，失败不误扣、不复制、不丢失。客户端只提交意图并显示同步结果。延时动作完成前复查，离线、易主、禁用和目标消失均有明确处理。
5. **操作与逻辑**　优先接入原版建筑配置、单位命令、RTS 选择、状态条和逻辑传感器。明确混选、重复点击、取消、手动接管及处理器优先级。面板、百科与中英文文案使用相同单位。读数来自实际结算参数。
6. **画面与性能**　遵循 `docs/art-style-contract.md`。源贴图由原版图标和描边管线处理，不打包 `sprites/generated`。渲染遵守战争迷雾与玩家视角，按可见范围工作，切图或退出时释放资源。大规模网络以事件维护索引，避免每刻遍历整张地图。

## 每项迁移随附的验收清单

- [ ] 标出原子物态版本、对应资源或脚本、保持的行为、主动调整的行为及受影响的地图。
- [ ] 列出持久化状态、旧版本读取方式、服务端结算点、客户端反馈和异常回退。
- [ ] 用实际装入的 Mod 测试成功路径、边界值、中断、跨队拒绝和重复执行。涉及库存时核对总量，涉及存档时走一次真实 `.msav` 保存与重载。
- [ ] 每次改动运行 `.\gradlew.bat verifyMod`，核查 JAR、内容、贴图和原版补丁。机制变更运行 `.\gradlew.bat checkMod`，界面与渲染变更用 v160.8 桌面端运行 `testClientUi` 并附实机画面。
- [ ] 分别写明无头、桌面、多人、移动端和历史存档的实测范围，列出尚未验证的项目。

## 应用示例

[水域交互 #4](https://github.com/IliaryLS/Detuned-String/issues/4) 中，舰体沉没取代旧的 `*-sinking` 模拟，死亡结算仍由游戏处理。空军按实际落点决定是否坠海。水面反射开关只影响本机画面。潜艇的潜航、索敌和武器规则由服务端判定并随存档恢复。以上为该议题的设计要求。

## 仓库内的核对入口

- [Mod 入口](../src/detunedstring/DetunedStringMod.java) 负责注册、内容初始化及客户端事件。
- [纠缠调度](../src/detunedstring/world/blocks/entangle/EntangleNetwork.java) 展示按队伍维护索引和读档重建的方法。
- [跃迁门](../src/detunedstring/world/blocks/payloads/WarpGateBlock.java) 与[门内预览](../src/detunedstring/graphics/WarpPortal.java) 分开处理传送结算和客户端表现。
- [原生集成测试](../test/detunedstring/NativeIntegrationTest.java) 覆盖原版指令与存档路径。[桌面客户端测试](../test-client/detunedstring/CommandUiTest.java) 操作真实控件并保存截图。具体命令见 [README](../README.md)。
