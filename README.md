# RBK-Monitor（RBMK 显示屏）

Minecraft 1.12.2 Forge 模组 —— 为 HBM 核技术（Nuclear Tech Mod）的 RBMK 反应堆提供一整套**监控、报警、审计与中控室**解决方案。当前版本：**18.9.1**。

> **官网 / 下载中心**：<https://baldih-bili.github.io/>  
> 收录两个版本线（原版线 RBMK 显示屏 / 重置版 RBMK 显示屏（重置版））的发行版、百科与署名说明。


## 原作与二次创作声明

> **本作品基于节枝特效工具 JiezhiMod 二次创作**，不是原作者的作品。
>
> - **原作者**：树上的节枝（jiezhi）
> - **原作者主页**：<https://space.bilibili.com/3494363348863838>
> - **原作项目**：节枝特效工具（DFC-Map-Creation-Tool / JiezhiMod），<https://gitee.com/yi-sichen-jiezhi/DFC-Map-Creation-Tool>
>
> 本模组（RBMK 显示屏）是二次创作：在原作的多方块吊装屏、遥控器、开机动画等表现层基础上重写了数据层与 RBMK/HBM 核电监控功能。多方块屏、遥控器、开机动画、线圈与喷气背包等元素继承自原作，RBMK 数据采集、审计、报警灯、巡屏/聚合中控等均为二次创作新增。发布、转载本模组时请保留本声明与原作者署名。

## 构建系统说明

本项目基于 [ForgeGradle 5](https://github.com/anatawa12/ForgeGradle-1.2)（GoFancy 社区 1.12.2 现代化工具链），使用 Gradle 7.5.1 + JDK 8：

```gradle
// build.gradle 关键配置（已写好，无需修改）
classpath group: 'net.minecraftforge.gradle', name: 'ForgeGradle', version: '5.+'
java.toolchain.languageVersion = JavaLanguageVersion.of(8)
minecraft {
    mappings channel: 'stable', version: '39-1.12'
}
dependencies {
    minecraft 'net.minecraftforge:forge:1.12.2-14.23.5.2859'
}
```

```bash
# 自行构建（需要 JDK 8）
./gradlew build
# 产物在 build/libs/RBMK-Monitor-18.9.1.jar
```

> **版本号只维护两处，且漏改会构建失败**：`build.gradle` 的 `version` 是唯一权威值；`Tags.VERSION`（供 `@Mod` 与握手使用）由 `verifyModMetadata` 任务校验，`mcmod.info` 里的 `@VERSION@` 占位符在打包时注入。两处与 `project.version` 不一致时构建直接报错，不会静默漂移。

> 若在国内构建时 kotlin-stdlib 等 POM 解析报错：删除 `~/.gradle/caches/modules-2` 与 `forge_gradle` 缓存重跑；仍失败可移除 `build.gradle` 里的 aliyun 镜像仓库行（镜像偶尔吐损坏 POM）。

---

## 多媒体依赖安装说明（可选）

4x3 多媒体屏幕的 MP4（H.264）/ MP3（AAC）解码依赖是可选的 JavaCV / FFmpeg 运行库，**不装也能正常进游戏**，只是屏幕会显示 `[UNSUPPORTED CODEC]`。

> **平台支持**：依赖包按平台分包，共四份：Windows x86_64、macOS ARM、macOS Intel、Linux x86_64（官网下载中心或 `./gradlew mediaDeps` 自行构建）。下载与你系统匹配的那份即可；中控、红石、黑客、审计日志等功能不依赖这些包，任何平台都能用。

**1. 依赖包放置路径**

下载与你系统匹配的 `RBMK-Media-Deps-<平台>.zip`（Windows / Mac-ARM / Mac-Intel / Linux），解压后把里面的**全部 `.jar` 文件**放到：

```
.minecraft/mods/
```

（和 `RBMK-Monitor-18.9.1.jar` 放在同一个文件夹，重启游戏即可生效。）

如果服务端/整合包不允许往 `mods/` 里放非模组 jar，可改用回退目录：

```
.minecraft/rbmk_media/libs/
```

模组会先尝试常规 classpath，找不到时再从这个目录加载。

**2. 媒体文件放置路径**

MP4 / MP3 文件统一放在：

```
.minecraft/rbmk_media/
```

例如 `.minecraft/rbmk_media/demo.mp4`；图片放 `.minecraft/rbmk_media/pictures/`。

**3. 终端指令**

打开终端屏幕后输入：

```
media play demo.mp4
media pause
media resume
media stop
media volume 80
media list
media install
```

`media install` 可随时重新调出多媒体依赖安装引导界面。

---

## 方块一览

| 方块 | 说明 |
|---|---|
| `rbmk_screen` / `_real` | 堆芯总览屏（平均/最高柱温、通量、蒸汽、富集度、氙毒、控制棒） |
| `rbmk_monitor` / `_real` | 热图网格屏（逐柱温度矩阵，熔毁自动红屏） |
| `rbmk_graph` / `_real` | 历史曲线屏（滚轮回放，双击开导出面板） |
| `rbmk_custom` / `_real` | 自定义文本屏 |
| `rbmk_term_screen` / `_real` | 墙挂终端屏 |
| `rbmk_cycle_screen` / `_real` | **v18.0 轮播屏**：总览 → 热图 → 曲线自动轮播（默认 3 秒） |
| `rbmk_terminal` / `_real` | 地面控制台（终端指令入口，见下节） |
| `rbmk_patrol` | 巡屏中控：绑定 4 块屏轮巡 |
| `rbmk_aggregate` | 多堆芯聚合中控：多反应堆功率/温度排行（熔毁置顶） |
| `rbmk_siren` | 警笛 |
| `rbmk_alarm_light` | 报警灯：四级自动染色 / 手动染色 / 六档触发 |
| `rbmk_issuer` | 签发器 |
| `rbmk_router` | 网络路由器（跨维度通讯） |
| `rbmk_media_screen` / `rbmk_ppt_screen` | 多媒体屏 / PPT 汇报屏 |

带 `_real` 后缀的是**真实版**，需要三路供电才能亮（见「供电速查」）。普通版免电，行为与旧版完全一致。

---

## 终端指令（对 `rbmk_terminal` 右键，或手持笔记本）

```
help                    指令列表
status                  堆芯状态总览
rods                    控制棒状态 / 逐棒列表
scram | az5             AZ-5 手动停堆（写审计日志）
bind                    绑定附近反应堆控制台
connect <维度> <X> <Y> <Z>   跨维度绑定
where                   显示绑定状态与距离
siren <on|off|test>     警笛控制
list                    列出周围路由器连接的设备
msg <玩家ID> <内容>      跨维度短消息（≤30 字符）
password / auth         安全码上锁与验证
redstone <X> <Y> <Z> <0-15>  远程红石超控
ppt load|next|prev|goto <页>   PPT 汇报屏控制
pic list|view <文件>|clear     图片查看器
diagnose / ai           AI 诊断（可接大模型 API）
hack / fix              入侵与修复（有痕迹，/rbmktrace 可查）
```

### v18.0 管道过滤

```
status | filter heat > 800      只显示温度大于 800 的行
rods | filter flux < 100        通量小于 100 的行
```

- 支持运算符 `> < >= <= =`
- 字段可用别名：`heat` / `temp` / `温度` / `flux` / `water` / `steam` / `enrichment` / `xenon` / `level`
- `filter` 关键字可省略：`status | heat > 800` 等价
- 多级过滤可串联；回显与错误行永远放行；10 秒无回包自动失效

### v18.0 宏指令

```
macro set emergency scram;scram off     保存宏
macro run emergency                     一键执行
emergency                               裸宏名直接运行
macro list                              列出全部宏
macro del emergency                     删除宏
```

宏为会话内存，重启即清（像真 shell）；嵌套深度 ≤3。

### v18.2 阈值自动化防护链（终端 `watch`）

```
watch heat > 800 do scram        超过 800°C 自动停堆
watch water < 40 do alarm        水量低于 40 拉响附近警报器
watch flux > 2000 do audit       只记审计日志
watch list / del N / clear       规则管理
```

- 指标：`heat` / `peak`（最高柱温）/ `flux` / `water` / `steam` / `enrich` / `xenon`
- 动作：`scram`（插棒+审计+公告）/ `alarm`（告警+附近警报器试鸣）/ `audit`
- 冷却 200 刻；规则落盘 `rbmk_watch.json`，重启不丢
- **开关走审批**：与黑客玩法同一套流程——双击操作员工牌申请「阈值自动化防护链」，全体管理员全票通过才开启，任意一名管理员同意即关闭

### v18.2 其它新功能

- **蒸气爆炸景观**：顶盖飞天 → 喷泉式碎片雨（140 块、分 3 秒喷出）→ 地面弹坑阵（32 坑）+ 余火与烟柱，节奏对齐 HBM 实机效果
- **自定义页布局编辑器**：自定义屏设置界面新增「布局编辑器…」，仪表/曲线/文本块自由摆放缩放（最多 12 个），导出/导入剪贴板
- **设置中心**：任意显示屏蹲下连续右键 2 下打开——亮度 40~100、四种磷光主题（标准/琥珀/绿磷/纯白）、曲线对比模式（四通道叠加+可选对数纵轴）、运行报表（CSV/HTML 一键生成）
- **媒体屏幻灯片**：`media play slides@[3-60]` 轮播 `rbmk_media/slides/` 里的 PNG/JPG（默认 8 秒一张）
- **黑匣子增强**：`rbmk_history/index.txt` 索引、`/rbmkhistory merge <x> <y> <z>` 合并历史到注视屏
- **审计日志轮转**：`rbmk_audit.log` 满 4MB 自动滚到 `.1/.2/.3` 三代
- 网络协议代号 9 → 10（17/18/20 号包格式有变，新旧不可互通）

### v18.3 起：握手放宽与网络安全

- 网络协议代号 10 → 11：`MessageTerminalCommand` 增加 PDA 标记位，新增 PDA 快照/绑定包（id 25/26）。
- 握手改为「对端没装本模组放行、装了但版本不符才拒绝」——原版服与只装其它模组的客户端不再被踢。
- 新增 NetGuard：所有发包与收包统一走空值检查 + 异常兜底，单个包出错只记一次日志并丢弃，不会再打断 tick 或崩服。

### v18.4 ~ v18.6.4

- **v18.4**：终端 `void` 命令，估算 RBMK 的正空泡系数（蒸汽占比 × 控制棒抽出率），超过 18% 标记为自加速。
- **v18.5 / v18.6**：多屏无缝拼接——同朝向的完整 4x3 屏阵可在终端合并成一整面墙，主控单 quad 绘制、天然无接缝，最多 4x4 模块；终端新增合并/断开按钮与渲染距离档位（16/32/48/64/始终关闭）。
- **v18.6.1**：渲染距离默认改为「始终关闭」，不做距离剔除，登录/进服不再自动上报档位。
- **v18.6.2**：修复普通版刷新率调节器 `ItemRefreshTunerBasic` 重复设置注册名导致的启动崩溃。
- **v18.6.3**：修复四条管理命令误用 `@SubscribeEvent` 订阅 `FMLServerStartingEvent` 导致的启动崩溃，改由主类 `@Mod.EventHandler` 统一注册。
- **v18.6.4**：修复 PPT/自定义/轮播屏放置后只有碰撞箱不渲染；修正聚合中控等 4 个方块的模型路径；重画媒体屏/路由器/聚合中控图标；补齐未翻译名称键与 PDA 物品模型；新增「RBMK设备」创意 tab。

### v18.9.1

- **修复真实版屏幕的点亮判定**：真实版屏只改市电状态 `realPowerState`，旧的 `powered` 字段始终为 false——切到 ON 后渲染器仍按「待机 POWER」绘制，告警评估、汽笛、红石输出、告警粒子与曲线回放也都被 `powered` 判定挡住。`isPowered()` 现统一为「屏幕是否点亮」（普通屏看旧开关，真实版看市电 ON 档），相关判定与自定义屏 GUI 的电源按钮一并改走它；真实版屏的 `togglePower` 改走市电状态机。
- **修复真实版落地终端放置后默认 ON**：终端 tile 的 `realPowerState` 默认 ON，且不像 4x3 屏那样在放置时置 OFF。现在放置即置 OFF，字段默认值也改为 OFF。
- 版本由 18.9.0 升至 18.9.1。

### v18.8.8

- **稳定性维护**：事件订阅改为实例注册，与项目其余处理器保持一致，降低不同运行环境下的注册差异风险；补充 5 项源码级哨兵测试。版本由 18.8.7 升至 18.8.8。

### v18.8.7

- **修复屏幕永久黑屏（根因确认）**：客户端开机时间未同步时 `clientBootElapsedMs()` 返回 `Long.MAX_VALUE`，画布渲染用它算出的 bucket 恒定不变，导致渲染永久早退、画面再也不重绘（诊断显示像素全 0）。现改为返回随时间推进的值并补齐开机时间。新增哨兵测试。
- 附带 `/rbmkdebugscreen` 只读诊断命令，对准屏幕可打印内部状态（排障用）。
- 版本由 18.8.6 升至 18.8.7。

### v18.8.6

- **找到并修复屏幕黑屏的真正根因**：屏幕/PPT/媒体屏渲染时用裸 `GL13.glActiveTexture` 切纹理单元，只改了真实 GL 状态、没更新 `GlStateManager` 的内部缓存。SSS 渲染把缓存切到 lightmap unit 后，后续 `bindTexture` 会查错缓存槽位而跳过真正的绑定，面板采到旧纹理 → 纯黑。现已全部改用 `GlStateManager.setActiveTexture(defaultTexUnit)`，并加哨兵锁住。
- 版本由 18.8.5 升至 18.8.6。

### v18.8.5

- **深度排查与断电屏幕修复**：对网络包读写、NBT 兼容、除零/越界、配置边界、客户端类泄漏、命令参数、资源引用做了系统性排查，未发现其它确定性问题。修复了显示屏断电时显示纯黑、看不到「待机 / POWER / 右键开机」提示的问题：纹理初始化不再用空缓冲覆盖刚分配的存储，待机画面改成明显的深蓝灰底 + 亮青字，一眼就能分辨「没通电」和「屏幕坏了」。
- 版本由 18.8.4 升至 18.8.5。

### v18.8.4

- **修复全部合成配方**：36 个配方 JSON 把 `ingredients` 写成了裸字符串（如 `"minecraft:sugar"`），Forge 1.12 不接受，导致这些配方全部解析失败、合成表基本不可用。现已统一改为对象格式（`{"item": "minecraft:sugar"}`），共 163 处；并加了哨兵测试防止回退。
- 同时带入 18.8.3 发布后本地补齐的几项修复：警报器双渲染按钮、报警灯原版滑条、签发器名称翻译、以及修复方块紫黑格子且无法交互的 blockstate 模型路径问题。
- 版本由 18.8.3 升至 18.8.4。

### v18.8.3

- **修复方块紫黑格子且无法交互**：25 个 blockstate 的 176 处模型引用写成了 `jiezhirbmkmod:block/xxx`，Forge 会补成双重 `models/block/block/xxx.json`，模型加载失败导致方块变成紫黑格子、右键无反应。已改为 Forge 标准写法 `jiezhirbmkmod:xxx`（与原版和 HBM 一致），并附双重路径兜底副本。
- **警报器渲染按钮改为两个独立按钮**：原来只有一个切换按钮，文案会在 jeizhi/baldih 间变化，节枝 API 不可用时还会变成灰色的「Baldih（未装节枝）」，看起来就像"两个按钮都没了"。现在「节枝」「Baldih」两个按钮始终并排显示，当前生效的那个带绿框；没有节枝 5.8+ API 时只把「节枝」置灰标注不可用，Baldih 永远可选。
- **报警灯 R/G/B/转速滑条改用原版 MC 滑条**：自写滑条没有 `isMouseDown` 闸，进入设置界面后拖动时四根会一起跟着鼠标跑、数值全变成同一个，无法单独调节。改成原版 `GuiSlider` 后只有被按住的那根响应，四根完全独立；拖动时值变化立即发包生效，不必再点「保存」（联动中的灯仍按告警等级锁定，滑条保持置灰）。
- 版本由 18.8.2 升至 18.8.3。

### v18.8.2

- **AI 咨询统一到单一实现**：裸 `diagnose` 原来走一套废弃线程，忽略 `local` 模式、没有并发闸、连敲多次会重复计费；现在与 `diagnose local|ai|auto` 和 PDA 共用同一调度器，模式与防并发对所有入口一致。
- **无读数时不再误诊**：取不到反应堆快照时不再把 0 当成真实温度/通量发给大模型，避免得出「状态正常」的错误结论。
- **API Key 不再明文落盘**：`.ai_config` 中的 Key 改为混淆存储，并收紧文件权限；旧版明文配置仍可读取。注意混淆不是加密，请勿分享配置文件。
- **API 地址安全闸**：只接受 https 地址（本机 Ollama 等可用 http://localhost / 127.0.0.1）；明文 http 外部地址会拒绝保存，且在真正发出请求前再校验一次，杜绝 Bearer Key 外泄。
- **诊断输出修复**：响应缺 `content` 字段时给出真实错误；中文长句按标点折行，超长内容明确提示已省略；并发诊断不再输出交错。
- **关掉终端后 AI 结果不丢**：结果会缓存，下次打开终端自动回显。
- 版本由 18.8.1 升至 18.8.2。

### v18.8.1

- **修复重复发包**：警报器每次调音，服务端曾重复发送两份相同的同步包，已去掉多余的一发。
- **修复警报器界面重叠**：恢复 18.7.1 的 322px 高度与 14px 标签间距，中文长标签不再可能压到按钮。
- **节枝后端安全闸门**：仅当安装节枝 5.8+ 且公开渲染接口存在时，节枝后端按钮才可选；否则自动回退 Baldih 且按钮置灰。接口实现下沉到按需加载的桥接类，5.7.x 不再因类加载崩溃。
- **修复报警灯设置无法保存**：光锥模式与触发方式此前根本没写进 NBT、也不在同步包里，切换后重启或客户端都会丢失；现已完整持久化并同步，按钮文案统一为「保存 / 取消」。
- 版本由 18.8.0 升至 18.8.1。

### v18.8.0

- **警报器渲染 API**：右键打开独立的 RBMK 警报器面板，底部切换 `Baldih` / `节枝` 后点「保存」。选择按方块保存在存档中。开启闪灯且警报器触发时，两种模式都提供全向彩色点光，但只交给所选后端。节枝模式需要客户端安装节枝特效工具 5.8.0 或兼容版本；未安装时使用 Baldih。本选项不改变音效或原版方块亮度。多人游戏建议两端使用同一构建（本构建协议 13）。

- **值班时间线**：审计、告警升降级、SCRAM、防护链与联动动作汇成一条流水，落盘 `rbmk_timeline.jsonl`（内存保留最近 500 条）。终端 `timeline [n|gui|export]` 分别打印最近事件、打开可翻阅的 GUI、导出 `rbmk_export/duty_timeline.csv` 与 `.html`。
- **值班日志成就（18.9）**：原版成就页单开一页「RBMK 值班日志」，**1012 项成就**分四大主题——值班监控 / 反应堆操作 / 权限安全 / 自动化网络，含玩家级、机组级（全服共享）与隐藏暗档。名字由四个 AI 子代理生成 1120 个候选、去重筛选 1012 个有意义项。**链式进阶（像原版）**：每个统计维度是一条成就链，链头 parent=根，后续成就 parent 指向前一个——完成当前成就后其"升级版"（下一阈值）才在成就页解锁显示，紧紧相扣（17 条链、0 断链）。判定用通用计数器引擎 `AchievementTracker`：17 个统计维度（开屏/SCRAM/status/告警/watch触发/链接/审计/卡带等）在现有事件点递增，成就绑定 `achievement_map.txt` 里的键+阈值，达到即授予；计数落盘 `rbmk_counters.dat`，机组级里程碑落盘 `rbmk_milestones.dat` 并补授后加入玩家。无任何新增物品。资源生成 `tools/make_advancements_big.py`、自检 `tools/check_advancements.py`；完整清单见 `promo/成就清单-全部1012项.md` / `.csv`。
- **告警联动矩阵**：终端 `link 3 do alarm`（1=预警 / 2=危急 / 3=熔毁）。规则按控制台为键落盘 `rbmk_link.json`，动作支持 `alarm / scram / audit / msg <文本> / redstone <x> <y> <z> <0-15> / light`，每秒扫一次、同规则 10 秒冷却，命中同时写审计与时间线。配置项 `security.allowAlarmLink` 默认开。
- **数据卡带 `rbmk_data_cartridge`**：右键控制台绑定 → 潜行 + 右键写入当前堆况快照（物品 NBT）→ 普通右键离线读数；终端 `cartridge` 回放手持卡带。
- **结构扫描仪 `rbmk_structure_scanner`**：右键 4×3 屏任意零件，逐格核对 12 块零件与朝向，并报告拼接矩阵模块数 / 主控 / 倾角。
- **网络协议 11 → 12**：新增值班时间线请求/回执包（id 30/31），旧端不互通。
- **自查修复**：`allowThresholdWatch` 此前只写配置不读回，审批通过后重启就失效；另有 11 处 `addInformation` 补齐 `@SideOnly(Side.CLIENT)`、巡屏绑定清单加数组长度校验。

### v18.7.0

- **屏幕空间光照（SSS）32 路光源**：Java 数组、着色器 `uniform [32]`、片元循环上限三者强制对齐，自测哨兵盯着，改错必红。
- **分片登记 + 有序槽位**：56 格半径分 6 片轮转扫描，移动 2 格立即重扫；按到相机距离做 Top-K 插入，只保留最近 32 路，槽位对象复用、稳定帧零分配。
- **感知亮度归一化**：按 Rec.709 亮度把不同颜色的灯抬到相近视觉强度，换色不会忽明忽暗；遮挡用短射线生成的软半空间平面。
- **开放 API `ISpotLightSource`**：任何模组的方块实体实现 `com.jiezhirbmkmod.api.ISpotLightSource`（getLightPos / getLightColor / getLightRange / getLightType）即被自动收进 SSS 光照。接入方法见 `docs/SSS光源接入指南.md`。
- **光源形态 `LightType`**：POST / BRACKET / PENDANT（定向）+ POINT（全向点光，不做锥体判定）；旧名 FLOOR / WALL / CEILING / SIGN 保留为别名。
- **旋转警示灯模型**：锥形底座 + 内嵌灯芯 + 轴心对称旋转灯片（灭灯停转）+ 轻薄半透明灯罩，关灯也是完整实体。
- **修一个客户端崩溃**：监视屏同步包异步 handler 在世界卸载时解引用 `Minecraft.world` 未判空。

> 完整的逐版本变更见仓库根目录 `changelog.txt`。

---

## 常用命令与操作

| 操作 | 方式 |
|---|---|
| 开/关屏 | 右键屏 |
| 告警阈值 / 红石联动设置 | 蹲下 + 空手右键 |
| 导出历史图形 | 蹲下 + 连续右键 2 下 → 选 CSV/PNG → 「导出历史图形」 |
| `/rbmkexport csv\|png [秒]` | 对准屏执行；可带时间段（如 `/rbmkexport png 60`） |
| `/rbmktrace` | 查询附近屏的入侵痕迹 |
| `/rbmkcompat` | 网络兼容探针（版本/协议 10/包注册表） |

### 数据文件位置（运行时自动创建）

```
<游戏目录>/rbmk_export/      CSV/PNG 历史图形导出
<游戏目录>/rbmk_history/     曲线黑匣子（纯客户端）
<游戏目录>/rbmk_audit.log    操作审计日志（服务端在服务端根目录）
```

审计日志格式：

```
[2026-11-23 18:00:00] [PlayerName] Action: scram at (120, 64, -3) dim 0
```

记录的操作：手动 SCRAM（终端 `scram`/`az5`）、自动 SCRAM（记 `SYSTEM`）、电源开关 `togglePower`、入侵开启 `hack`、修改安全码 `setSecurityCode`。写盘走 try-with-resources 开-写-关，绝不占用文件句柄。

---

## 真实版供电速查

| 电源 | 类型 | 接法 |
|---|---|---|
| HE（厂用电，优先） | HBM 能量系统 | 屏/终端**贴着** HBM 能量方块即可，自动拉电 |
| FE/RF（外部备用） | Forge Energy | Mekanism / 热力膨胀电缆直接接 |
| 红石（许可） | — | 屏旁 ≥10 级红石信号 |

- HE 优先扣费（1 FE 当量 = 10 HE），HE 不足自动落 FE（UPS 语义），两路全空才黑屏
- 状态行电源指示：`MAINS`=厂用 HE / `EXT`=外部 FE
- 没装 HBM 也能玩：纯 FE 供电照常工作
- 普通版（不带 `_real`）完全免电

---

## 安装与升级

**安装**：Forge 1.12.2（推荐 14.23.5.2860）+ HBM 核技术 → 把 `RBMK-Monitor-18.9.1.jar` 放进 `mods/`。

**更新到此 18.9.1 构建**：

1. 备份存档
2. `mods/` 里删光所有旧版 RBK-Monitor jar，**只留本次 18.9.1 构建一份**（残留两份会 `DuplicateModsFoundException` 崩启动）
3. 旧配置文件**不用删**，存档**不用动**，`rbmk_export/`、`rbmk_history/` 跨版本通用
4. 进世界跑 `/rbmkcompat` 确认

> **多人握手规则**：网络协议代号为 **11**。从 18.3 起，握手改为「**对端没装本模组就放行，装了但版本不一致才拒绝**」——所以纯原版服/没装本模组的客户端可以正常连，不会因缺模组被踢；但两边都装了本模组时**版本必须完全一致**，否则多人列表标红拒绝，`/rbmkcompat` 给出可读原因。这是防止新旧包表串台崩运行时的保护，不是 bug。

---

## 常见问题

- **屏不亮？** 普通屏检查是否被红石超控关机；真实版点击屏看提示（redstone / HE / FE 三路红绿灯），缺哪路补哪路
- **连服务器被踢？** 两边都装了本模组时版本必须一致；对端没装本模组则放行。`/rbmkcompat` 可查对端版本
- **曲线重启后清零？** 18.0 起落盘接续；若改过采样间隔，旧文件自动放弃接续属正常
- **审计日志没生成？** 首次发生受审计操作（如 SCRAM）时自动创建
- **多媒体屏显示 `[UNSUPPORTED CODEC]`？** 按上文「多媒体依赖安装说明」装依赖包，或跑 `media install` 调出引导

---

*v18.9.1 · RBMK 显示屏 · 仅供 Minecraft 游戏娱乐，与任何现实核设施无关。*
