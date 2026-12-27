<h1 align="center">TrueSight · 真视</h1>

<p align="center">
  <b>Minecraft 反矿透破解 / Anti-Xray Bypass · 钻石透视 · 远古残骸透视 · Fabric 客户端 Mod</b><br>
  让 Paper 系服务器的 Anti-Xray 自己把<b>真实矿物</b>回传给客户端。
</p>

<p align="center">
  <img alt="Minecraft 26.3+" src="https://img.shields.io/badge/Minecraft-%3E%3D26.3-62b47a?style=flat-square">
  <img alt="Fabric" src="https://img.shields.io/badge/Loader-Fabric%20%3E%3D0.20.1-dbb35c?style=flat-square">
  <img alt="Java 25" src="https://img.shields.io/badge/Java-%3E%3D25-f89820?style=flat-square">
  <img alt="Client side" src="https://img.shields.io/badge/Side-Client%20only-8a63d2?style=flat-square">
  <img alt="License MIT" src="https://img.shields.io/badge/License-MIT-blue?style=flat-square">
</p>

---

## 它是什么

**TrueSight(真视)** 是一个 Minecraft **Fabric 客户端 mod**,专门针对 Paper 系服务端(Paper、Purpur、Folia、Canvas、Leaf 等)的 **Anti-Xray 反矿透**。

普通 X-Ray 在开了反矿透的服务器上只能看到假矿,因为服务器发来的区块本身掺了假。TrueSight 不猜假矿,而是向服务端模拟左键动作,让服务端按自身反矿透逻辑把目标格附近的**真实方块**回传给客户端,并把其中的真矿画成半透明的透视高亮方块:

- 深层钻石矿 Deepslate Diamond Ore
- 远古残骸 Ancient Debris(下界合金)

高亮统一为亮绿色,并在准星与离相机最近的矿之间画一条射线。走过的区域会累积显示矿物,直到矿物被挖掉或所在区块重新加载。

## 特性

- **只显示真矿** — 只登记服务端实际回传的方块更新,不画假矿
- **自定义目标矿物** — `/truesight ore set|add|remove` 单选或多选想要透视的矿物,输入时支持 Tab 补全
- **触发高度限制** — `/truesight height <Y>` 只在矿物 Y 低于该高度时才发揭示包并高亮
- **Baritone 联动** — 客户端安装 Baritone 时,在你运行 `#mine` 任务期间把真视已揭示的目标矿物交给该任务挖掘;未安装时自动禁用,可用命令开关
- **自动适配反矿透半径** — 自动识别 `update-radius` 是 1 还是 2,并按对应点阵规划发包
- **模拟左键触发揭示** — 对每个目标格发送 `START_DESTROY_BLOCK` 再立即发送 `ABORT_DESTROY_BLOCK`,不真正破坏方块
- **真挖矿时不干扰** — 玩家按住左键挖掘时暂停自动发包,避免重置服务端的挖掘目标
- **保护易碎方块** — 瞬间可破坏的方块(植物、火把等)及创造模式下不发 START 包
- **累积地图** — 已揭示的矿物持续显示,直到被挖掉、区块重载或换维度
- **纯客户端** — 服务端无需安装任何东西,不修改原版文件,只保留一个 mixin
- **零配置文件** — 一个命令即可控制

## 安装

1. 安装对应 Minecraft **26.3** 的 [Fabric Loader](https://fabricmc.net/)(>= 0.20.1) 和 [Fabric API](https://modrinth.com/mod/fabric-api)(>= 0.169.0+26.3)
2. 需要 **Java 25**
3. 下载构建产物 `truesight-*.jar`(见下方「下载与构建」),放入 `.minecraft/mods/`
4. 启动游戏并进入服务器

## 用法

```
/truesight                              开启 / 关闭
/truesight <半径> [每批包数] [休息ms]     以指定参数开启
/truesight ore list                     查看当前目标矿物
/truesight ore set <矿物>               单选目标矿物(覆盖当前选择)
/truesight ore add <矿物>               多选:追加一个目标矿物
/truesight ore remove <矿物>            移除一个目标矿物
/truesight ore reset                    恢复默认(深层钻石矿 + 远古残骸)
/truesight height                       查看当前触发高度
/truesight height <Y>                   设置触发高度,只对 Y < 该值的矿物触发
/truesight height reset                 恢复默认触发高度(128)
/truesight mine                         查看 Baritone 联动状态
/truesight mine on|off                  开启 / 关闭 Baritone 联动
```

默认参数:半径 `6`,每批 `40` 包,批次间隔 `100ms`(约 400 包/秒)。再次输入 `/truesight` 关闭,断线时自动关闭。
默认目标矿物为 `deepslate_diamond_ore` 与 `ancient_debris`。可用矿物名:
`coal_ore`、`deepslate_coal_ore`、`iron_ore`、`deepslate_iron_ore`、`copper_ore`、`deepslate_copper_ore`、`gold_ore`、`deepslate_gold_ore`、`redstone_ore`、`deepslate_redstone_ore`、`emerald_ore`、`deepslate_emerald_ore`、`lapis_ore`、`deepslate_lapis_ore`、`diamond_ore`、`deepslate_diamond_ore`、`nether_gold_ore`、`nether_quartz_ore`、`ancient_debris`。
在输入矿物名时按 Tab 可补全;输入 `minecraft:` 前缀也会被接受。修改目标矿物时会立即根据已揭示的方块刷新高亮列表。
触发高度默认 `128`,即 Y 严格小于该值的矿物才会被规划发包和显示;高度参数范围 -1024~1024,输入时也可用 Tab 选择常用高度(`-64`、`-32`、`-16`、`0`、`16`、`64`、`120`)。修改后立即生效,已排队的高于新高度的目标会被丢弃。

**Baritone 联动**:默认开启。若客户端装有 [Baritone](https://github.com/cabaletta/baritone),你自己运行 `#mine` 任务时,真视会把当前已揭示的目标矿物坐标写入该任务的 `knownOreLocations`,并把任务的筛选器同步为真视当前目标矿物;期间会临时把 Baritone 的 `mineGoalUpdateInterval` 设为 0,避免它自己的重扫用假矿覆盖这份坐标列表。用户停止 `#mine`、关闭真视或关闭联动时恢复该设置,不会主动启动或取消 Baritone 的挖掘任务。未安装 Baritone 时只提示不可用,不影响真视本体的发包与高亮。整合通过反射完成,不向项目添加编译依赖。

**不会进入世界自动开启**,需要手动输入命令。开启后聊天栏会提示状态,有新矿物时会提示 `新发现 N 个矿,共 M 个`。

- 半径参数会被服务端交互距离上限封顶(服务器只处理眼睛到方块约 5.5 格内的挖掘动作),想看更远就移动位置,已揭示的矿物会继续显示。
- 服务端未安装反矿透时,本 mod 没有实际意义。

## 下载与构建

项目通过 GitHub Actions 构建,发布在 Actions 的 Artifacts 中:

- 打开仓库的 [Actions](https://github.com/SSChen09/TrueSight/actions) 页面
- 进入最近一次成功的 `Build` run
- 在 **Artifacts** 下载 `truesight-jar`,解压得到 `truesight-1.1.0.jar`

仓库包含 `.github/workflows/build.yml`,推送到 `master` / `main` 或提交 PR 时会自动构建;推送 `v*` 标签时会额外创建 GitHub Release 并附带 jar。

本地需要 Java 25 才能运行 Gradle 构建:

```
./gradlew build
```

产物位于 `build/libs/`。如需适配其他版本,修改 `gradle.properties` 中的 `minecraft_version` 和 `fabric_api_version`,源码通常无需改动(渲染等 API 若有变化则需同步调整)。

## 常见问题

**为什么只能看到身边几格?**
这是服务端限制。服务端处理玩家动作前会检查交互距离(眼睛到方块 4.5 + 1.0 缓冲),超出范围直接丢弃,反矿透逻辑不会执行。任何客户端 mod 都无法绕过这个距离。想看更远就边走边看,揭示过的矿物会累积。

**会不会被反作弊封号?**
本 mod 发送的是原版客户端也会发送的挖掘动作包(START/ABORT),不会实际破坏方块,也不改移动或其他原版行为;但发包频率可调,保守可减小每批包数、增大休息时间。请遵守所在服务器规则,后果自负。

**支持 1.21.x 或其他版本吗?**
`fabric.mod.json` 当前要求 `minecraft >=26.3`、`java >=25`。26.x 起代码不再混淆,旧版本的类名与渲染 API 不同,不在当前支持范围内。

**和 X-Ray 有什么区别?**
X-Ray 是直接隐藏非矿物方块,在反矿透服务器上看到的是假矿;TrueSight 是通过服务端机制拿回真实方块信息,再透视高亮真矿。

**开启后没有显示矿物?**
确认已输入 `/truesight` 开启;确认服务端开启了反矿透;确认附近确有深层钻石矿或远古残骸;并确认区块已加载。

## 原理

针对 Paper 反矿透(`ChunkPacketBlockControllerAntiXray`)的实现:

1. **触发揭示**。Paper 会在服务端处理左键挖掘动作(`START_DESTROY_BLOCK`)时调用 `onPlayerLeftClickBlock`,把目标格周围 `update-radius` 范围内的真实方块广播出去。反矿透只伪装区块包,单格与分段更新包回传的是真实方块。
2. **模拟左键但不破坏**。对每个目标格先发 `START_DESTROY_BLOCK`,紧接发 `ABORT_DESTROY_BLOCK` 取消当前破坏状态,因此不会真正挖掉方块;正在手动挖掘时暂停自动发包,避免打断玩家自己的挖掘。
3. **安全跳过**。瞬间可破坏方块(`getDestroyProgress >= 1.0`)以及创造模式下只发 ABORT,不发 START,防止 START 直接破坏方块。
4. **按点阵覆盖**。`update-radius=2` 使用 `x+3y+8z ≡ 0 (mod 16)` 的点阵,`update-radius=1` 使用 `x+2y+3z ≡ 0 (mod 7)` 的点阵,并在可达边缘贪心补足未覆盖位置;同一格最多尝试 2 次。
5. **只信回包**。已揭示集合只在收到 `ClientboundBlockUpdatePacket` / `ClientboundSectionBlocksUpdatePacket` 时登记,目标矿也在收包时判断。
6. **自动探测半径**。根据收到的更新与目标格的距离统计,判定服务端使用的是 radius 1 还是 2。
7. **全主线程状态机**。挂在客户端 tick 上:规划 → 分批发包 → 等待回包 → 结算 → 休息,没有额外线程。
8. **渲染**。通过 Fabric API 的 `LevelRenderEvents.COLLECT_SUBMITS` 提交自定义几何,使用关闭深度测试的填充渲染类型与线渲染管线绘制高亮和射线。

## 源码结构

| 文件 | 作用 |
|------|------|
| `src/main/java/me/albert/truesight/TrueSight.java` | 状态机、发包规划、回包登记、渲染(挂 `LevelRenderEvents`) |
| `src/main/java/me/albert/truesight/TrueSightMod.java` | 客户端入口,注册 `/truesight` 命令,断线停止 |
| `src/main/java/me/albert/truesight/TrueSightRenderTypes.java` | 透视填充与射线用的 RenderType 与渲染管线 |
| `src/main/java/me/albert/truesight/BaritoneIntegration.java` | 可选的 Baritone 反射联动:把已揭示矿物交给用户的 `#mine` 任务 |
| `src/main/java/me/albert/truesight/mixin/ClientPacketListenerMixin.java` | 截获服务端方块更新包(唯一 mixin) |
| `src/main/resources/truesight.accesswidener` | 访问 `RenderPipelines` 注册方法 |
| `src/main/resources/truesight.mixins.json` | Mixin 配置 |

## 免责声明

本项目用于学习 Minecraft 网络协议与服务端反矿透机制。在他人服务器上使用前请遵守该服务器规则,因使用本 mod 产生的任何后果由使用者自行承担。

## 许可证

MIT
