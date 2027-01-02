# 失准弦 · 光影

适用于 Mindustry v160.8。只在客户端绘制光影和水面效果，可单独用于原版战役和联机。无需安装失准弦本体，服务器和其他玩家也无需安装光影包。

## 安装

在「模组 → 导入模组 → 导入文件」中选择一个 JAR，重启游戏。两个包的模组 ID 相同，只装一个。

| 文件 | 平台 |
| --- | --- |
| `DetunedStringLighting.jar` | 桌面 |
| `DetunedStringLightingUniversal.jar` | 桌面、Android |

已启用失准弦本体时，由本体绘制光影。两个模组共用设置，光影包不会重复绘制。原版联机时请禁用本体，只启用光影包。潜航、隐形和雷达机制仅随本体提供。

## 设置 → 光影

[顶部四档](../docs/issue-4/lighting-presets.png)随时可切换。

- **[原生](../docs/issue-4/lighting-vanilla.png)** 停用整套光影，恢复游戏的投影、尾迹、水圈和雨点。
- **轻量** 保留近船波纹和白沫，省去长涌浪、远处的色散波和桨流扰动。
- **均衡** 默认。两舷的斜浪和船尾的横浪持续传播。
- **精细** 加强浪形、白沫和风雨。

展开[航迹与水面](../docs/issue-4/lighting-custom.png)，可调整舰体兴波、尾波扩散、波浪色散、白沫、尾流扰动、波面受光、雨滴、风浪、长涌浪、破浪和舰首飞沫。范围为 0% 至 150%。手调后显示「自定义」，恢复默认回到均衡。

### 倒影与投影

展开[反射](../docs/issue-4/lighting-reflections.png)可单独调整水面、冰面、空军和子弹。切换档位保留这些设置。光影系统尚未优化，可能影响帧率。

- **水面反射**显示临水建筑和单位的倒影。单位倒影落在正下方，与本体同向。边缘略柔，随波起伏。船身遮住倒影。建筑按[实际轮廓](../docs/issue-4/bank-contours.png)形成水线，切角、凹口和打开的门框保留露出的水面。
- **冰面反射**覆盖冰、红冰、冰雪及所有通过 `SurfaceEffects.registerIce(...)` / `SurfaceEffects.IceFloor` 注册的冰面地板。机身与建筑壁面轮廓 1:1 清晰呈现，不受水波影响；纯冰与红冰会运行时读取实际地板变体（或 `<地板名>-ice-bands` 自定义遮罩）实现 **45° 高光带切过倒影**（自发光队色灯与引擎焰心保持穿透），冰雪保持柔和整体雾面反射。
- **冰面高光微错位**默认关闭。开启后，倒影跨过冰面 45° 高光带时产生细微的斜向晶体错位。
- **底面贴图兼容化回退**默认开启。任意空军、陆军或海军单位缺少专用 `-underside` 底面贴图时，客户端会参考原版自动描边机制自动生成偏平整底面贴图并打包入图集用于反射（同样覆盖脚本/模组令非飞行单位升空的场景）；可助推机甲（`canBoost = true`，如空辅线）在水面和冰面反射中会同步绘制动态外展脚部与盆骨贴图（支持 `<单位名>-leg-underside` / `-base-underside` 覆写与自动回退）。关闭后，无专用底面贴图的飞机只投下阴影。[开启](../docs/issue-4/compat-on.png) · [关闭](../docs/issue-4/compat-off.png)
- **子弹反射**默认开启。在水面和冰面显示[飞行中的弹体](../docs/issue-4/projectiles.png)（修正激光弹 `LaserBoltBulletType` 的真实线宽/长度）。由单位射出的弹体初始与发射者的倒影高度对齐：仅对空弹体（`collidesAir && !collidesGround`）全程保持发射单位的相对倒影偏移；可对地弹体（含空地双用）随弹体寿命平滑收拢至弹体位置。水下鱼雷和枪口火光不产生倒影。
- **建筑水影长度**默认 65%，最大为四分之一格。设为 0% 关闭建筑水影，保留冰面倒影。
- **倒影随光照变化**默认关闭。开启原版照明并勾选此项后，水面和冰面的倒影在暗处变淡，靠近[灯光](../docs/issue-4/light-unit.png)时变清晰。侧影和影长不变。
- **[光线追踪](../docs/issue-4/light-rays.png)**默认关闭。开启原版照明后，自然地形墙采用挂接原版地形墙刷新生命周期（`WorldLoadEvent` / `TileChangeEvent`）的独立 2D 欧氏距离场（SDF + 精确 DDA 解析交点），常规建筑增删改与开关门零地形重建；动态建筑采用近场加密步进与屋顶高度解析交点补偿，空中受光掩膜升级为 `1/2` 屏幕分辨率，彻底消除高空灯光掠过墙顶的同心暗弧与机身粗锯齿。[飞机](../docs/issue-4/flight-height.png)和[陆辅](../docs/issue-4/boost-height.png)升高时，机身灯光能越过矮墙，墙后的影子随之缩短。勾选「倒影随光照变化」后，水面和冰面的倒影也会跟着明暗变化。
- **[一次漫反射](../docs/issue-4/light-bounce.mp4)**默认关闭。亮处的墙面会把自身的颜色映到地面上。临水建筑靠近水线的前缘随波明暗并较快衰减，隔一格岸滩仅留极淡的岸缘波光。可独立于倒影和光线追踪开启。
- **侧向阴影**让建筑、自然墙、石块装饰物、地面单位和舰船向左下投影。[建筑柔影](../docs/issue-4/building-c.png)沿贴图轮廓展开，石块等非规则自然装饰默认按贴图边缘生成轮廓影，并开放 `SurfaceEffects.registerShadowProfile(...)` / `SurfaceEffects.ShadowBlock` 及 `<方块名>-shadow-profile` 异型投影覆写接口。空军与助推单位阴影统一按 `Layer → 高度 z` 计算位移与屋顶/墙顶高度回缩，并通过屏幕空间太阳遮挡图与 `GL_MAX` 逐恒星真遮挡合成，彻底避免墙影与飞机影或多机叠影产生重复发黑。
- **双日模式**默认关闭。开启侧向阴影后，可在原版地图上让建筑、墙体和海陆空单位投下[两道影子](../docs/issue-4/sun-twin.png)。克罗多自动跟随曜阳和潮阳。水面与冰面仍只映出一份倒影。
- **基础影长**默认 100%，可在 50% 至 150% 之间调整。**影长随太阳高度变化**默认开启，战役区块在日出、日落时影子较长。没有区块坐标的地图沿用基础影长。

地面单位、船和建筑只在接触面露出一小段倒影。飞机在水面和冰面都能映出引擎外焰和焰心。倒影里的武器随炮塔转动和后坐，机身盖住武器。光影资源目录 `lighting/assets/sprites/` 默认内置全部 22 架原版空军的专用底面贴图（可由 [generate-undersides.py](tools/generate-undersides.py) 离线复现，其余海陆空单位可在开启「底面贴图兼容化回退」时由客户端自动生成）；其他模组为空、陆、海单位提供手绘专用底面时，只需使用单位完整名称加 `-underside` 作为图集名（贴图与机身同向、同中心），镂空孔洞内的队色灯会自动按阵营透出，实体机腹自动遮住机背座舱灯。机腹柔化阴影由水面着色器统一运算，也可按需通过 `<单位完整名称>-underside-shadow` 覆写阴影分布。

### 与隐藏单位或建筑的客户端配合

在[控制设置](../docs/issue-4/lighting-keys.png)的「光影」分组绑定「切换单位光影」和「切换建筑光影」。默认均未绑定。可分别绑定到客户端的隐藏键，也可共用一个键。每次按下切换一次，按住不重复。键位可以保存，返回主菜单或清除绑定后恢复显示。

快捷键只切换本插件的效果。客户端仍控制原有单位、建筑和原生灯光。子弹反射、自然墙与天气独立。已经传开的波纹会继续衰减。客户端如果通过菜单单独隐藏对象，需手动将两边的显示状态调回一致。

## 水面交互

开阔海面有长涌浪，浅滩和岸边逐渐平静。船头劈水时会[溅起飞沫](../docs/issue-4/bow-spray.png)。浪尖翻白的强度由「破浪」控制，炮弹落水、飞机坠海和舰船沉没也会起浪。

开启原版水面动画后，舰船[匀速航行](../docs/issue-4/wave-cruise.mp4)时，浪峰持续向两舷传开。[转弯](../docs/issue-4/wave-turn.mp4)时，旧浪继续前进，浅白色泡沫沿船尾经过的弯道渐渐散开。可对比[污染深水和克罗多海水](../docs/issue-4/wave-waters.mp4)。

减速时，新激起的浪逐渐变弱。停船后，舰首波继续向前，两侧尾波向外传。[再次起步](../docs/issue-4/wave-restart.mp4)时，旧白沫在原处淡去。波纹遇岸折返，液体越黏，传播越慢、消退越快。

[阵雨](../docs/issue-4/wave-rain.mp4)落在水面，细波穿过倒影，雨停后渐渐消退。风暴中，细浪随风向变化。需开启原版天气和水面动画。

涉水、溺水和沉没都由水面传波。水洼不再冒出圆圈。岸上的飞溅和脚步声保留。

悬浮单位停在水上也会激起细浪。[多足单位踩水](../docs/issue-4/footsteps.mp4)时，波纹从落脚点扩散。舰船沉没时，波纹跟随水线移动。

飞机坠海时，[整机倒影](../docs/issue-4/air-fall-13.png)随高度降低逐渐靠近机身。[触水后](../docs/issue-4/air-contact.png)，倒影消失，碎片溅起水花。撞到陆地或建筑仍会爆炸。伤害与击杀按原版结算。

未命中的子弹落水时溅起飞沫。弹体越大、爆炸范围越广，波纹越强。拦截和空中命中不产生入水效果。关闭水面反射仍可看到航迹和沉没效果。

## 从源码构建

使用 JDK 17，在仓库根目录运行。产物位于 `build/libs/`。

```powershell
.\gradlew.bat verifyMod verifyLighting
```

`verifyLighting` 构建桌面包并检查类、着色器和语言文件。构建通用包还需安装 Android SDK 的 Build Tools 和 Platform，必要时设置 `ANDROID_HOME`。

```powershell
.\gradlew.bat lightingUniversal
```

桌面测试需要图形环境。把下方路径换成本机的 v160.8 完整桌面客户端。

```powershell
.\gradlew.bat testLightingUi testLightingBoth testLightRayUi testLightRayBoth testLightHeightUi testLightHeightBoth testLightBoostUi testLightBoostBoth testLightBounceUi testLightBounceBoth testWaveUi testWreckUi testLightingPeers "-PmindustryClientJar=D:/Games/Mindustry.jar"
```

`testWaveUi` 检查长涌浪、破浪、舰首飞沫、停船余波、起步白沫、雨点、风向、涉水、岸边回波、黏度和炮击。`testWreckUi` 检查坠海前的整机倒影和触水后的碎片。`testLightingUi` 检查环境光、单位照明、机腹涂装、建筑轮廓和双日投影。`testLightingBoth` 检查与本体同装时的设置和画面。`testLightRayUi` 和 `testLightRayBoth` 检查关门遮光、两侧补光、移动光源和原生档。`testLightHeightUi` 检查高低空投光和机身受光。`testLightBoostUi` 检查陆辅助推、降落及步态偏移。两项均有同装测试。`testLightBounceUi` 和 `testLightBounceBoth` 检查墙面反光、昼夜波光、断电、遮挡和迷雾。`testLightingPeers` 检查加入原版主机后的停火指令、伤害和沉没同步。

[桌面实测与性能记录](../docs/issue-4/README.md#复测)列出了 v160.8 的测试结果。尚未在 Android 真机上验证。
