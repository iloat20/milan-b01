# MILAN · 零跑 B01 个人控车

一个自用的 Android 控车 App：登录 → 车况 → 远程控制 → 能耗数据 / 后台刷新 / 桌面小组件 / 快捷设置磁贴。
协议实现参考开源项目 [leapauto](https://github.com/stephenwang1011/leapauto)，仅用于本人车辆。

**当前版本、versionCode、ABI 与 APK 指纹以 [`docs/status.md`](docs/status.md) 为准** · 每次发布的事实清单见 [`docs/releases/`](docs/releases/)

模块：`:core`（纯 Kotlin/JVM：协议 + 统计） · `:app`（Android/Compose + `domain/` UseCase 层） · `:benchmark`（Macrobenchmark + baseline profile 生成器） · `:spike-appstate`（AppState Alpha 的一次性验证壳，`:app` 不依赖，可不构建）。当前版本、测试数、APK 指纹以 [`docs/status.md`](docs/status.md) 为准。

文档：[索引](docs/INDEX.md)（按版本/主题） · [当前状态](docs/status.md) · [发布清单](docs/releases/)

## 功能

| 模块 | 说明 |
| --- | --- |
| 登录 | 手机号 + 短信验证码；数美设备指纹（`assets/shumei.dex` + `jniLibs/arm64-v8a/libsmsdk.so`）→ 旧版 token → 网关 token |
| 首页车况 | **0.4.4 控制按钮**：空调与车身动作统一为特斯拉式 48dp 圆形键——图标在上、动作名在下、整组可点，激活态落在圆底；充电主按钮改为 48dp 描边通栏，次级动作保持文字链。**0.4.3 卡片视觉**：按特斯拉 App 的信息层级重排首页卡片——一个主角数字、次级标签、留白分组；充电合并成一张能量卡，车身开合四列读数，车辆与胎压合并。**0.4.2 座舱**：保留座舱只读（风量/模式/内外循环/除霜）与精确空调（16–32°C、1–7 档、自动/制冷/制热/通风）；座椅相关全部取消。登录页用短信请求代次消掉“换号后旧码仍显示已发送”的竞态。公告/3D/保养/应用内更新明确删除。**0.3.99 后备箱图标**：首页快捷第三格按用户截图里 4×2 小组件第四个图标的线稿形状换用 `ic_tesla_trunk_widget`，开/关态共用（0.4.8 曾改成 `ic_tesla_trunk_open` / `ic_tesla_trunk_closed` 车侧双态，24dp 下像一辆车，0.4.11 按用户要求撤回：首页与小组件都回到这份线稿，资源改名为 `ic_action_trunk`，开/合共用）；**0.4.13 锁图标画车况**：小组件锁图标不再画"下一步动作"，改为闭合锁=已上锁、开口锁=未上锁；0.4.14 按用户要求只让开口锁（解锁）点亮成绿，闭锁与未知都保持灰，见 `widget/WidgetIcons.kt` 的 `lockActive`；**0.4.15 首页同规则**：首页快捷行的锁图标也按车况换形（开口锁=未上锁），但不点亮颜色；小组件加载占位换成自建 `widget_loading`，刷新仍只由 App 推送（0.4.15 试过 30 分钟周期重绘，0.4.16 按用户要求撤回，保持 `updatePeriodMillis=0`）；**0.4.17 车内温度**：`interiorTemp`(1349) 允许带单位的值（`24.5℃`/`24,5`）并通过 −40…90°C 区间过滤占位值；空调指令（cmdid 170）在 0s/6s 两遍车况之后多补一遍 20s，等车内温度这类分钟级抽样信号；0.3.98 的「箱体 + 上箭头」不再用于快捷行，车身卡继续用行李箱 glyph `ic_tesla_trunk`。**0.3.96 状态可信度**：顶栏在新鲜度前增加“云端/缓存”来源标签——冷启动读本地镜像是“缓存”，网络刷新成功后是“云端”；四枚快捷动作改为锁/空调/后备箱/寻车——寻车（鸣笛）从哨兵位换上来，充电不再占快捷位（仍从充电折叠行进），哨兵收在“车门与车窗”，不再有两个入口；鸣笛图标改为特斯拉式实心老式喇叭。**0.3.95 新鲜度文案**：首页顶栏不再显示“N 秒前”，一分钟内统一“刚刚更新”，之后按分钟；秒级 ticker 改为十秒刷新，避免整块顶栏每秒重组。**0.3.90 五步法收口**：原始信号入口接到“车辆状态”折叠行（默认折叠）；删除无生产调用的 `OpenPanelHints` 与底部静态刷新说明。**0.3.87 圆角与图标统一**：卡片圆角 24dp→16dp、卡内控件 18dp→12dp；电量/续航卡的锁/闪电/风扇/车身统一为实心 Tesla glyph（13dp），不再混线稿和 Canvas 车；底部三枚 Tab 与宽屏 Rail 也统一为实心 glyph（新增实心柱状/头肩）。**0.3.86 信息卡回退**：保留 0.3.85 的纯黑底、四枚无文字快捷图标与五条无卡片全宽行；Hero 撤掉 3/4 车图，恢复电量/续航信息卡（左侧 40sp、右侧 34sp、5dp SOC 条、2×2 锁止/充电/空调/车身四状态），并删除 b01_hero.webp。**0.3.85 特斯拉式回退**：0.3.85 曾把 3/4 前左黑车图放在 Hero，0.3.86 按用户要求撤回车图、保留其余特斯拉式布局。**0.3.82–0.3.84 玻璃历史**：0.3.82 暗色毛玻璃、0.3.83 Haze 真实折射、0.3.84 GlassOptics.clear 透明透镜，三版均未达到用户预期，已由 0.3.85 回退。**0.3.81 卡片图标同款**：折叠行与卡片标题改用实心图标——空调四花瓣风扇、车门与车窗从参考图「控制」行描摹的正前方车头、充电实心闪电、车辆状态三根实心柱、位置实心导航箭头、四轮胎压实心轮圈；`MilanCardIcon` 折叠行 18dp、卡片标题 14dp。**0.3.80 特斯拉图标一比一**：四枚快捷动作按用户上传的黑色 Model Y 参考图做轮廓描摹，输出无钥匙孔的实心锁、四花瓣风扇、实心闪电、哨兵眼 `ic_tesla_*`；首页 64×64dp 点击区、24dp 图标、视觉高度约 21dp，删除动作名与状态副标题，四枚统一灰色；动作集合改为锁 / 空调 / 充电 / 哨兵，后备箱/寻车仍在「车门与车窗」。**0.3.78 特斯拉式折叠**：Hero 只保留电量/续航 + 锁止/充电/空调/车身四结论；四个快捷动作常驻；空调、车门与车窗、充电、车辆状态、位置收成五条 48dp 折叠行，默认只露标题与状态摘要，点开才展开原卡片，同一时间只展开一条。0.3.77 的 14dp 卡内边距、8dp 卡间距、紧凑字号和一行四枚空调动作继续生效；0.3.76 的条件渲染、驻车压缩与宽屏双列不变：充电详情仅在非 IDLE 时出现，车身全关收起开合状态，驻车时行驶数据压成一行。原始信号入口收在“车辆状态”折叠行内，默认不展开；四个快捷控车、顶栏数据新鲜度、15/30/60/120s 可见时轮询与下拉刷新不变。所有卡片只消费 `VehicleStatus` 已有字段或真实信号，不推算「健康分/电费/能耗」 |
| 远程控制 | 上锁/解锁、鸣笛寻车、空调开关与极速降温升温、后备箱开关、车窗、充电开始/停止/解锁枪；后备箱用 `bbcmBackDoorStatus` 遥测确认；**控车反馈统一为“已排队/结果确认中/待确认/未生效/无法确认”，首页、小组件、三块磁贴同词；多目标指令支持逐目标部分成功（座椅协议待 P1）；0.3.96 起鸣笛/解锁枪标记为瞬时动作，平台受理但无执行证据时显示“已发送，无法确认执行”，不占 10 分钟待确认窗口** |
| 数据 | **0.4.61 数据卡收口**：全屏数据页与趋势图、充电记录、原始字段、车辆累计明细代码全部删除；首页「用车数据」只保留综合能耗、近 7 天里程、车辆累计三项，`DataViewModel` 继续供数。**0.3.94 用车直觉**：主卡副数字改为“近 7 天行驶 + 总里程”，累计 kWh 下沉到“车辆累计”；kWh 总量统一叫“用电”（驱动用电/整车用电/累计用电），只有 kWh/100km 叫电耗；充电段移到技术口径之前，单次记录不再生成“充电习惯”卡；充电习惯用“平均间隔”“有充电天数”和快慢充各自均功率替代混合平均功率；自上次充电增加日均行驶；远程温控/哨兵、累计、原始字段下沉到页面后半段。**0.3.90 可见性收口**：`hasOtherData` / `skipOverviewHero` / `hasAnyData` 收敛为纯函数 `dataPageVisibility()`，`DataScreen` 只算一次并补 5 个分支单测；视觉不变。**0.3.89 五步法清理**：把“驾驶行为”卡改名为“行程摘要”，删除充电摘要卡下线后无消费方的 `ServerChargeSummary.count/latest`，只保留枪端电量求和；B 方案本地行程采样层（`record/load/prune` 与 `TripHistory`/`CollectedTrip`）无生产调用；P2-4 已删除 app 侧 `TripSampleStore`/`TripHistoryRepository` 与 `trip_samples` 表（v10 迁移），core 的纯 `TripHistory` 模型仍留作统计单测。**0.3.88 合并与驾驶摘要**：取消“概览 / 充电”两段切换，充电段并入同一页连续滚动；删除只用于概览快捷入口的充电摘要卡，保留自上次充电、充电习惯、服务端/本地充电记录；新增“行程摘要”卡（0.3.89 前叫“驾驶行为”），只由云端逐段行程直接计算平均车速（含停车等待）与最高车速，急加速/急刹/怠速没有字段就不做；原始信号保留未映射数字 ID 并可一键复制。**0.3.87 增量**：里程卡增加日均、最高单日、有行驶天数/窗口天数与柱图均值虚线；能耗构成增加“空调 + 其他占整车 X%”；充电段新增“充电习惯”卡（平均单次/平均间隔/平均时长/有充电天数、慢充/快充各自的次数/电量/均功率、最大单次、四段开始时段分布），全部只由车端/服务端已有字段直接计算，不含估算。**车端统计**：综合能耗、近 7 天每日里程、近 6 周百公里能耗趋势、上周用电构成（驱动 / 空调 / 停车哨兵）、累计用电 / 总里程 / 提车天数 / 提车以来日均 / 能耗排名；**自上次充电**（只显示充电后里程、电量变化与日均，不推算电量或电耗）；**远程温控与哨兵操作次数**（独立事件账本，保留 120 天，只记次数、不折算 kWh）；**服务端充电历史**（`POST /carownerservice/charge/daily/detail/page`，显示每次充电的起止时间、AC/DC 与充电枪输出电量，不估算电费；接口不返回 SOC，界面不画 SOC 区间）；本地充电采样（按 SOC 连续性合并跨断档充电，只显示 SOC 与时间，不按电池容量折算电量）；原始字段折叠；**每次进入页面自动重新取数**（下拉可强制刷新）。数据页刷新不读 `SettingsRepository`：电价/电池容量已从设置与代码中删除，不参与展示，设置读取失败也不会把整页降级为空态。本地记录固定 30 天窗口，已移除电量曲线、CSV 导出、本地估算与逐段行程；**无电价账单、无 SOC×容量估算、无充电/驻车拆分** |
| 我的 | 账户与车辆、刷新与后台、数据保留、立即同步、清空缓存、退出登录 |
| 后台 | `StatusRefreshWorker`（WorkManager 周期任务，可开关与设间隔）；本地 Room 只保留充电会话 / 车况采样（保留 30/60/90 天）。0.3.45 起不再有行程前台采样服务 |
| 小组件 | 4×2 / 2×2 车况组件（自适应）+ 4×2 控车组件（续航 + 控车/车况时间 + 状态与后备箱/空调摘要，下方锁 / 空调 / 后备箱 / 寻车四枚 24dp 实心图标与 9sp 动作名，50×52dp 点击区；**0.4.9 起图标只从首页那一份映射（`MilanIcons.actionSurfaceImageRes`）取，并统一 24dp、次级灰，两边不会再各写一套**；后备箱随 `trunkOpen` 换开/合双态图标；点按即下发并显示执行中与结果；**0.4.8 起覆盖安装/开机各画两遍、App 首次回前台再强制全量重画，桌面不再停在旧版本那排动作；0.3.61 起覆盖安装/重启/换字体或深色模式/显式刷新都会重画，boot 与显式刷新顺带拉一次车况**） |
| 磁贴 | 电量磁贴、门锁磁贴（点按直接切换）、空调磁贴 |

## 环境

- JDK 17、Android SDK（compileSdk 37、targetSdk 37、minSdk 26）、Gradle 9.9.1 + **AGP 9.6.0-alpha04**（仓库已带 wrapper，发行版走腾讯云镜像）
- AGP 9 内置 Kotlin（**KGP 2.5.0-RC** / KSP 2.3.14 在根 buildscript 覆盖），因此模块不再应用 `kotlin-android` 插件
- 依赖策略：**跟随最新版本（含 alpha/beta/RC）**，Compose material3 显式覆盖到 1.5.0-rc01 以启用 Expressive；升级前先跑 `testDebugUnitTest` + `assembleRelease`
- 单元测试用 Robolectric 4.18，`app/src/test/resources/robolectric.properties` 固定 `sdk=35`（compileSdk 37 尚无对应 android-all）
- 预发布依赖带来的告警要清干净：`enableEdgeToEdge` 已迁移到 `WindowCompat`，Kotlin 2.5 的“未使用返回值”用 `ignoreFailure {}` 显式表达
- 设备需支持 `arm64-v8a`（数美 so 只有 64 位）与 Android 8.0+（minSdk 26）

## 配置（`local.properties`，不进仓库）

```properties
sdk.dir=C:/tools/android-sdk
protocol.appVersion=4.6.1
protocol.rsaPublicKey=MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQ...
# 高德开放平台「Web 服务」Key：首页位置卡的静态图 + 逆地理编码
map.amapKey=********
# 正式签名（本机已配好；keystore/ 与 *.jks 都在 .gitignore 里）
release.storeFile=keystore/milan-release.jks   # 相对仓库根目录，也可写绝对路径
release.storePassword=******
release.keyAlias=milan
release.keyPassword=******
```

`release.storeFile` 相对路径按**仓库根目录**解析（`rootProject.file(...)`），不是模块目录。密钥库、口令都不要提交；`local.properties` 本身已在 `.gitignore` 里。

> **务必备份 `keystore/milan-release.jks` 和口令**。证书 SHA-256 指纹 `74:48:59:FE:…:BC:B1:16`（别名 `milan`，有效期至 2126 年）。密钥一旦丢失，已装机的版本将无法覆盖升级，只能卸载重装并丢失本地数据。

`protocol.*` 由 Gradle 注入为 `BuildConfig.PROTOCOL_APP_VERSION` / `PROTOCOL_RSA_PUBLIC_KEY`；缺失时代码回落到已内置的默认值。

`map.amapKey` 注入为 `BuildConfig.AMAP_WEB_KEY`。Key 必须是高德开放平台的 **Web 服务** 类型（不是 Android/iOS 端 Key）；缺失或配额用尽时位置卡只显示坐标与"导航到车辆"，不影响车况与控车。Web 服务 Key 无法做包名限制，会随 APK 一起分发，建议在高德控制台设置**每日配额与用量告警**，发现异常消耗时直接换 Key。

导航按钮优先高德（`androidamap://`）→ 百度（`baidumap://`）→ 系统 `geo:`。Manifest 的 `<queries>` 声明了 `com.autonavi.minimap`、`com.baidu.BaiduMap`、`com.google.android.apps.maps` 以及三种 scheme；**Android 11+ 不声明的话，系统会把已安装的地图应用隐藏起来，`resolveActivity` 返回 null，表现就是"手机明明装了高德却提示未找到"**。

## 构建

Windows 下请注意 `GRADLE_USER_HOME` 要用反斜杠绝对路径（沙箱环境里默认的 `~/.gradle` 可能不可写）：

```powershell
$env:GRADLE_USER_HOME='C:\Users\Administrator\Downloads\work\lp\.gradle-home'
$env:ANDROID_USER_HOME='C:\Users\Administrator\Downloads\work\lp\.android-home'
.\gradlew.bat :app:assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`；正式包 `:app:assembleRelease` → `app/build/outputs/apk/release/app-release.apk`（已用 `keystore/milan-release.jks` 签名，v2 方案；`local.properties` 里没有 `release.*` 时输出 unsigned 包）。签名信息可查 `.\gradlew.bat :app:signingReport`，校验用 `<sdk>/build-tools/37.0.0/apksigner.bat verify --print-certs --verbose app-release.apk`。

### 提交与发布

```powershell
$env:GRADLE_USER_HOME='C:\Users\Administrator\Downloads\work\lp\.gradle-home'
$env:ANDROID_USER_HOME='C:\Users\Administrator\Downloads\work\lp\.android-home'
# 提交前：单测 + lint，纯门禁，不写文档、不构建 release
pwsh tools/verify.ps1
# 发布：一次 Gradle 调用完成 test/lint/assemble，校验 APK、签名、ABI、hash，复制到 dist
pwsh tools/release.ps1 -Version 0.3.91
```

`release.ps1` 会生成 `docs/releases/<version>.md` 并刷新 `docs/status.md` 自动区；APK 只放 `dist/`，根目录不再堆副本。正常发布要求工作区干净、版本号已提交、`versionCode` 单调前进、tag 尚不存在。`:spike-appstate` 另有 2 个验证用例（不属于提交门禁，改动它才需要跑 `:spike-appstate:testDebugUnitTest`）。

## 界面

信息架构参照特斯拉 App：极简黑白灰、**纯黑底**、无玻璃无模糊；顶部是电量/续航信息卡，次级入口是无卡片全宽行，只有展开后的控制卡才用实心深灰面板。靠字号、留白和 1px hairline 建立层级。

- **首页**：顶部只有车名/刷新与"● 刚刚更新 / N 分钟前"（不显示秒级倒计时） → 信息卡（左侧电量 40sp、右侧剩余续航 34sp、中间 5dp SOC 进度条，下方 2×2 锁止/充电/空调/车身四状态）→ 四个高频动作（锁/空调/后备箱/寻车，无文字；手机上一律 **单行四项**，由 `Grid` 按容器实测宽自适应，只有极窄容器才 2×2）→ 空调、车门与车窗、充电、车辆状态、位置五条**无卡片全宽行**（56dp、1px hairline、chevron，默认只显示状态摘要，点开才展开具体控制卡，同时只展开一条）→ 数据滞后提示。默认首页不显示原始信号入口。数据滞后超过两倍轮询间隔时出现一条可点按刷新的提示，但**不禁用控车**：发指令本身会唤醒车辆。
- **数据**：以大数字做视觉锚点；0.3.88 起不再分“概览 / 充电”，整页一条 `LazyColumn` 连续滚动。0.3.94 按用车顺序重排：主卡（综合能耗 + 近 7 天行驶/总里程）、近 7 天里程、行程摘要、周趋势、上周用电构成、充电（自上次充电/充电习惯/服务端或本地记录）、车辆累计、远程温控与哨兵、原始字段、更新时间；技术口径统一沉到后半段。kWh 总量统一叫“用电”（驱动用电/整车用电/累计用电），只有 kWh/100km 叫电耗。行程摘要只显示云端逐段行程直接给出的平均车速（含停车等待）与最高车速，急加速/急刹/怠速没有字段就不显示；自上次充电只显示充电后里程、电量变化与日均，不推算电量或电耗；充电习惯只在至少两次服务端记录时出现，用平均间隔 + 快慢充各自均功率回答“多久充一次、充得多快”，单次记录不重复成“习惯”。充电段优先服务端记录（起止时间 / 快慢充 / 充电枪输出电量，不估算电费，服务端无 SOC 就不画 SOC），服务端失败时回退本地采样（只显示 SOC 与时间，不按容量折算）。
- **我的**：账户卡 + 设置分组（控车、车辆参数、刷新与后台、数据、关于），行内点按即改值。
- **登录**：品牌 + 单卡片表单 + 白色主按钮。
- **自适应**：页面边距按 `rememberWideLayout(600)` 切换（窄屏 20dp / 宽屏 28dp）；快捷动作网格不再看屏幕宽度，由 `Grid` 在测量阶段按"四格是否放得下 64dp/格"决定 2 列还是 4 列（约合 280dp 容器以上为四列）。卡片与文本均按 dp 布局，不依赖固定像素。
- **图标**：`ui/icons/MilanIcons.kt` 自绘 24dp 网格；锁 / 解锁 / 风扇 / 闪电 / 哨兵五个一级动作走按参考图轮廓描摹的实心 `ic_tesla_*` VectorDrawable（`MilanActionIcon` 统一 tint）；折叠行、卡片标题、卡内状态格与控制按钮走 `MilanCardIcons.kt` 的 `MilanCardIcon`，实心车头 `ic_tesla_car`、导航箭头 `ic_tesla_arrow`、轮圈 `ic_tesla_tire`、双窗 `ic_tesla_window`、车尾 `ic_tesla_trunk`。只有 12dp HeroBadge、chevron 等辅助标记保留 Canvas 线稿/共享 VectorDrawable，不引入 material-icons-extended。旧 3D/白瓷位图与 `ic_tesla_trunk_*`、`ic_tesla_horn` 已删除。

## 目录

```
core/src/main/kotlin/com/milan/b01/      # 纯 Kotlin/JVM，无 Android/Compose 依赖
  protocol/   ProtocolConfig（+ ProtocolEnvironment 注入点）、Crypto、AuthModels、ControlCommand/ControlCommands
  data/       SampleView/Sample（统计入参接口）、ChargeHistory（ChargeSession）、ChargeCycle、TripHistory、
              HistoryAggregator（+ HistorySnapshot）、EnergyReport（含 EnergyParser）、DrivingRecordRange（能耗接口时间窗）、
              ServerChargeHistory（服务端充电记录解析 + 查询窗口）、EnergyDataQuality（数据来源判定）、DataStats（窗口统计）
app/src/main/java/com/milan/b01/         # Android 侧：网络、存储、UI、系统入口
  app/di/     AppUseCases（组合根：装配 Repository、UseCase 与端口实现）
  domain/     RefreshEnergyReportUseCase、RefreshVehicleStatusUseCase、
              ExecuteControlCommandUseCase（三个入口的唯一出口）、ReplayPendingCommandsUseCase、
              LogoutUseCase、ClearCacheUseCase、BackgroundTasks / SurfaceNotifier 端口
  app/        MainActivity、MilanRoot（登录态分流）、MilanShell（车辆/我的 + 底部标签栏）、MilanApplication
  protocol/   AuthApi、HttpTransport、MilanHttp（OkHttp 单例）、ProtocolKeys
  security/   ShumeiSecurityManager、DeviceSecurity（dex 校验、ELF ABI 校验、回调桥）、KeystoreCipher
  data/       SessionRepository、VehicleRepository、VehicleParser、VehicleStatus、SignalTable、OpPasswordStore、
              StatusCache/StatusMirror（唯一快照：SharedPreferences + 排队/执行中相位）、
              SettingsRepository、ControlQueue（待下发指令队列，Room）、
              HistoryRepository + HistoryDatabase（Room v3，StatusSample + PendingControlCommand）
  util/       ignoreFailure、AppScopes（系统回调用进程级作用域）、格式化
  ui/         theme（设计令牌）、icons（自绘图标）、components（卡片/瓦片/提示条/操作密码弹窗）、
              login、home（HomeScreen + HomeCards）、data（DataViewModel + 首页数据卡状态）、profile
  work/       StatusRefreshWorker（后台车况 + 采样落库）、ControlWorker（小组件/磁贴的一次性控车）、
              ControlWork（按队列 id 命名）、WorkManagerBackgroundTasks（BackgroundTasks 实现）
  widget/     ControlWidget（Glance）、WidgetTokens（小组件令牌，源自 ui/theme）、
              SurfaceRefresher（小组件 + 三个磁贴的统一刷新）
  tile/       StatusTileService、LockTileService、AcTileService
benchmark/    com.android.test 模块：StartupBenchmark（冷启动 / 帧耗时）、BaselineProfileGenerator（两条旅程）
docs/         perf-and-stats-spec.md（验收合同）、review/（优化审查与修复记录）
```

## 模块划分（2026-11）

- **`:core` 纯 Kotlin/JVM**：协议常量与请求加密、能耗解析、充电周期、窗口聚合。不依赖 Android、Compose、Room。
  - `ProtocolConfig.environment`：构建期参数（`protocol.appVersion` / `rsaPublicKey`）由 `MilanApplication` 从 `BuildConfig` 注入，:core 自己回落到内置官方默认值。
  - `SampleView`：统计只声明 `vin/atMs/soc/charging/odometerKm` 五个字段，:app 的 Room 实体 `StatusSample` 直接实现它——数据页热路径不复制对象，也不把 Room 拖进 :core。
  - `org.json` 用 `compileOnly + testImplementation`：真机用 Android 框架实现，JVM 单测用 Maven 真实实现，APK 里不会多一份重复类。
  - `NoAndroidDependencyTest` 守住边界：运行期 classpath 不许出现 `androidx*/com.android*/android.jar/robolectric`，源码不许 `import android.`/`import androidx.`。
- **`:app`**：网络（OkHttp）、存储（Room/DataStore）、UI（Compose）、系统入口（Worker/小组件/磁贴）。只保留真正依赖 Android 的测试。
  - `ArchitectureBoundaryTest` 守住内部方向：`domain` 不 import `widget`/`work`/`ui`/`app`，`data` 不 import `domain`，`protocol` 不 import 存储与系统入口。端口实现只在 `app/di` 组合根接起来。

## 分层：入口只调 UseCase（2026-11）

三个 UseCase 是"同一件事只有一个实现"的落点，`app/di/` 包内手写组合根 `AppUseCases` 负责装配（不引入 Hilt）。`domain` 只依赖 `data` 与端口，不反向 import `widget`/`work`；`ArchitectureBoundaryTest` 守住这条方向。

| UseCase | 谁调 | 做什么 |
| --- | --- | --- |
| `RefreshEnergyReportUseCase.execute(rangeDays, vehicleId?)` | `DataViewModel.refresh()` | 读 Session → 读 Settings → 本地快照 → 远程能耗，返回**不可变** `EnergyReportResult`（含 `EnergyDataQuality` 标记） |
| `RefreshVehicleStatusUseCase.execute(vehicle?)` | 首页轮询、`StatusRefreshWorker`、下拉刷新 | 取车况 → 解析 → 叠加乐观状态 → 写 `StatusMirror` → 落采样 → 刷新小组件/磁贴 |
| `ExecuteControlCommandUseCase.enqueue / executeInline` | 控车小组件、门锁/空调磁贴、首页控车按钮 | 在途去重（`ExistingWorkPolicy.KEEP`）→ 标记执行中 → 入队 `ControlWorker` / 直接下发 → `Accepted` / `Ignored` |

为什么值得这么拆（而不是"多一层转发"）：

- **数据页的热路径不再散在 ViewModel 里**：`DataViewModel.refresh()` 只剩"调 UseCase + 把结果映射成 `DataUiState` + 打 trace"，
  `toUiState(previous)` 是纯函数（`EnergyReportResultMappingTest` 逐条锁住"本地失败保留旧数、远端失败保留旧报表、未选车清空"的规则）。
- **推送节流从"每处各写一遍"变成实例参数**：`RefreshVehicleStatusUseCase(minPushIntervalMs)`。首页传 60s（30s 一轮轮询里没变化就不重建 RemoteViews），
  后台 Worker 传 0（每次都推）。因为节流是实例状态，每次 `AppUseCases.refreshVehicleStatus()` 都返回新实例，避免 Worker 吃掉首页的节流窗口。
- **控车入口的统一带来两个真实修复**：首页从"各自发请求"改成走同一个 UseCase 后，也享受在途去重与"执行中"标记（小组件不会在首页控车时显示旧状态）；
  UseCase 内 `finishControl` 通过 `SurfaceNotifier` 端口触发，磁贴不必再等 2 分钟 TTL 才恢复。
- **纯逻辑仍然下沉到 `:core`**：`EnergyDataQuality` 与判定函数放在 `core/data/`，纯 JVM 测 6 例，不依赖 Android。

## 首页数据卡 MVI（2026-11；0.4.61 删除全屏数据页）

全屏数据页已删除，`DataViewModel` 只服务首页「用车数据」折叠卡，但状态层仍沿用**单状态流 + 单一意图入口**：

- `DataIntent`：`Refresh`（回到前台，有请求在途就忽略）、`ForceRefresh`（刷新按钮/重试，取消在途再取）、
  `DismissError`。
- `DataUiState`：`report`、`isLoading`、`error`、`windowDays`（固定 30 天，只给本地记录），
  以及 `stats: DataStats`、`sourceQuality: EnergyDataQuality`（"谁算的"）等数据字段。
- `val state: StateFlow<DataUiState>` + `fun onIntent(intent: DataIntent)`；`_state` 是唯一的可变状态，
  所有变更都是 `_state.update { it.copy(...) }`，**没有第二个 `MutableStateFlow`，也没有 `var refreshJob` 之类的字段**。

车端统计只保留一个来源：`report`。以前还有 `dataQuality`（`TRUSTED / FALLBACK_ZERO_TREND / EMPTY`）表示
"服务端趋势全 0 时退回本地聚合"，但本地口径含充电损耗、不含驻车，和车端数字对不上，摆在大数字与趋势位置
只会让用户以为车在异常耗电。现在服务端缺字段就显示"—"或"暂无"，不再用本地估算顶替。

三个具体的收益（都不是"风格问题"）：

1. **窗口统计不再在重组里算**：以前 `weekSessions/rangeSessions/weekEnergyKwh/localCost` 是 `by lazy`，
   看着只算一次，但任何 `copy()`（比如刷新返回新 report）都会换掉 state 实例、让 lazy 全部作废重算，
   而重算内容是过滤整个窗口的充电记录。现在 `DataStats`（`core/data/DataStats.kt`）只保存
   `HistoryAggregator` 按同一窗口切好的充电会话引用，不再提供第二套窗口过滤/重算函数；
   逐段行程已从数据页移除，不再请求或展示；电量、电费、行程耗电已删除，不再从本地推算。
2. **服务端充电总量不再参与 UI**：`DataChargeSections` 删除后，`sumServerChargeEnergy()` 与
   `DataUiState.serverChargeEnergyKwh` 一并删除；首页数据卡只读 `report` 的三项数字，不再对充电会话求和。
3. **数据页专用组件整体删除**：`DataScreen`、趋势图、充电记录、原始字段、车辆累计明细与专属测试全部移除；
   `DataOverviewSections` 只保留首页仍在用的 `OverviewHero` / `EnergyHero` / `HeroStat`。

容易被忽略的时序细节：**在途请求的守卫放在状态里**。取消是协作式的：旧协程被 `collectLatest` 取消后，
已经跨过挂起点的收尾代码仍可能写一次 state。`DataUiState.loadToken` 是控制面字段（界面不读），写入前
比对一次即可，因此不需要 `var refreshJob` / `var reloadSeq`。测试 `DataViewModelIntentTest` 用一个
"吞掉取消异常仍返回旧结果"的假 Loader 直接覆盖了这条。

## 控车指令队列（2026-11）

小组件与磁贴的点击只有一次同步回调，返回之后进程随时可能被回收，而 WorkManager 的调度
可能延后几百毫秒、也可能延后到 Doze 结束。之前"点了没反应"在本地没有任何痕迹，也无从补发。

现在每条后台指令都先落一张 `pending_control` 表（Room v4）：

| 字段 | 用途 |
| --- | --- |
| `id` | 主键，同时是这条 Work 的唯一名 `milan_control_<id>` |
| `commandType` | 指令名（`ControlCommands` 的 label），指令表仍是 `:core` 里的唯一事实来源 |
| `vehicleId` | 入队时的选中车 |
| `createdAt` | 补发顺序 |
| `startedAtMs` | Worker 真正开始下发的时刻（v4 新增）；裁决窗口从这一刻算 |
| `status` | `PENDING → RUNNING → SUCCEEDED / EXECUTED / FAILED / UNCERTAIN` |
| `retryCount` | 补发次数，上限 3 |

状态机四句话：

1. **入队**（`ExecuteControlCommandUseCase.enqueue`）：写 `PENDING` → 入队 → 界面显示**"已排队"**；
2. **Worker 真正开始**（`ControlWorker.doWork` 在校验会话/密码之后）：写 `RUNNING` + `startedAtMs` → 界面切**"执行中"**；
3. **拿到回执**：写 `SUCCEEDED`（失败写 `FAILED`）→ 界面回到可点状态；
4. **执行被打断**（进程被杀 / 页面切走导致协程取消）：写 **`UNCERTAIN`**，界面显示**"结果确认中"**并**禁用按钮**。

为什么要区分"已排队"和"执行中"：这两件事在系统里确实不是一回事。之前的实现入队即写"执行中"，
用户看到"解锁中…"而实际指令还排在被延后的队列里——是这个功能里最容易自我欺骗的地方。

补发（`ReplayPendingCommandsUseCase`）的触发点是**回到前台**（`MainActivity.onResume`）与
**后台刷新**（`StatusRefreshWorker` 每次执行开头）。三条硬规则都不是可调参数，是安全约束：

- 只碰 `PENDING`。`RUNNING` 代表**可能已经下发**，重发一次门锁就是事故；所以 `executeInline`（首页同步路径）
  写入后立刻置 `RUNNING`，崩溃时停在 `RUNNING`，正好不会被补发。
- `retryCount < 3`，且计数在**补发时**自增而不是 Worker 里：Worker 可能压根没被启动（进程被杀、系统延后），
  那种情况不该消耗重试次数。
- 有指令正在执行时**整轮跳过**：控车不是幂等操作，不能和正在等回执的那条并发。

`ExistingWorkPolicy.KEEP` 的去重保留了，但工作名从"按指令名"改成"按队列 id"：这样同一条记录的重放
会被 WorkManager 自己挡掉，而不同记录/不同指令互不干扰。若继续用指令名命名，就会出现
"原入队（指令名）已排队 + 重放（id）再插一份"同一行跑两遍的情况。

数据层与调度层是分开的：`ControlQueue` 只做落库/改状态/取待补发（不碰 WorkManager），
所以 `ControlQueueTest` 用真 SQLite 验证的是**SQL 条件本身**（`status = 'PENDING' AND retryCount < 3 ORDER BY createdAt`），
而不是"mock 说它返回了什么"。`MilanDatabaseMigrationTest` 则手工造一个 v2 库文件、用真实的迁移打开它——
`MIGRATION_2_3` 的 SQL 与实体差一个 `NOT NULL` 就会在用户设备上抛
`Migration didn't properly handle`，这类问题构建期完全看不出来（`exportSchema = false`）。

**未做**：网络恢复时补发。它需要常驻的 `ConnectivityManager` 回调与额外权限，而 WorkManager 本身已有联网约束，
收益与"回前台 + 15 分钟周期"重叠；真要加，也应优先在 `StatusRefreshWorker` 里判断连通性而不是注册进程级监听。

### 取消之后：`UNCERTAIN` + 遥测事后裁决

取消一条正在下发的指令时，本地**没有任何证据**：请求可能已经到了车端，也可能没发出去。
写 `CANCELLED` 是在替车端宣布"没执行"——用户据此再点一次，门锁/后备箱就会下发两遍。所以这里不再写终态：

- **写 `UNCERTAIN`**（`ControlWorker` 与 `ExecuteControlCommandUseCase.executeInline` 两条取消路径都改），
  同时把 `startedAtMs` 留在行上，并把镜像切到"结果确认中"（`StatusMirror.markUncertain`）。
  界面三处（小组件状态行、门店锁/空调磁贴副标题、首页四宫格）显示"结果确认中"，按钮置灰。
- **由车况快照裁决**（`AdjudicateUncertainCommandsUseCase`，挂在 `RefreshVehicleStatusUseCase` 里）：
  每次成功拿到车况后，若存在 `UNCERTAIN` 行，就按 `ControlAdjudication` 的规则逐条对照遥测——
  上锁/解锁→`locked`、空调→`acSwitch`、后备箱→`bbcmBackDoorStatus`、车窗→车窗信号（**没有任何车窗信号时算"无法观测"**）、
  哨兵→`sentryMode`、充放电→`chargeState`。
  - `MATCH` → `EXECUTED`（遥测确认，与"拿到成功回执"的 `SUCCEEDED` 区分）；
  - `MISMATCH`／`UNOBSERVABLE` 且**距开始下发已超过 10 分钟** → `FAILED`；窗口内继续等（车端遥测本来就慢几十秒）。
  - 快照比指令还旧（`capturedAtMs < issuedAtMs`）时**一律不判**：旧快照证明不了这条指令。
- 裁决用**原始遥测**（`observed`）而不是叠加乐观状态的 `effective`。用后者会自我确认：乐观映射把"上锁"写成已上锁，
  于是每次取消都"成功"。
- 裁决钩子的落点：需求原文写的是 `StatusRefreshWorker`，实现上放在它调用的 `RefreshVehicleStatusUseCase` 里。
  理由是这个 UseCase 同时服务 Worker（15 分钟）、首页轮询（默认 30 秒）和小组件刷新——只挂在 Worker 上的话，
  用户打开 App 也得等十几分钟才看到"结果确认中"消失。

规则被抽成纯函数（`ControlAdjudication`）而没有留在 catch 块里，是为了能枚举验证：
`ControlAdjudicationTest`（9 例，纯 JVM）覆盖每种遥测对照与时间门控，
`AdjudicateUncertainCommandsUseCaseTest`（4 例，真 SQLite + 真镜像）覆盖 EXECUTED / 等待 / FAILED / 旧快照四条路径。

**未做：指令序号门控**（覆盖"回执乱序"与"并发指令最终状态不一致"）。目前只做了**快照新鲜度**门控
（快照时刻 ≥ 指令发出时刻），这解决了"拿旧状态裁决新指令"这一类错判；真正的单调序号需要在
`StatusMirror` 里为每次快照与每条指令各记一个单调递增号，并在快照乱序到达时丢弃旧号——
本项目只有单指令串行下发（有在途指令时整轮跳过），暂时构造不出并发乱序，故不引入。

## 小组件：Glance 与令牌（2026-11）

`ControlWidget` 是 Jetpack Glance（`glance-appwidget 1.3.0-alpha02`），没有 `RemoteViews` 代码：
它是 `GlanceAppWidget` + `provideGlance { provideContent { … } }`，
清单里挂的是 `GlanceAppWidgetReceiver`，`appwidget_info` 的 `initialLayout` 指向 Glance 自带的
`glance_default_loading_layout`。数据源仍是 `StatusMirror`（同步 SharedPreferences），
点击仍是 `actionRunCallback` → `ControlWorker` 入队，与界面共用同一条 UseCase 路径。

### 4×2 控车卡：理想式信息/控制卡（0.3.43 → 0.3.44 → 0.3.49）

0.3.42 的车辆主视觉被用户明确否决：4×2 只有 250dp 宽，车图占掉一半后，状态和动作反而要抢地方。
0.3.43 按理想汽车车控卡的路径重排——**不放车辆图，先给信息与控制**；0.3.44 按真机反馈把
车况列（时间/锁止/后备箱空调摘要）整体移到右侧，续航留在左侧。0.3.49 曾把第二个动作
从“开窗通风”换成“开后备箱”；0.3.80 再按特斯拉首页改成四个纯图标动作。

- 左侧：`502 km` 续航主数字（24sp 加粗，`km` 13sp 下沉）；
- 右侧：车况列整体右对齐——顶部 `控车 18:05` / `车况 18:05`，下面 6dp 状态点 + 11sp 状态文字，
  再下面是 `后备箱已关 · 空调关` 控制摘要；已上锁绿、未上锁灰、充电绿、失败红、执行中/待确认灰；
- 3dp SOC 细条保留，不显示电量百分比（延续 0.3.13 的“续航为主数字”）；
- 下方四个 50×52dp 点击区：**锁 / 空调 / 后备箱 / 寻车**，22dp 实心 `ic_tesla_*` + 9sp 动作名；点按直接下发，不打开 App；
- 动作的下一步由图标与无障碍文案表达：未上锁显示开口锁并发“上锁”，后备箱已关发“开后备箱”，寻车发“鸣笛寻车”；状态未知则禁用。

时间标签不是装饰，它把“这次看到的是什么”说清楚：

- `lastControlAtMs > updatedAtMs` → 显示 `控车 HH:mm`，表示控制字段刚被这次指令翻转；
- 否则显示 `车况 HH:mm`，表示最近一次完整车况同步；
- `StatusMirror.noteSuccess()` 用同一个 `now` 写 `control_effect_at` 与新增的 `last_control_at`，
  但**只写锁止/车窗/空调/后备箱/哨兵五个控制键**，SOC、续航、位置保持原值。
刷新路径继续按 0.3.41 的边界执行，不因为加了时间标签就退回全量刷新：

- 控车成功：`ControlWorker` 只 `noteSuccess + finish`，随后 `SurfaceRefresher.refreshAll()` 让小组件
  用刚翻转的控制字段重绘；
- `AcceptedUnconfirmed`：才拉一次 `RefreshVehicleStatusUseCase`，用于裁决“已发出但没回执”的指令；
- 失败/重试耗尽：只写失败文案，不刷新无关的 SOC/续航/位置；
- 后台仍由 `StatusRefreshWorker` 周期拉整份车况，首页 `RESUMED` 时轮询，这两条才会推进 `updatedAtMs`。

版式预览见 [`docs/shots/control-widget-344.png`](docs/shots/control-widget-344.png)（250×148dp，
Robolectric 下的 Compose 版式图，不是 Glance 真机截图）。`ControlWidgetCopyTest` 新增后备箱动作与
`vehicleDetail` 用例，`StatusMirrorTest` 锁住“控车时间保留、effect 过期不闪回”。真机仍要复核
4×2 宿主高度与 `glance-appwidget 1.3.0-alpha02` 的 RemoteViews 渲染。


小组件的颜色与圆角**只从 `ui/theme` 令牌推导**（`widget/WidgetTokens.kt`）。之前两个组件各自写了 8 个
`Color(0xFF…)`，已经和主题漂移：卡片底 `0xFF17171A` vs 主题 `0xFF141416`、告警红 `0xFFFF6B62` vs
`0xFFFF453A`。这类偏差不会被任何测试或 lint 抓到，只会在"改主题时小组件没跟着变"时暴露，
所以现在只剩一处转换（`ColorProvider(token)`），布局读 `WidgetTokens.primary` 等语义名。

**没有套 `GlanceTheme`**：Glance 的 `GlanceTheme.colors` 是 Material 的语义色板（`primary/surface/…`），
而这套界面是纯黑白灰 + 三处功能色，每个颜色在布局里都已按语义显式指定（"电量数字用白、单位用三级灰"）。
套一层默认的 Material 色板只会多一层与视觉无关的间接；真要动态取色需要先改设计方向，不是换个包装。
这一点与需求原文（"用 GlanceTheme 重写布局"）不同，原因记在这里，避免以后有人以为漏做。

### 首次渲染耗时：未测量（不要当成已优化）

需求要求的"迁移前后首次渲染对比"**无法在本机得出结论**：`adb devices` 为空，没有设备可跑
`gfxinfo` / Macrobenchmark。而且 StatusWidget 早在本次需求之前就是 Glance，
"迁移前"的 RemoteViews 版本已经不存在于仓库历史里——现在能比的只有"改令牌前后"，那也不涉及渲染路径。

有设备时按下面的步骤读数，两组对比要**同一台机器、同一启动器、同一组件尺寸**：

```powershell
# 1) 让组件重建 20 次，抓帧时间（需要先把组件放到桌面）
adb shell am broadcast -a android.appwidget.action.APPWIDGET_UPDATE -n com.milan.b01/.widget.ControlWidgetReceiver
adb shell dumpsys gfxinfo com.milan.b01 reset
# 反复触发上面的 broadcast，然后：
adb shell dumpsys gfxinfo com.milan.b01
# 看 Janky frames / 50th / 90th / 95th percentile，这是"组件宿主进程内"的绘制耗时

# 2) 端到端（含 Glance→RemoteViews→宿主 IPC）：Macrobenchmark 的 FrameTimingMetric
.\gradlew.bat :benchmark:connectedBenchmarkAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.milan.b01.benchmark.StartupBenchmark
```

判据：Glance 版 90th percentile 帧时间不超过 RemoteViews 版的 1.2 倍且无明显 jank 增量，
才算"没有引入可感知延迟"；否则按需求回退。**当前状态记为「未验证」**。

## 可靠性设计（2026-11 加固）

- **鉴权续期**：`VehicleRepository.attempt` 把刷新后的凭证作为重试入参，不再用闭包里捕获的旧 token；续期只做一次，控车这类非幂等请求只在 401/403 时重试（`VehicleRepositoryAuthTest` 锁住）。
- **控车去重**：每条指令一个唯一 Work 名 + `ExistingWorkPolicy.KEEP`，同指令重复点按被系统去重、不同指令互不取消；有指令在途时小组件/磁贴点击直接忽略，被取消时写「已取消」而不是等 2 分钟 TTL。
- **会话隔离**：`SessionRepository.sessionEpoch` 在登录/登出时递增，`ExecuteControlCommandUseCase` 与 `ControlWorker` 用「账号 + 车辆 + 代次」比对网络返回后的会话；旧会话只结旧队列行，不再写事件账本、镜像或桌面。队列行另有 `pendingId → sessionEpoch` 旁路账本，`ControlWorker`、`ReplayPendingCommandsUseCase` 与裁决器在发送/补发/裁决前核对，同账号重登后的旧 PENDING 行也不会被执行。
- **轮询生命周期**：首页轮询挂在 `repeatOnLifecycle(RESUMED)`，切后台后停止，交给 15 分钟的后台 Worker。
- **副作用节流**：车况无变化时不再重建小组件/刷磁贴（至少 60s 一次兜底），Room 过期清理改为每进程每天最多一次。
- **凭证保护**：`accessToken/refreshToken/signKey` 与操作密码都经 `KeystoreCipher`（AES-256-GCM + Android Keystore）加密后落盘，历史明文会在下次登录时自然迁移。
- **行程入口删除（0.3.45）**：云端逐段接口不返回、本机采样又缺回程，行程页只剩残缺数据；已移除数据页“行程”分栏、`TripCollectorService` 前台采样、登录/前台启动与“我的”里的行程记录开关。数据刷新不再请求云端行程接口，也不再读本机行程表；旧采样表保留，清空缓存/退出登录仍会一并清除。
- **充电周期摘要**：`data/ChargeCycle.kt` 用「最近一次充电结束的采样 → 当前采样」直接做差，给出该周期的里程增量与 SOC 变化；不推算电量/电耗，正在充电时基点自动回退到上一次已结束的充电。
- **能耗取数对齐 leapauto**：`mileage/energy/detail`（毫秒窗口，近 7 天从 7 天前 0 点起）给近 7 天每日里程、累计能耗、总里程、提车天数；`getLastNweeks100kmECAndRank` 给综合能耗、近 6 周趋势与排名；`getLastweekEC` 用上周一 0 点 → 上周日 23:59:59（秒）给上周构成。三段各自失败只影响自己那段，主体失败时回退"提车至今"的同一明细接口；三段都拿不到才报错。
- **退出登录 / 清空缓存**：`LogoutUseCase` 停后台任务 → 清操作密码/快照/历史/会话 → 刷新界面；
  清空缓存只删快照与历史，随后也立即刷新。两处都走 `widget/SurfaceRefresher`，桌面与磁贴不会留旧数据。
- **登录态**：`SessionRepository` 的读取在 IO 线程；`GatewayAuth` 的 `equals` 按内容比较（`signKey` 用 `contentEquals`）。

## 性能与统计基线（2026-11）

- 验收合同：[`docs/perf-and-stats-spec.md`](docs/perf-and-stats-spec.md)（SLI 预算表、统计口径表、守恒律阈值、G1–G7 门禁）。
- **数据页读取**：`HistoryRepository.snapshot()` 一次窗口查询 + 一遍聚合，取代原先同一窗口上的 10 次 `dao.since()`（`trips` / `chargeSessions` / `mileageDelta` 各被算两遍）。查询窗口取「数据窗口」与「30 天充电周期」中更宽者，再留 12h 会话回看余量。
- **写入路径**：保留天数在 Room 事务之外读取，过期清理也移到事务外；轮询空转（没插新采样）时完全不读设置。`DataStore` 的文件 IO 不再跨在写锁里。
- **快照只留一份**：`StatusCache` 原先同时写 DataStore 与 SharedPreferences 两份相同快照，DataStore 那份**没有任何读取方**（小组件/磁贴都只能同步取数），却在前台每 60 秒写一次。现在只保留 SharedPreferences 镜像，顺带消除两份快照不一致的风险。
- **读取线程**：`SettingsRepository` / `SessionRepository` 的 Flow 统一 `flowOn(Dispatchers.IO)`，`deviceId()` 也在 IO 上——主线程不再直接读 DataStore。首页首帧 seed 唯一的 `StatusMirror.peek()` 走 `HomeMirror.peekOnIo()`，首次 `getSharedPreferences` 不再占 Main；`DataViewModel` 与 Glance/磁贴的同步读保持原样。
- **G4 门禁常驻**：debug 构建在 `MilanApplication` 打开 StrictMode（`detectDiskReads/Writes/Network`，只记日志不崩溃），主线程 IO 会出现在 logcat 而不是靠读代码猜。
- **重组路径**：`DataUiState` 的派生值（窗口会话 / 统计数据）改为每个 state 实例只算一次，不再在每次重组里过滤求和。`nowMs` 是唯一不随数据取回的时钟：只在页面恢复或手动刷新时更新，不为相对时间起每分钟 ticker。
- **分段计时**：`DataViewModel.refresh()` 打 `refreshEnergyReport` 总段，UseCase 内再分 `readSession` / `localSnapshot` / `remoteEnergy` / `remoteChargeHistory` 四段；数据页已不再读设置，`readSettings` section 随依赖一起删除。
- **聚合可测**：窗口与聚合逻辑抽到纯函数 `HistoryAggregator`（`queryFrom` 与 `aggregate` 共用同一套窗口常量），`HistoryConservationTest` 锁窗口入界与里程边界；当前版本不再断言 kWh，也不再用 `ΔSOC×容量` 对账。
- **解析契约**：`EnergyParserContractTest` 锁住"每段数据只来自它自己的接口"——里程只认 `detail[day/accumulatedMileage]`，周趋势只认 `weeklyEC[weekStart/weekEnd/hundredKmEC]`，构成只认 `driverEC/acEC/otherEC`；接口多返回一个更长的无关数组不会再把趋势或构成顶掉，字段缺失返回 null 而不是猜一个数字。
- **时间窗单测**：`DrivingRecordRangeTest` 锁住近 7 天从 7 天前 0 点起（不是 `now-168h`）、上周为上周一 0 点 → 上周日 23:59:59，周一/周日晚边界都不滚动。
- **刷新时机**：数据页与首页一样按 `repeatOnLifecycle(RESUMED)` 刷新，切回标签页必定重新取数（不再依赖"只加载一次"的标记）。
- **界面刷新收敛**：小组件 + 三个磁贴的刷新统一走 `widget/SurfaceRefresher`，后台刷新、退出登录、清空缓存、控车收尾四处共用，避免再出现"清了数据但桌面还挂着旧电量"。
- **度量设施**：新增 `:benchmark` 模块（Macrobenchmark + baseline profile 生成器），app 增加 `benchmark` 变体（压缩同 release、debug 签名）与 `profileinstaller`。
- **Baseline Profile 已接线**（插件 `androidx.baselineprofile` 1.5.0，`:app` 与 `:benchmark` 都应用；`:app` 用 `baselineProfile(project(":benchmark"))` 指向生成器）。两条旅程见 `BaselineProfileGenerator`：冷启动→首页、首页→数据页→能耗趋势（含一次滚动）。

```powershell
# 需要连接真机/模拟器，才会真正执行测量
$env:GRADLE_USER_HOME='C:\Users\Administrator\Downloads\work\lp\.gradle-home'
.\gradlew.bat :benchmark:connectedCheck          # 冷启动 / 帧耗时
.\gradlew.bat :app:assembleBenchmark             # 被测包（无设备也能编译）

# 生成并回写 profile（默认关，见下）：插上设备后二选一
.\gradlew.bat :app:assembleRelease -PbpAuto=true      # assemble 顺带生成
.\gradlew.bat :app:generateReleaseBaselineProfile     # 只生成
```

产物：`app/src/release/generated/baselineProfiles/baseline-prof.txt`（`saveInSrc = true`，会被打进 release APK；
`dexLayoutOptimization` 同时打开）。**没有设备时 G5 记为「未验证」，不能写成「已优化」。**

实测得到三条硬事实，都写进构建脚本的注释里，避免下次再按"应该可以"去猜：

1. **采集必须用设备**。`automaticGenerationDuringBuild = true` 会让 `:app:assembleRelease` 依赖
   `:benchmark:collectNonMinifiedReleaseBaselineProfile` → `:benchmark:connectedNonMinifiedReleaseAndroidTest`，
   无设备时报 `com.android.builder.testing.api.DeviceException: No connected devices!` 并构建失败。
   采集是"跑插桩测试采方法覆盖"，不是编译期静态分析，所以"默认开启 + 离线可构建"这两个要求在无设备的机器上不可兼得。
   因此默认 `false`，设备到位后用 `-PbpAuto=true`。
2. **插件只给 release 变体接线**。`:app:tasks --all` 里只有 `generateReleaseBaselineProfile` /
   `copyReleaseBaselineProfileIntoSrc` / `mergeReleaseBaselineProfile`，**没有** benchmark 变体的对应任务；
   `assembleBenchmark` 因此不会触发采集（离线也就不会因它失败）。profile 属于 release 产物，benchmark 只负责测量。
3. **生成器不注入凭证**。旅程二依赖设备上已有登录会话：生成前先手动登录一次，否则两次旅程都停在登录页，
   profile 只会覆盖登录界面。

历史版本见 [`docs/releases/HISTORY.md`](docs/releases/HISTORY.md)。

## 已知限制

- 极验（Geetest）WebView 方案已接入（`ui/login/GeetestCaptchaDialog`）；服务端 `riskType` 变化时需要复验页面脚本。
- `shumei.dex` / `libsmsdk.so` 为第三方 SDK 二进制，请勿公开分发。
- 小组件、磁贴、Doze 后台刷新的实际表现需真机验证。
- lint 当前 0 error / 0 warning；targetSdk 跟进到 37 后仍需真机复核系统行为。
- **首页信息卡是纯 Compose 布局**：电量/续航/SOC 条/2×2 状态均由 `VehicleStatus` 真实字段绘制，不含车图、不依赖图片资产；本机无真机/模拟器，截图来自 Robolectric NATIVE，最终屏幕观感需真机确认。
- **服务端充电历史接口尚未在国内账号真机验证**：契约来自零跑云端公开文档（`charge/daily/detail/page`），国内走 `appgateway.leapmotor.com`，`vin/timeZone/startTime/endTime/pageNum/pageSize` 全部参与网关 HMAC-SHA256；若服务端返回业务拒绝，界面会回退本地采样并显示“服务端充电记录读取失败”的原因。首次真机刷新时重点看这条提示。
- **行程页已删除（0.3.45）**：CN 云端逐段接口不返回、本机采样又缺回程，继续展示只会留下“数据太少 / 少一段”的残页；已移除行程分栏与 `TripCollectorService`。`trip_samples` 表从未有生产写入，P2-4 已在 v10 迁移中删除；清空缓存/退出登录只清采样与事件账本。
- **服务端充电记录不含起止 SOC**：只显示起止时间、AC/DC 与充电枪输出电量；未接入实际电费账单，也不再保存电价/电池容量去估算电费。
- **位置卡按 GCJ-02（高德坐标）直接展示**，与官方 App 的底图口径一致。若实车位置整体偏移约 500m，说明车端给的是 WGS-84，需要在 `map/AmapUrls.kt` 增加纠偏后再展示；当前未做，避免把正确的 GCJ-02 二次偏移。
- 静态图按坐标取整缓存（约 11m 粒度），车辆移动不到一个街区时复用同一张图；地址缓存同粒度，避免停车时 GPS 抖动反复消耗逆地理配额。
- 导航按钮依赖手机已安装高德、百度或系统地图；三者都没有时只提示安装，不回退网页导航。Android 11+ 的包可见性已在 Manifest 声明高德/百度/geo；若以后要支持腾讯地图等其它 URI，需要补对应的 scheme 与包名。
- **性能结论目前都是结构性的**：`adb devices` 为空，冷启动 / 帧耗时 / `baseline-prof.txt` / StrictMode 读数一律记「未验证」，不要当成已经快了多少。
- **服务端口径不可控**：三个能耗接口都是车端统计，字段缺失时客户端只显示"—"/"暂无"，不再用本地估算兜底；原始字段折叠里保留服务端原值供排查。
- `proguard-rules.pro` 对 `protocol.**` / `data.**` 是全量 keep（体积与 R8 优化都有代价），收窄需要真机跑遍所有页面才能确认不依赖反射，暂不动。
- **待裁决态有上限，也有盲区**：`UNCERTAIN` 由 10 分钟窗口裁决，界面标记另有 15 分钟 TTL 兜底；
  `鸣笛寻车`、`解锁充电枪` 在车上没有对应状态字段，永远只能"窗口耗尽按未确认结案"（写 `UNVERIFIED`，
  文案是“无法确认”而不是“失败原因”）。这两条指令的真实执行结果在本项目内不可证——不是没做，是做不了。
  后备箱/车窗是瞬态动作：到期仍 `MISMATCH` 也只写 `UNVERIFIED`，因为用户可能已经手动把它恢复原状；上锁/空调/哨兵/充电这类锁存状态到期不变仍判 `FAILED`。
- **未做指令序号门控**：见上一节末段，单指令串行下发时不构成实际问题。
- **小组件是 Glance，没有迁移前版本可比**：`ControlWidget` 从一开始就是 `GlanceAppWidget`（无 `RemoteViews` 代码）。因此"Glance 是否比 RemoteViews 慢"在本项目里无法对照测量；有设备时按「小组件：Glance 与令牌」一节的命令读数，当前记为「未验证」。
- **Glance 没有局部更新**：每次 `updateAll` 都是整棵树重组 + `RemoteViews` 重编。本项目的推送已按"车况无变化不重建 + 至少 60s 一次兜底"节流，并把 30s 轮询限制在页面可见时；但给组件加高频动效/秒级倒计时会立刻变成可感知的耗电。
- **`SizeMode.Responsive` 的首帧可能先按默认尺寸布局**：`LocalSize` 回调到达前会用初始尺寸，重启启动器时能看到一次重排（2×2 ↔ 4×2）。这是 Glance 的既有行为，不是本项目引入。
- **Glance 未在 targetSdk 37 真机验证**：`glance-appwidget 1.3.0-alpha02` 属预发布版本，单元测试用 Robolectric `sdk=35`；组件在 37 上的行为（尤其 `updatePeriodMillis` 调度与 `requestListeningState`）需要真机复核。
- **磁贴刷新仍走 `TileService.requestListeningState`**：`StatusRefreshWorker` 里同步刷新磁贴是"尽力而为"，Doze 下可能被延迟；组件本身有 `updatePeriodMillis=30min` 的兜底。
- **AppState（Alpha）没有替代 `StatusMirror`，本轮也没迁移**：`androidx.appstate.statestore:statestore` /
  `statestore-datastore` / `androidx.appstate.transform:transform`（`1.0.0-alpha02`，2026-11-04）**确实存在且可解析**，
  最小验证放在独立模块 `:spike-appstate`（`:app` 不依赖，Alpha 不进生产路径）。实测：进程死亡后能恢复（JVM 内 6ms），
  无 UI 上下文能同步读（29us）；但**冷启动时恢复未完成只能读到默认值**，小组件首帧会空，而 `StatusMirror.peek()`
  同步读 SharedPreferences 首帧就是真值。加上"同进程同文件只能一个活跃 DataStore""持久化键必须是具名 key 类"
  两条硬约束，判定为**不值得迁**。Glance `provideContent` 内部可读性与真机耗时均**未验证**（无设备）。
  细节见[修复记录](docs/review/2026-11-17-修复记录.md)最后一章。
- **首页快捷动作网格用了实验期 API**：`Grid` 在 `foundation-layout 1.12.1`（BOM `2026.09.00` 映射）里仍是
  `@ExperimentalGridApi`，`QuickControls` / `quickColumns` 因此带 `@OptIn`。Compose 1.13 序列目前只有
  `1.13.0-rc01`（无稳定 1.13.0），该版类清单里 `ExperimentalGridApi` / `ExperimentalFlexBoxApi` 已消失（即转正）；
  等稳定 1.13 出来可以删掉这两处 `@OptIn`，逻辑不用改。为了一个 RC 版去动 `material3 = "1.5.0-rc01"` 的显式覆盖不划算，本轮没升。
- **快捷动作现在是单行四项，只在 JVM 里验证过**：最小格宽取下限 64dp（= 图标本身），所以容器 280dp 以上
  都是 1×4——360dp 屏的容器是 320dp，格宽约 74dp；只有极窄容器才退回 2×2。`:app` 的
  `QuickControlsLayoutTest`（真实 Grid 测量，断言行数/列距）在 JVM 上跑；原来的
  `QuickControlsScreenshotTest` 只产 PNG、没有断言，已在本轮瘦身中移除，视觉核对改回真机人工看。
  真机截图与 Grid 相比 `Row` 的 measure 开销**未验证**（`adb devices` 为空）。








