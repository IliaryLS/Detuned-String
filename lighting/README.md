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

- **水面反射**显示临水建筑和单位的倒影。单位倒影落在正下方，与本体同向。边缘略柔，随波起伏。
- **冰面反射**覆盖冰、红冰和冰雪。机身边缘清晰，冰面保持静止。
- **侧向阴影**让建筑、自然墙、地面单位和舰船向左下投影。建筑保留缺口和切角。空军沿用原版投影。
- **基础影长**默认 100%，可在 50% 至 150% 之间调整。勾选**影长随日照变化**后，影长随太阳能板的发电效率变化，强光缩短，弱光拉长。无需建造太阳能板。

单位转向时，倒影按每 45° 一档过渡明暗。空军保留机身涂装和队色灯。地面单位、舰船用装甲灰阶。倒影省略外挂武器和引擎光。

开启原版水面动画后，舰首和船尾会激起波纹。波纹遇岸折返，液体越黏，传播越慢、消退越快。停船后，余波继续向外传。坠海与沉没也会激起波纹。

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
.\gradlew.bat testLightingUi testLightingBoth testWaveUi testLightingPeers "-PmindustryClientJar=D:/Games/Mindustry.jar"
```

`testWaveUi` 读取实际波高，检查舰首与船尾、停船余波、岸边回波、黏度、弹体大小和爆炸范围。`testLightingUi` 检查机腹灰阶、空军涂装与翼灯、建筑轮廓和沉没效果。`testLightingBoth` 检查与本体同装时的设置和画面。`testLightingPeers` 用两个本机客户端检查光影包加入原版主机后的停火指令、伤害和沉没同步。这些测试不覆盖 Android 真机。
