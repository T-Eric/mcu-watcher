# 键鼠 agent、Python 和 MineStudio

Watcher 的判据与策略分开。桌面客户端接收原生键鼠，MineStudio 接收 `env.step(action)`。两端都能写同一版 JSONL 遥测。模型、屏幕采集、控制频率、动作解码与推理循环由你的 agent 配置。

## HMCL 或其他实时客户端

1. 在专用单人考场用 F8 或 `/mcu_watch start <task_id>` 开题。你已有的键鼠控制器可以输入同样的命令和动作。使用游戏画面作观测时，可在 F8 或配置里隐藏 Watcher HUD。
2. agent 用原生 Minecraft 控制键游玩。先读到对应任务的 `started` 再开始执行，读到 `split` 更新当前目标，读到 `finished` 收回按键、保存结果或换题。用 `session` 和 `run` 区分追加文件中的多次运行。
3. 在本项目目录安装轻量 Python 工具并读取游戏实例的日志，无需 MineStudio 或模型 API。

```sh
python -m pip install -e ./adapter
python -m mcu_watcher.telemetry /path/to/instance/mcu-watcher/events.jsonl --follow --task mine_diamond_ore
```

也可用 `from mcu_watcher.telemetry import events` 在自己的循环里读取。`follow=True` 是阻塞迭代，适合在独立读线程运行。脚本会从文件开头读取，接入已有日志时需要按最新 `session` 和 `run` 筛选。`--task` 只筛任务 ID。HUD 和日志代码无需额外进程或 TCP 接口。

## MineStudio 1.16.5 双入口构建

从 0.4.0 起，MCU Watcher 可在同一个 JAR 中提供两套入口。26.3 由 Fabric 加载。MineStudio 1.1.6 的 mcprec-6.13 通过 Java 8 类路径启动 `org.mcuwatcher.legacy.MineStudioMain`，再启动原引擎。兼容入口在集成服务器线程上执行初始化、检测和记录分步。不会修改 MineStudio 的引擎文件。该入口只用于本地独立临时实例。

构建机用 JDK 25，并额外指定已经安装的引擎 JAR。该引擎仅用于编译和本机运行，不能随 Watcher 分发。使用已有的双入口成品时可以跳过构建。以下路径从独立 Mod 仓库根目录出发。

```sh
./gradlew build -PmineStudioJar=/path/to/minestudio/engine/build/libs/mcprec-6.13.jar
./gradlew exportScenes --args="build/my-scenes 1729 10"
python -m pip install -e ./adapter
python -m mcu_watcher.scene_demo --java /path/to/java8/bin/java --engine-dir /path/to/minestudio --jar build/libs/mcu-watcher-0.4.1.jar --pack build/my-scenes/watcher_scenes.json --out build/demo --case mine_diamond_ore__v08 --case explore_run__v01
```

第二条命令也可以用现成 v2 题包代替。运行机使用安装了 MineStudio 1.1.6 的 Python 3.10 和 64 位 Java 8。`--engine-dir` 指向含 `engine/` 子目录的文件夹。测试输出使用新目录，省略 `--case` 会遍历包里支持的全部 ID。演示脚本使用场景坐标、视角与物品槽位来控制角色，仅用于验收。负例需要包中有 `throw_a_snowball__v01`。

### 用自己的策略操作

```python
from pathlib import Path
from mcu_watcher.native import open_native_sim
from mcu_watcher.scenes import load_scenes

scenes = load_scenes("build/my-scenes/watcher_scenes.json")
with open_native_sim("/path/to/java8/bin/java", "/path/to/minestudio",
                     Path("build/session/engine.log"),
                     watcher_jar="build/libs/mcu-watcher-0.4.1.jar") as env:
    env.reset()
    session = env.watcher_scenes
    obs, info = session.start(scenes["mine_diamond_ore__v08"])
    for _ in range(1200):
        action = env.noop_action()  # Replace with your policy output.
        action["camera"] = [0.0, 0.0]  # Relative pitch and yaw in degrees.
        obs, reward, done, truncated, info = session.step(action)
        if done or truncated or info["watcher"].get("status") in {"passed","failed"}:
            break
```

首局先执行 `env.reset()`。同一实例后续直接调用 `session.start(spec)`。`session.step` 调用引擎原生 `env.step`，再附加最新的 `info["watcher"]`。使用 `env.noop_action()` 的键，包括 forward、jump、attack、use、hotbar.1 至 hotbar.9 等。该适配器为这一个环境额外启用原生丢弃动作 `drop`。相机为 [俯仰增量, 偏航增量]。仅把协议约定的观测提供给模型。原生证据在关闭引擎后写入 `engine.log` 旁的 `watcher-native.jsonl`。首条记录为 engine_loaded。记录采用 `backend=mcprec-6.13`、`clock=server_tick`，区分 started、split、finished。JSON 状态在事件发生时更新，可能落后当前画面一个或多个环境步。服务器采样不保证每个 tick 都采到，短暂状态可能漏检。

兼容列表包含以下 14 种原子任务，每种可载入不同种子和序号。

- 采掘有 mine_diamond_ore、mine_iron_ore、mine_obsidian、collect_dirt、collect_wood、cut_stone、find_melon、find_sand、craft_bell。
- 操作有 throw_a_snowball、drop_an_item、make_fire_with_flint_and_steel。
- 探索有 explore_run、explore_climb。

0.4.1 的 Python 包增加 `scenes-2-wide` 下的 `explore_run` 和 `explore_climb`。对 `--wide` 导出的全套 140 局执行 `scene_demo` 时省略所有 `--case`，会筛选出这两题的 20 局并追加空动作测试。需要使用同版本 JAR 和 Python 包。常规场景的支持范围不变。

兼容入口只处理已声明的场景。它将部分 26.3 方块和物品映射为旧版可用 ID，跳过 1.16.5 没有的局部群系命令，使用 1.16.5 本身的天气和贴图。采矿判定基于实际目标准星、对应工具、目标消失、破坏统计、拾取统计和库存净增。铁矿掉落为 iron_ore。此处无法复用新版原始掉落物 UUID 绑定，丢弃判定限初始石头，雪球与点火使用物品统计。跑图检测按目标区域和累计位移执行。不要把不同后端下同名任务的得分视为等价。静态题包来自可信的场景导出程序。兼容入口不向网络暴露命令接口。

## 仅用 Python 回调的原六题

MCU 使用的官方 `mcprec-6.13.jar` 通过其 1.16.5 引擎入口启动。本项目的 Fabric JAR 需要 26.3、Java 25、Fabric Loader 和对应的游戏类。实测把同一发行 JAR 放入独立旧引擎的 `mods/` 后，旧引擎能继续玩，Watcher 的 Java 入口未运行。这里用 MineStudio 的 Python 回调推进分步。

### 安装与复现

已验证组合为 Python 3.10、MineStudio 1.1.6、64 位 Java 8。将官方 `engine.zip` 解压后，`--engine-dir` 应指向包含 `engine/build/libs/mcprec-6.13.jar` 的目录。在 Windows，下面的入口会以临时游戏目录和本地端口启动官方 JAR，然后把 Python 接到运行中的引擎。 [固定引擎归档](https://huggingface.co/CraftJarvis/SimulatorEngine/tree/48d4809cfddc7e2b85295e8c39b3c5e8c6d46ae7)

```powershell
python -m pip install -e './adapter[minestudio]' 'numpy<2' 'opencv-python-headless==4.8.0.74'
python -m mcu_watcher.minestudio_demo --java 'C:/Path/To/Java8/bin/java.exe' --engine-dir 'C:/MineStudio' --out build/minestudio-check
```

更换 `--out` 可以再跑一轮。`--task <id>` 限定任务，可复用。复现入口驱动真实游戏动作，写入 `results.json`、每题 JSONL 和引擎日志，另用空动作验证雪球不会通过。增加 `--probe-fabric build/libs/mcu-watcher-0.4.1.jar` 会额外记录放入旧引擎的 JAR 哈希及 Java 入口是否运行。

### 接入策略

已经由 MineStudio 管理引擎时，可直接用 `MinecraftSim(action_type='env', callbacks=watcher_callbacks(...))`。用上述 Windows 官方 JAR 启动方式时，把回调装到 `open_native_sim` 返回的环境中。

```python
from pathlib import Path

from mcu_watcher.minestudio import watcher_callbacks
from mcu_watcher.native import open_native_sim

with open_native_sim(Path(r'C:\Java8\bin\java.exe'), Path(r'C:\MineStudio'),
                     Path('runs/engine.log')) as env:
    env.callbacks = watcher_callbacks('throw_a_snowball', log='runs/watcher.jsonl')
    obs, info = env.reset()
    while info['watcher']['status'] == 'preparing':
        obs, _, terminated, truncated, info = env.step(env.noop_action())
        if terminated or truncated:
            break

    if info['watcher']['status'] == 'running':
        image = obs['image']  # 策略可以从这里读取当前画面
        action = env.noop_action()
        action['use'] = 1     # 可替换为你的策略解码出的原生动作
        obs, reward, terminated, truncated, info = env.step(action)
        print(info['watcher'])
```

动作键来自环境的 `env.noop_action()`，例如 `forward`、`attack`、`use`、`camera`、`hotbar.1`。`step_actions(env, iterable)` 可逐项执行一段动作，保持环境原有的 episode 边界。`info['watcher']` 有 `task`、`status`、`completed`、`next`、`total`。可用 `watcher_callbacks()` 前传入自定义 `Scenario`。若还需要其他 MineStudio 回调，把回调追加到这个列表，并保留它们各自的 `info` 字段。 [MineStudio 接口说明](https://craftjarvis.github.io/MineStudio/simulator/design-principles.html)

默认提供 `throw_a_snowball`、`lay_carpet`、`make_fire_with_flint_and_steel`、`collect_dirt`、`mine_iron_ore`、`plant_wheats`。六题使用库存、手持物、玩家位置、附近体素和游戏统计。MineStudio 的铁矿产物是 `iron_ore`。旧环境仍需新的观测接口才能复用 26.3 Fabric 中的制作网格、精确击杀归属或原掉落 UUID 判据。六题的公开实现见 [minestudio.py](../adapter/src/mcu_watcher/minestudio.py)。

## JSONL 事件 Schema 1

每条记录含 `schema`、`backend`、`clock`、`session`、`seq`、`at_utc` 和 `event`。回合内还有 `run`、`task`。

| `event` | 典型字段 |
| --- | --- |
| `started` | `goals` 为有序 ID，另有开局状态或初始判定。 |
| `split` | `goal`、从 1 开始的 `step`、`elapsed_ticks`、`elapsed_ms`、`state` 和 `proof`。 |
| `finished` | `status`（`passed`、`failed` 或 `aborted`）、`reason` 及后端提供的终态字段。 |

`backend=fabric-26.3` 的 `clock` 是 `server_tick`。`backend=minestudio-1.16.5` 使用 `env_step`，此时 `elapsed_ticks` 计的是观察到的环境步。`elapsed_ms` 是各后端自己的单调时钟耗时，包含实时等待或调用侧推理的影响。在汇总时保留后端、时钟与场景规格，分别比较不同模式的耗时。
