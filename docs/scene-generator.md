# 随机场景与重放

从 Watcher 0.4.0 开始，87 个原子任务可以在游戏内按种子重新布置。不需要网络、Python、模型或外部题包。原始固定题仍可用。

## 玩家操作

只在允许改地形、清背包的专用单人考试存档内使用。初次进入主世界，在原点附近输入 `/mcu_watch enable`。按 F8，搜索基础任务 ID，选择结果，再点“随机场景”。每次点击都使用独立的新主种子。选中已安装的 `__vNN` 预置题时，“开始”重放该题，“随机场景”用对应的内置原题重新生成。加入新任务包不会自动产生新的随机生成规则。

| 命令 | 效果 |
| --- | --- |
| `/mcu_watch random mine_diamond_ore` | 采样一个新的开局 |
| `/mcu_watch random mine_diamond_ore 1729 8` | 固定主种子 1729 的第 8 局 |
| `/mcu_watch replay` | 在本次进世界期间，按上次成功启动的定义重开 |
| `/mcu_watch random explore_chest 1729 9` | 沿地面引导翻过山脊去找箱子 |
| `/mcu_watch corner mine_diamond_ore 1729 1` | 显式加入可追击玩家的尸壳 |
| `/mcu_watch start mine_diamond_ore` | 默认固定考场 |
| `/mcu_watch start mine_diamond_ore__v08` | 需安装对应的外部题包，使用文件内的精确布局 |

没有提供序号时取 1。要在一个任务内做平衡实验，固定主种子，依次取 1–10 或 11–20。随机抽十个主种子不能保证等比例。命令自动补全列出适合主动干扰的 8 个基础任务。常规随机场景仍可能有围栏中的尸壳或动物。战斗题自身的计分目标照常活动。

青色混凝土和发光地砖组成引导路线，向前沿同色路径走，遇到台阶可跳跃，金色地砖提示已接近目标。跑图仍要依次通过橙、蓝、绿标记区域。登高路线在山顶保留原题检查的石头。水道用彩色浮标指引。标记帮助寻路，原任务有独立的计分条件，无须踩中每格。

## 0.4.1 的扩大考场

输入 `/mcu_watch wide explore_chest 1729 8`。所有 14 道探索题可用，独立版本为 `scenes-2-wide`，ID 末尾为 `_wide`。常规 `random` 命令保留 `scenes-2` 的布局。扩大版覆盖 X −17…17、Z −26…18，按平面计是常规的三倍。包含当前基准高度下方最多 5 格到上方 10 格的清场。考试世界原点附近只应有可重建地形。切回短版只清理短版边界内的内容，严格截图对比请用独立的干净存档或同一存档快照。

陆路从北侧延伸到保留的终点区域，船道加长，白床前增加引导。仰望天空仍只需抬头保持。设定的原始目标、分步和时限在两版保持一致。若两版都用作评测，同一基础题、主种子和序号应放在相同数据划分里。F8 选择基础题时默认随机常规版，选择扩大版预置题时随机同规模新版。

## 记录与复现

从 `<实例>/mcu-watcher/events.jsonl` 的 `started` 读取 `scene`。其中 `base` 为原题，`seed` 是十进制字符串，`index` 是从 1 开始的序号，`corner` 区分主动干扰，`generator` 为布局版本。完整实验键至少包含后端、生成版本、原始题库版本、模式、任务、种子、序号。每次尝试另存 session 和 run。只有固定预置包内部可单用 sample ID 查找定义。相同环境定义不保证生物运动、掉落方向或帧时序相同。

对于纯视觉实验要关闭 Watcher HUD，并让模型看不到聊天、位置坐标、路线数组、目标槽位、判据和日志。每局验收出生位置和物资再送入策略。若上轮世界更新造成位置偏移，用相同配置重置并保留失败记录。

## 批量导出

在独立 Mod 仓库的根目录运行，使用 JDK 25。输出目录中不能有同名文件。

```sh
./gradlew exportScenes --args="build/scenes 1729 10"
./gradlew exportScenes --args="build/selected 42 20 mine_diamond_ore explore_chest"
./gradlew exportScenes --args="build/hard 42 1 --corner"
./gradlew exportScenes --args="build/wide 1729 10 --wide"
python tests/check_wide.py build/scenes build/wide
```

Windows 使用 `./gradlew.bat`。输出 `watcher_scenes.json` 整套可执行题包和 `scenes.jsonl` 开局参数。仅前一个文件放进 `config/mcu-watcher/tasks/`，然后执行 `/mcu_watch reload`。不同种子的题包可能有重复 ID，一次只加载一套。导出只需 Java 和构建依赖，运行时引擎不需要打开。只向考场加载信任的题包，setup 中包括世界操作命令。

## 扩展代码

- [SceneGenerator.java](../src/main/java/org/mcuwatcher/scenes/SceneGenerator.java) 控制采样、任务约束、供给和相机。每十局为一组，不同属性使用各自的确定性排列。相机按观察点计算偏航、俯仰和手部遮挡余量。严格开局方位、天气或物品槽位有任务级例外。
- [Spatial.java](../src/main/java/org/mcuwatcher/scenes/Spatial.java) 同时改写场地、检查区域、事件过滤器、地图标记、画框和可读条件。镜像只在验证过的跑图、登高和水道使用。方块朝向、玩家槽位和数值阈值不能按坐标处理。
- [Terrain.java](../src/main/java/org/mcuwatcher/scenes/Terrain.java) 生成局部地表、矿壁、矿井支架、树木、掩体、山口、谷地和洞室。先布置地形与引导，再执行原题命令，最后清理上一局重建造成的散落物。
- [ExportScenes.java](../src/main/java/org/mcuwatcher/scenes/ExportScenes.java) 和游戏的 `random` 命令调用同一个编译器。改动数值分布或布局后，更新生成版本并重新验收。
- [MineStudio 接入](agent-integration.md) 描述 1.16.5 的独立入口、支持范围和与原生判据的差异。

新任务要先完善固定题定义。再检查可移动的目标、最终视点、特殊天气和空间、槽位不变量、引导终点、是否要求真实玩家事件。先做固定种子回归，再用新的独立种子检查空间范围、可达性、视野分布及反例。常规考场限定在 X −10…10、Z −6…18，不模拟完整自然世界。
