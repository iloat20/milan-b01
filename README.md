# MILAN · 零跑 B01 个人控车

一个自用的 Android 控车 App：登录 → 车况 → 远程控制 → 能耗数据 / 后台刷新 / 桌面小组件 / 快捷设置磁贴。
协议实现参考开源项目 [leapauto](https://github.com/stephenwang1011/leapauto)，仅用于本人车辆。

**当前版本 0.3.90（versionCode 93，仅 arm64-v8a）** · 单测 **407 个全通过**（:core 76 个纯 JVM + :app 331 个 Robolectric） · `lintDebug` **0 error / 0 warning** · release **3,145,382 bytes（约 3.00 MB）**

模块：`:core`（纯 Kotlin/JVM：协议 + 统计） · `:app`（Android/Compose + `domain/` UseCase 层） · `:benchmark`（Macrobenchmark + baseline profile 生成器） · `:spike-appstate`（AppState Alpha 的一次性验证壳，`:app` 不依赖，可不构建）。当前版本、测试数、APK 指纹以 [`docs/status.md`](docs/status.md) 为准。

文档：[五步法审查：首页与数据页](docs/review/2026-11-26-五步法审查-首页与数据页.md)（0.3.90 原始信号入口恢复、删除 `OpenPanelHints`/底部静态说明、数据页可见性纯函数） · [五步法审查与清理](docs/review/2026-11-26-五步法清理-0.3.89.md)（0.3.89 行程摘要改名、删除死字段、未删 B 采样层） · [合并充电与云端驾驶摘要](docs/review/2026-11-26-合并充电与云端驾驶摘要.md)（0.3.88 取消概览/充电切换、充电并页、云端均速/最高车速、原始信号诊断） · [圆角图标统一与数据页增量](docs/review/2026-11-26-圆角图标统一与数据页增量.md)（0.3.87 卡片 16dp、信息卡/Tab 实心 glyph、里程摘要与充电习惯） · [首页信息卡回退](docs/review/2026-11-26-首页信息卡回退.md)（0.3.86 去掉车图，恢复电量/续航信息卡） · [特斯拉式首页回退](docs/review/2026-11-26-特斯拉式首页回退.md)（0.3.85 纯黑底、无卡片全宽行） · [iOS 26 液态玻璃 clear 版](docs/review/2026-11-26-iOS26液态玻璃clear版.md)（0.3.84 历史） · [iOS 26 液态玻璃](docs/review/2026-11-26-iOS26液态玻璃.md)（0.3.83 Haze 历史） · [架构审查与依赖收口](ARCHITECTURE_REVIEW.md)（本轮边界收口与剩余 God Object 拆分计划） · [性能与统计基线规格](docs/perf-and-stats-spec.md)（验收合同） · [修复记录](docs/review/2026-11-17-修复记录.md)（每处改动的触发路径与依据，含模块分层与 UseCase 分层） · [能耗页修复](docs/review/2026-11-19-能耗页修复.md)（车端三段统计与时间窗） · [删除无支撑统计](docs/review/2026-11-20-删除无支撑统计.md)（本轮估算口径清理） · [清理 lint 警告](docs/review/2026-11-20-清理lint警告.md)（3 条 warning 的修法与边界） · [移除行程分栏](docs/review/2026-11-20-移除行程分栏.md)（0.3.30 的阶段性决定） · [修复操作密码大小写](docs/review/2026-11-20-修复操作密码大小写.md)（正确密码被拒的 AES key/iv 大小写问题） · [接入云端逐段行程](docs/review/2026-11-21-接入云端逐段行程.md)（`mileage/daily/detail/page` 与行程页） · [修复行程分页签名](docs/review/2026-11-21-修复行程分页签名.md)（0.3.32 真机 `result=-1` 的根因与修复） · [本机行程采样](docs/review/2026-11-21-本机行程采样.md)（小零助手逆向结论与 0.3.37 本地采集链路） · [控车后自动刷新](docs/review/2026-11-21-控车后自动刷新.md)（0.3.38 小组件/磁贴终态直刷与边界） · [小组件锁按钮文案](docs/review/2026-11-21-小组件锁按钮文案.md)（0.3.39 动作与状态分离） · [控车后即时刷新](docs/review/2026-11-21-控车后即时刷新.md)（0.3.40 首页去掉 4 秒等待） · [只刷新控车状态](docs/review/2026-11-21-只刷新控车状态.md)（0.3.41 只改控制字段，不整份拉车况） · [控车小组件 OEM 版](docs/review/2026-11-21-控车小组件OEM版.md)（0.3.42 车辆主视觉、状态点与圆角动作块） · [控车小组件理想式](docs/review/2026-11-21-控车小组件理想式.md)（0.3.43 去掉车辆图；0.3.44 把车况列整体右置） · [删除行程](docs/review/2026-11-21-删除行程.md)（0.3.45 云端逐段缺失、本机缺回程，移除行程分栏与采样服务） · [特斯拉式车控图标](docs/review/2026-11-21-特斯拉式车控图标.md)（0.3.46 六个动作改实心车控 glyph、单冰蓝强调与冷灰玻璃圆钮） · [3D 陶瓷玻璃车控图标](docs/review/2026-11-22-3D陶瓷玻璃车控图标.md)（0.3.47 改 3D 陶瓷/玻璃位图、无容器首页与纯黑小组件动作块；0.3.48 后备箱改 3/4 车尾；0.3.49 全量精修、正侧向车尾、小组件后备箱；0.3.50 后备箱收成只显示车尾后备箱局部；0.3.51 后备箱尾门去掉透明玻璃，改不透明纯白陶瓷；0.3.52 所有图标去透明玻璃，统一为不透明陶瓷；0.3.53 后备箱改正侧方 30° 双态，图标随 `trunkOpen` 切换，小组件续航字号加大；0.3.54 后备箱参照小米车控改成完整车侧剪影 + 尾门小角度开合；0.3.55 改用小米 SU7 的侧后 3/4 车模轮廓，车图标放大到 58dp/38dp；0.3.56 按理想 i6 的线性车侧图标改成白线车侧双态，车身卡也换成同一套车侧线稿；0.3.57 按“自己设计、风格统一、好看”撤回线性版，首页/小组件四枚统一回 3D 白瓷，后备箱是车尾 3/4 白瓷车模（开/合双态）；0.3.58 后备箱重新设计成车尾 3/4 特写，车和后备箱占满 58/38dp；0.3.59 再改成**正后方白瓷车尾**，尾门开合直接朝用户，开启时黑色行李厢最大、闭合时贯穿尾灯和尾门缝最清楚；0.3.60 按用户二次上传的小米车控选择器截图，把**首页/小组件四枚全部改成同线宽的浅灰轮廓图标**，不再混用 3D 白瓷） · [控车反馈统一与小组件生命周期](docs/review/2026-11-23-控车反馈统一与小组件生命周期.md)（0.3.61 首页/小组件/磁贴三处同词、多目标部分成功、BOOT/CONFIG/显式刷新） · [磨砂冰晶玻璃车控图标](docs/review/2026-11-23-磨砂冰晶玻璃车控图标.md)（0.3.62 六枚透明底玻璃图标、正后方车尾双态、首页/小组件尺寸） · [景德镇白瓷车控图标](docs/review/2026-11-23-景德镇白瓷车控图标.md)（0.3.63 按用户“不要玻璃感”改不透明白瓷 + 青花点睛） · [数据页完善](docs/review/2026-11-25-数据页完善.md)（0.3.64 周趋势结论、充电摘要与新鲜度） · [清理行程状态链](docs/review/2026-11-25-清理行程状态链.md)（0.3.65 数据页刷新不再重建行程，状态与结果去掉无出口字段） · [运行时浪费清理](docs/review/2026-11-25-运行时浪费清理.md)（0.3.66 采样快速判重、异步清理、冷启动去重与数据页单次窗口过滤） · [状态与兼容层收口](docs/review/2026-11-25-状态与兼容层收口.md)（0.3.67 删除同源 `sessions`、充电摘要共用一次求和、行程无调用接口下线） · [运行时假依赖与刷新态](docs/review/2026-11-25-运行时假依赖与刷新态.md)（0.3.68 数据页不再读 Settings、30 秒轮询不再伪装下拉刷新、退出登录后缓存预载可重建） · [会话栅栏与裁决收口](docs/review/2026-11-25-会话栅栏与裁决收口.md)（0.3.69 登录代次隔离旧回执、瞬态动作到期改无法确认、数据页恢复时刷新 nowMs） · [P0 队列会话归属](docs/review/2026-11-25-P0队列会话归属.md)（0.3.70 入队时钉住 sessionEpoch，Worker/Replay/裁决拒绝旧会话行） · [P1 收口与状态自动生成](docs/review/2026-11-25-P1收口.md)（0.3.71 首页 seed 移 IO、status 表由 verify 生成、P0 账本 lint 清零） · [P2 收口](docs/review/2026-11-25-P2收口.md)（0.3.72 周期 Work 启动改用 KEEP、补发维护查询短路与清表节流、删除无消费方 `EnergyReportResult.vehicleId`） · [P3 收口](docs/review/2026-11-25-P3收口.md)（0.3.73 刷新按钮可访问性、未登录冷启动不排周期刷新、周期刷新加网络约束、旧规格首次 UPDATE） · [收尾检查](docs/review/2026-11-25-收尾检查.md)（0.3.74 遗留重试行按 VIN + 会话代次收口，Replay 先核对账本/当前会话/selectedVin 再写镜像） · [首页卡片重设计](docs/review/2026-11-25-首页卡片重设计.md)（0.3.75 状态/控制拆卡、车身开合、胎压与电池、充电详情） · [首页卡片第一性原理](docs/review/2026-11-25-首页卡片第一性原理.md)（0.3.76 去重、条件渲染、驻车压缩、单主按钮与宽屏双列） · [首页卡片紧凑化](docs/review/2026-11-25-首页卡片紧凑化.md)（0.3.77 卡片内边距/字号/间距收一档、四空调动作并一行、删除首页重复分组标题） · [首页特斯拉式折叠](docs/review/2026-11-25-首页特斯拉式折叠.md)（0.3.78 Hero + 快捷动作 + 五条可展开折叠行，默认收起次级控制，移除常驻控制卡与首页原始信号入口） · [特斯拉式线稿车控图标](docs/review/2026-11-25-特斯拉式线稿车控图标.md)（0.3.79 首页快捷动作与小组件去掉图标底座，统一单色细线稿；删除旧 3D/白瓷资源，APK 缩小 311 KB） · [特斯拉图标一比一](docs/review/2026-11-25-特斯拉图标一比一.md)（0.3.80 按新参考图轮廓描摹四枚实心 glyph、首页/小组件 icon-only，快捷动作改锁/空调/充电/哨兵） · [卡片图标特斯拉化](docs/review/2026-11-25-卡片图标特斯拉化.md)（0.3.81 折叠行与卡片标题改用实心车头/风扇/闪电/导航箭头/轮圈） · [毛玻璃卡片与卡内实心图标](docs/review/2026-11-25-毛玻璃卡片与卡内实心图标.md)（0.3.82 暗色毛玻璃卡片/折叠行/内格、雾化环境光，卡内车窗/后备箱/控制按钮全部实心化）

## 功能

| 模块 | 说明 |
| --- | --- |
| 登录 | 手机号 + 短信验证码；数美设备指纹（`assets/shumei.dex` + `jniLibs/arm64-v8a/libsmsdk.so`）→ 旧版 token → 网关 token |
| 首页车况 | **0.3.90 五步法收口**：原始信号入口接到“车辆状态”折叠行（默认折叠）；删除无生产调用的 `OpenPanelHints` 与底部静态刷新说明。**0.3.87 圆角与图标统一**：卡片圆角 24dp→16dp、卡内控件 18dp→12dp；电量/续航卡的锁/闪电/风扇/车身统一为实心 Tesla glyph（13dp），不再混线稿和 Canvas 车；底部三枚 Tab 与宽屏 Rail 也统一为实心 glyph（新增实心柱状/头肩）。**0.3.86 信息卡回退**：保留 0.3.85 的纯黑底、四枚无文字快捷图标与五条无卡片全宽行；Hero 撤掉 3/4 车图，恢复电量/续航信息卡（左侧 40sp、右侧 34sp、5dp SOC 条、2×2 锁止/充电/空调/车身四状态），并删除 b01_hero.webp。**0.3.85 特斯拉式回退**：0.3.85 曾把 3/4 前左黑车图放在 Hero，0.3.86 按用户要求撤回车图、保留其余特斯拉式布局。**0.3.82–0.3.84 玻璃历史**：0.3.82 暗色毛玻璃、0.3.83 Haze 真实折射、0.3.84 GlassOptics.clear 透明透镜，三版均未达到用户预期，已由 0.3.85 回退。**0.3.81 卡片图标同款**：折叠行与卡片标题改用实心图标——空调四花瓣风扇、车门与车窗从参考图「控制」行描摹的正前方车头、充电实心闪电、车辆状态三根实心柱、位置实心导航箭头、四轮胎压实心轮圈；`MilanCardIcon` 折叠行 18dp、卡片标题 14dp。**0.3.80 特斯拉图标一比一**：四枚快捷动作按用户上传的黑色 Model Y 参考图做轮廓描摹，输出无钥匙孔的实心锁、四花瓣风扇、实心闪电、哨兵眼 `ic_tesla_*`；首页 64×64dp 点击区、24dp 图标、视觉高度约 21dp，删除动作名与状态副标题，四枚统一灰色；动作集合改为锁 / 空调 / 充电 / 哨兵，后备箱/寻车仍在「车门与车窗」。**0.3.78 特斯拉式折叠**：Hero 只保留电量/续航 + 锁止/充电/空调/车身四结论；四个快捷动作常驻；空调、车门与车窗、充电、车辆状态、位置收成五条 48dp 折叠行，默认只露标题与状态摘要，点开才展开原卡片，同一时间只展开一条。0.3.77 的 14dp 卡内边距、8dp 卡间距、紧凑字号和一行四枚空调动作继续生效；0.3.76 的条件渲染、驻车压缩与宽屏双列不变：充电详情仅在非 IDLE 时出现，车身全关收起开合状态，驻车时行驶数据压成一行。原始信号入口收在“车辆状态”折叠行内，默认不展开；四个快捷控车、顶栏数据新鲜度、15/30/60/120s 可见时轮询与下拉刷新不变。所有卡片只消费 `VehicleStatus` 已有字段或真实信号，不推算「健康分/电费/能耗」 |
| 远程控制 | 上锁/解锁、鸣笛寻车、空调开关与极速降温升温、后备箱开关、车窗、充电开始/停止/解锁枪；后备箱用 `bbcmBackDoorStatus` 遥测确认；**控车反馈统一为“已排队/结果确认中/待确认/未生效/无法确认”，首页、小组件、三块磁贴同词；多目标指令支持逐目标部分成功（座椅协议待 P1）** |
| 数据 | **0.3.90 可见性收口**：`hasOtherData` / `skipOverviewHero` / `hasAnyData` 收敛为纯函数 `dataPageVisibility()`，`DataScreen` 只算一次并补 5 个分支单测；视觉不变。**0.3.89 五步法清理**：把“驾驶行为”卡改名为“行程摘要”，删除充电摘要卡下线后无消费方的 `ServerChargeSummary.count/latest`，只保留枪端电量求和；B 方案本地行程采样层（`record/load/prune` 与 `TripHistory`/`CollectedTrip`）无生产调用，但删掉会关闭 B 方案，暂留待决策。**0.3.88 合并与驾驶摘要**：取消“概览 / 充电”两段切换，充电段并入同一页连续滚动；删除只用于概览快捷入口的充电摘要卡，保留自上次充电、充电习惯、服务端/本地充电记录；新增“行程摘要”卡（0.3.89 前叫“驾驶行为”），只由云端逐段行程直接计算行程均速（含停车等待）与最高车速，急加速/急刹/怠速没有字段就不做；原始信号保留未映射数字 ID 并可一键复制。**0.3.87 增量**：里程卡增加日均、最高单日、有行驶天数/窗口天数与柱图均值虚线；能耗构成增加“附件占整车 X%”；充电段新增“充电习惯”卡（平均单次/平均功率/充电天数/平均时长、慢充/快充/类型未知结构与电量、最大单次、四段开始时段分布），全部只由车端/服务端已有字段直接计算，不含估算。**车端统计**：综合能耗、近 7 天每日里程、近 6 周百公里能耗趋势、上周能耗构成（驱动 / 空调 / 停车等待机）、累计能耗 / 总里程 / 提车天数 / 能耗排名；**自上次充电**（只显示里程增量与 SOC 变化，不推算电量或电耗）；**远程温控与哨兵操作次数**（独立事件账本，保留 120 天，只记次数、不折算 kWh）；**服务端充电历史**（`POST /carownerservice/charge/daily/detail/page`，显示每次充电的起止时间、AC/DC 与充电枪输出电量，不估算电费；接口不返回 SOC，界面不画 SOC 区间）；本地充电采样（按 SOC 连续性合并跨断档充电，只显示 SOC 与时间，不按电池容量折算电量）；原始字段折叠；**每次进入页面自动重新取数**（下拉可强制刷新）。数据页刷新不读 `SettingsRepository`：电价/电池容量不参与展示，设置读取失败不会把整页降级为空态。本地记录固定 30 天窗口，已移除电量曲线、CSV 导出、本地估算与逐段行程；**无电价账单、无 SOC×容量估算、无充电/驻车拆分** |
| 我的 | 账户与车辆、电池容量/电价（仅保存为车辆参数，不参与数据页统计）、刷新与后台、数据保留、立即同步、清空缓存、退出登录 |
| 后台 | `StatusRefreshWorker`（WorkManager 周期任务，可开关与设间隔）；本地 Room 只保留充电会话 / 车况采样（保留 30/60/90 天）。0.3.45 起不再有行程前台采样服务 |
| 小组件 | 4×2 / 2×2 车况组件（自适应）+ 4×2 控车组件（续航 + 控车/车况时间 + 状态与后备箱/空调摘要，下方锁 / 空调 / 充电 / 哨兵四枚无文字 24dp 实心图标，48×48dp 点击区；点按即下发并显示执行中与结果；**0.3.61 起覆盖安装/重启/换字体或深色模式/显式刷新都会重画，boot 与显式刷新顺带拉一次车况**） |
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

### 提交前的三件套

```powershell
$env:GRADLE_USER_HOME='C:\Users\Administrator\Downloads\work\lp\.gradle-home'
$env:ANDROID_USER_HOME='C:\Users\Administrator\Downloads\work\lp\.android-home'
# 纯逻辑：纯 JVM，秒级，不需要 Robolectric / 模拟器
.\gradlew.bat :core:test --console=plain
# Android 侧：Robolectric（Repository / Room / UI）
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleRelease --console=plain
```

当前基线：**:core 75 个用例**（14 个测试类，纯 JVM）、**:app 321 个用例**（Robolectric）、
**lint 0 error / 0 warning**（`abortOnError = true`）、**release 3,164,718 bytes（约 3.02 MB）**。
`:spike-appstate` 另有 2 个验证用例（AppState 可行性，不属于提交门禁，改动它才需要跑 `:spike-appstate:testDebugUnitTest`）。
四件套任一失败即视为不可提交。真机性能门禁（冷启动 / 帧耗时 / baseline profile）见「性能与统计基线」一节的命令。

## 界面

信息架构参照特斯拉 App：极简黑白灰、**纯黑底**、无玻璃无模糊；顶部是电量/续航信息卡，次级入口是无卡片全宽行，只有展开后的控制卡才用实心深灰面板。靠字号、留白和 1px hairline 建立层级。

- **首页**：顶部只有车名/刷新与"● 新鲜度" → 信息卡（左侧电量 40sp、右侧剩余续航 34sp、中间 5dp SOC 进度条，下方 2×2 锁止/充电/空调/车身四状态）→ 四个高频动作（锁/空调/充电/哨兵，无文字；手机上一律 **单行四项**，由 `Grid` 按容器实测宽自适应，只有极窄容器才 2×2）→ 空调、车门与车窗、充电、车辆状态、位置五条**无卡片全宽行**（56dp、1px hairline、chevron，默认只显示状态摘要，点开才展开具体控制卡，同时只展开一条）→ 数据滞后提示。默认首页不显示原始信号入口。数据滞后超过两倍轮询间隔时出现一条可点按刷新的提示，但**不禁用控车**：发指令本身会唤醒车辆。
- **数据**：以大数字做视觉锚点；0.3.88 起不再分“概览 / 充电”，整页一条 `LazyColumn` 连续滚动——主卡、里程、行程摘要、周趋势、构成/累计/原始字段、自上次充电、充电习惯、服务端/本地充电记录依次排列；下拉刷新只出现在内容区上方。行程摘要只显示云端逐段行程直接给出的行程均速（含停车等待）与最高车速，急加速/急刹/怠速没有字段就不显示；充电段优先服务端记录（起止时间 / 快慢充 / 充电枪输出电量，不估算电费，服务端无 SOC 就不画 SOC），服务端失败时回退本地采样（只显示 SOC 与时间，不按容量折算）。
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
  app/        MainActivity、MilanRoot（登录态分流）、MilanShell（车辆/数据/我的 + 底部标签栏）、MilanApplication
  protocol/   AuthApi、HttpTransport、MilanHttp（OkHttp 单例）、ProtocolKeys
  security/   ShumeiSecurityManager、DeviceSecurity（dex 校验、ELF ABI 校验、回调桥）、KeystoreCipher
  data/       SessionRepository、VehicleRepository、VehicleParser、VehicleStatus、SignalTable、OpPasswordStore、
              StatusCache/StatusMirror（唯一快照：SharedPreferences + 排队/执行中相位）、
              SettingsRepository、ControlQueue（待下发指令队列，Room）、
              HistoryRepository + HistoryDatabase（Room v3，StatusSample + PendingControlCommand）
  util/       ignoreFailure、AppScopes（系统回调用进程级作用域）、格式化
  ui/         theme（设计令牌）、icons（自绘图标）、components（卡片/瓦片/提示条/操作密码弹窗）、
              login、home（HomeScreen + HomeCards）、data（DataScreen + DataViewModel）、profile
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

## 数据页 MVI（2026-11）

数据页从"多个公开方法 + 一堆派生 getter"改成**单状态流 + 单一意图入口**：

- `DataIntent`：`Refresh`（进入页面/回前台，有请求在途就忽略）、`ForceRefresh`（下拉/按钮/重试，取消在途再取）、
  `ToggleRawFields`、`DismissError`。
- `DataUiState`：`report`、`isLoading`、`error`、`windowDays`（固定 30 天，只给本地记录）、`rawFieldsVisible`，
  以及 `stats: DataStats`、`sourceQuality: EnergyDataQuality`（"谁算的"）等渲染字段。
- `val state: StateFlow<DataUiState>` + `fun onIntent(intent: DataIntent)`；`_state` 是全页唯一的可变状态，
  所有变更都是 `_state.update { it.copy(...) }`，**没有第二个 `MutableStateFlow`，也没有 `var refreshJob` 之类的字段**。

车端统计只保留一个来源：`report`。以前还有 `dataQuality`（`TRUSTED / FALLBACK_ZERO_TREND / EMPTY`）表示
"服务端趋势全 0 时退回本地聚合"，但本地口径含充电损耗、不含驻车，和车端数字对不上，摆在大数字与趋势位置
只会让用户以为车在异常耗电。现在服务端缺字段就显示"—"或"暂无"，不再用本地估算顶替。

三个具体的收益（都不是"风格问题"）：

1. **窗口统计不再在重组里算**：以前 `weekSessions/rangeSessions/weekEnergyKwh/localCost` 是 `by lazy`，
   看着只算一次，但任何 `copy()`（比如点一下"展开原始字段"）都会换掉 state 实例、让 lazy 全部作废重算，
   而重算内容是过滤整个窗口的充电记录。现在 `computeDataStats`（`core/data/DataStats.kt`）在结果落地时
   一次遍历只算窗口内的充电会话条数与里程合计；逐段行程已从数据页移除，不再请求或展示；电量、电费、行程耗电已删除，不再从本地推算。
2. **服务端充电总量才做 `sumOf`**：`ServerChargeSection` 对服务端 `chargeInEnergy` 求和；本地 `ChargeSection` 不再
   对 `energyKwh` 求和，也不再有 `rangeEnergyKwh/rangeCost`。
3. **展开状态进了状态**：原始字段展开以前是 `remember`，切一次标签页就收回，现在由 `rawFieldsVisible` 保留。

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
- 下方四个 48×48dp 点击区：**锁 / 空调 / 充电 / 哨兵**，24dp 实心 `ic_tesla_*`，无图标床、无文字；点按直接下发，不打开 App；
- 动作的下一步由图标与无障碍文案表达：未上锁显示开口锁并发“上锁”，开着空调发“关空调”，充电中发“停止充电”，哨兵开启时发“关哨兵”；状态未知则禁用。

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

## 版本（历史记录；当前事实以上方状态行与 `docs/status.md` 为准）

| 版本 | 主要变化 |
|---|---|
| 0.3.0（3） | 空调四钮改 2×2；小组件续航字号放大；新增行程统计；能耗趋势三级兜底 |
| 0.3.1（4） | 趋势丢弃全 0 占位数据；新增「自上次充电」周期统计；告警清零 |
| 0.3.2（5） | 数据页切回标签页自动刷新；构成解析改分级权重；清空缓存/退出/控车收尾统一走 `SurfaceRefresher`；重组路径去掉 `SimpleDateFormat` 分配；`HistoryExporter` 死常量清理与写出优化 |
| **0.3.7（10）** | 能耗页改用车端三段统计（近 7 天里程 / 近 6 周电耗 / 上周构成 + 综合能耗·累计·总里程·提车天数·排名），时间窗按自然日/自然周切；移除电量曲线与本地能耗估算兜底；行程/充电记录保留并标注本地口径 |
| **0.3.8（11）** | 数据页取消 7/30 天切换（本地记录固定 30 天）与 CSV 导出，页面只保留车端统计 + 本地充电/行程记录 |
| **0.3.9（12）** | 4×2 小组件续航与电量改为同一字号加粗、续航在前；状态与进度条不变 |
| **0.3.10（13）** | 覆盖安装后强制重画小组件与磁贴（`MY_PACKAGE_REPLACED` + 冷启动各刷一次），修"代码改了桌面没变" |
| **0.3.11（14）** | 控车小组件状态行：续航在前、电量在后，两者同字号（24sp）加粗；车况小组件同规则 |
| **0.3.12（15）** | 控车小组件：`km` 单位降为 14sp，状态行下加 3dp 绿色电量条（按 SOC 填充） |
| **0.3.13（16）** | 控车小组件只显示续航（`km` 作下标），去掉电量百分比；改 `SizeMode.Exact`，电量条按实际宽度算比例 |
| **0.3.14（17）** | 首页先读本地快照渲染（续航/电量/门锁/控车按钮立即可用），网络刷新在后台替换，不再先给整屏骨架 |
| **0.3.15（18）** | 只打 arm64-v8a 包（`abiFilters`），去掉 32 位与 x86 的 .so |
| **0.3.16（19）** | 快照缓存补齐胎压/车内温度/档位/总里程/充电余时/速度/经纬度与 vin，首页首帧直接显示这些明细 |
| **0.3.17（20）** | 首页电量条统一绿色；能耗三段接口并行、本地快照与远程并行；数据页 10 分钟内不再自动刷新 |
| **0.3.18（21）** | 数据页自动刷新窗口放到 24 小时；后台刷新静默进行、保留旧数据，只更新变化的数字 |
| **0.3.25（28）** | 首页新增位置卡（高德静态图 + 逆地理地址 + 导航到车辆，缺 Key/失败三级降级）与数据新鲜度（顶栏圆点 + 滞后提示，不禁用控车）；数据页拆为概览/充电/行程三段；锁车磁贴的 `startActivityAndCollapse` lint 误报修正 |
| **0.3.26（29）** | 修复真机导航按钮识别不到已安装高德/百度地图：补 Android 11+ 包可见性 `<queries>`（包名 + scheme），`resolve` 改用 `queryIntentActivities` 并钉死包名启动；无地图应用时提示补充安装指引 |
| **0.3.27（30）** | 数据页接入零跑服务端充电历史（`charge/daily/detail/page`，JSON body + 旧链路签名/gateway HMAC）；服务端记录无 SOC，单独建模不画假区间；行程段本地为空时回退服务端近 7 天每日里程并明确口径；充电段标题/副标题长文案改为可收缩换行，避免 360dp 重叠 |
| **0.3.28（31）** | 数据页删除无数据支撑的统计：本地充电电量/电费、服务端估算电费、行程耗电/电耗、自上次充电电量与充电周期拆分全部移除；本地只保留 SOC/时间/里程表原始采样，服务端只保留充电枪输出电量与车端能耗字段；`DataStats` 只算会话条数与里程合计 |
| **0.3.29（32）** | 清理 lint 3 条 warning：`AppUseCases` 只持 `Application`（修 StaticFieldLeak）；小组件失败文案入 `strings.xml`（修 HardcodedText）；Glance 失败兜底预览的深色根背景标注为预期（修 Overdraw）；lint 0 warning |
| **0.3.30（33）** | 数据页移除“行程”分栏，改为“概览 / 充电”两段；本地逐段行程仍由 `TripHistory` 底层保留但不再展示，避免服务端只有按日里程时出现大片空页 |
| **0.3.31（34）** | 修复操作密码被拒：AES key/iv 改用 token 的**小写** md5Short；旧链路 `signStr` 继续用大写，二者分离。正确密码不再被解成乱码 |
| **0.3.32（35）** | 数据页接入服务端逐段行程（`mileage/daily/detail/page`），恢复“行程”分栏：起止时间、时长、里程、耗电、百公里电耗、最高车速与官方同源；地址、SOC、续航是可选字段，缺了显示“—”，不反推 |
| **0.3.33（36）** | 修复 0.3.32 真机行程 `trip_history result=-1/code=-1`：分页接口的 `vin/timeZone/startTime/endTime/pageNum/pageSize` 全部参与网关 HMAC-SHA256，补上 `timeZone`；旧的 `md5Short + signStr` 仅作兼容回退。错误卡保留服务端原始 msg 便于定位 |
| **0.3.34（37）** | 修正行程分页时间口径：`mileage/daily/detail/page` 的 `startTime/endTime` 改为 **epoch 秒**（自然日 00:00:00–23:59:59），body 不再带 `timeZone`；充电分页继续用日期字符串 + `GMT+08:00`。两者仍走 body 参数 HMAC-SHA256，旧签名仅作兼容回退 |
| **0.3.35（38）** | 修正历史分页主机：充电/行程改用 `getCarRoute` 返回的 **appCenter**，appCenter 缺失、404 或业务拒绝时再兜底固定 `appgateway`；补 `X-P12_ENC_ALG=1`。错误卡带上实际 host，便于继续定位 |
| **0.3.36（39）** | 按官方资料结论停用 CN 不存在的 `mileage/daily/detail/page`：行程改复用已可用的 `GET mileage/energy/detail`，解析 `detail[].drivingRecordList`；为空时回退本地采样（时间/时长/里程/耗 SOC/续航），耗电/百公里/最高车速无逐段计量显示“—”，不再弹失败卡 |
| **0.3.37（40）** | 复现“小零助手能拿到行程”的可行路径：新增 `TripCollectorService` 前台采样（行驶 30 秒 / 驻车 60 秒，`specialUse` 常驻通知）、Room `trip_samples`（迁移 6→7）、`TripSampleBuilder`（停车 10 分钟成段、不足 1 km 过滤、电压×电流积分、采样最高车速、覆盖不足留空）；行程段按“服务端 → 本机高频 → 旧本地采样”三级展示，地址走高德逆地理，缺失显示“—”；“我的”新增行程记录开关，退出登录/清空缓存一并停止与清除 |
| **0.3.38（41）** | 控车结束后自动刷新一次车况：小组件/磁贴的 `ControlWorker` 不再只排一个可能被 Doze 延后的 `StatusRefreshWorker`，改为在成功、待确认、终态失败后直接走 `RefreshVehicleStatusUseCase`，写快照、裁决待确认指令并刷小组件/磁贴；首页原有的控车后延迟 4 秒拉取一次保持不变 |
| **0.3.39（42）** | 小组件门锁按钮文案区分“动作”与“状态”：未上锁时按钮显示“锁车”而不是“上锁”，避免刚点完“解锁”后把下一步动作误读成车辆已上锁；顶部状态仍显示“已上锁/未上锁” |
| **0.3.40（43）** | 首页控车后立即刷新，不再等 4 秒：成功回执写入 `activeEffect` 后再拉车况，旧遥测不会冲掉刚翻转的锁止/空调状态；SOC、续航、位置等慢变量也尽早更新。小组件/磁贴继续走 0.3.38 的终态直刷 |
| **0.3.41（44）** | 控车后只更新控车相关字段：首页不再整份拉车况，成功时直接用乐观信号 + `StatusMirror` 快照更新锁止/空调/后备箱/车窗，SOC/续航/位置保持原值；小组件成功也不再全量刷新，`noteSuccess` 把控制字段持久化，避免 20 秒 effect 过期后闪回旧锁止值。待确认指令仍拉一次车况做裁决 |
| **0.3.42（45）** | 4×2 控车小组件参考 OEM 重做：左侧续航 + 状态点/状态文字，右侧 B01 风格车辆主视觉，下方四个圆角动作块；按钮只写“下一步动作”（未上锁时“锁车”），状态只写“已上锁/未上锁”；新增 `ControlWidgetCopy` 文案层与 6 个防回归测试，实际控车仍只更新控制字段 |
| **0.3.43（46）** | 4×2 控车小组件去掉车辆主视觉，改理想式信息/控制卡：续航 + `控车/车况 HH:mm`，状态行 + 车窗/空调摘要，四动作改为车锁 / 车窗 / 空调 / 鸣笛寻车；新增 `lastControlAtMs` 与 `KEY_LAST_CONTROL_AT`，控车成功仍只翻转控制字段；删车辆图资源与未用的后备箱图标，单测 262 个、lint 0 |
| **0.3.44（47）** | 按真机反馈把车况列整体右置：左侧只留续航，右侧右对齐显示 `控车/车况 HH:mm`、状态点/锁止状态与车窗/空调摘要；SOC 条与四动作不变，控车/刷新逻辑不变 |
| **0.3.45（48）** | 删除行程：云端逐段接口不返回、本机采样缺回程，数据页改回“概览 / 充电”两段；移除 `TripTab`、`TripCollectorService`、登录/前台启动与“我的”行程记录开关，数据刷新不再请求云端行程接口、也不再读本机行程表；旧采样表保留，清空缓存/退出登录仍会清除。单测 259 个、lint 0 |
| **0.3.46（49）** | 车控图标按特斯拉逻辑重做：锁/窗/空调/寻车/后备箱/充电六个动作改 24dp 实心 VectorDrawable（四叶风扇、喇叭声波、车侧掀背、单闪电），`MilanIcons` 一级动作直接 tint，小组件四个 `ActionTile` 同步换用；首页 64dp 圆钮改冷灰纵向玻璃 + 单冰蓝描边，激活态只提亮不换色；4×2 仍保留四个快捷动作，不回到车辆主视觉。单测 259 个、lint 0，release 2,954,225 bytes |
| **0.3.47（50）** | 0.3.46 真机否决后重做：六个一级动作改 3D 白色陶瓷/烟灰玻璃位图（白色挂锁、梯形车窗+上下箭头、四叶圆润风扇、喇叭+蓝色声波、掀开的行李箱、冰蓝玻璃闪电），纯黑背景、无容器；首页 `QuickAction` 去圆底，46dp 图标；小组件动作块改纯黑底座、32dp 图标；`MilanActionIcon` 不走 tint，`ic_action_*` 矢量继续服务小尺寸状态行。单测 259 个、lint 0，release 3,320,553 bytes |
| **0.3.48（51）** | 按“用车尾、纯白陶瓷、透明玻璃”改后备箱：`ic_action3d_trunk` 换成 3/4 车尾，白陶瓷车身 + 掀起的透明玻璃尾门 + 深色行李厢开口；首页 46dp 显示，小组件四个动作不含后备箱不受影响。单测 259 个、lint 0，release 3,305,213 bytes |
| **0.3.49（52）** | 按“侧向视角看车尾、所有图标再精致、小组件换后备箱”再改：后备箱改正侧向车尾（车头左、车尾右，透明玻璃尾门）；锁/开锁/车窗/风扇/喇叭/闪电全部 `image_edit` 精修为纯白陶瓷+透明玻璃、去烟雾/星云/噪点；小组件第二个动作从“开窗通风”换成“开后备箱”，摘要改“后备箱已关 · 空调关”，`ControlWidgetCopy` 与测试同步。单测 259 个、lint 0，release 3,248,545 bytes |
| **0.3.50（53）** | 按“不用显示完整车身，只显示后备箱处”再改：`ic_action3d_trunk` 从正侧向整车收成车尾后备箱局部特写，只保留掀起的透明玻璃尾门、深色行李厢开口、冰蓝横向尾灯和后保险杠，不画车轮/车门/车窗/完整车身；首页与小组件同步换图。单测 259 个、lint 0，release 3,397,337 bytes |
| **0.3.51（54）** | 按“不用透明玻璃”再改：只改后备箱尾门，把掀起的透明玻璃换成不透明纯白陶瓷，深灰饰板收边；保留深色行李厢开口、冰蓝尾灯和后保险杠局部。首页 46dp、小组件 32dp 换新图，其余六枚图标保持原材质。单测 259 个、lint 0，release 3,390,825 bytes |
| **0.3.52（55）** | 按“所有图标”去透明玻璃：锁/开锁重做为实心纯白陶瓷，车窗改不透明哑光黑陶瓷面板，风扇改实心纯白陶瓷四叶，喇叭改纯白陶瓷号角，闪电改不透明冰蓝陶瓷，后备箱沿用 0.3.51 的纯白陶瓷尾门；首页 46dp、小组件 32dp 全部换图。单测 259 个、lint 0，release 3,830,289 bytes |
| **0.3.53（56）** | 按“后备箱正侧方、尾门开 30°、图标随车辆状态、续航字大”再改：后备箱改成正侧方车尾局部双态——开启 `ic_action3d_trunk`（约 30°）、闭合 `ic_action3d_trunk_closed`；`MilanIconKind.TrunkClosed`、首页快捷动作/车身卡、小组件动作块都按 `trunkOpen` 切换，未知时闭合+禁用；小组件续航 `24.sp → 30.sp`、`km 13 → 14.sp`；新增开启态首页截图。单测 260 个、lint 0，release 4,024,845 bytes |
| **0.3.54（57）** | 按“后备箱图标重新设计，参考小米汽车控车”再改：放弃 0.3.53 的车尾局部特写，改成**完整车侧剪影 + 尾门小角度开合**——小米车控用整台车的侧面轮廓承载尾门符号，46dp / 32dp 都能一眼认出“这是车、后备箱在开”；开启态 `ic_action3d_trunk` 约 30° 抬起并露深色缝，闭合态 `ic_action3d_trunk_closed` 贴合车尾；白色陶瓷车身、哑光深灰车窗、双轮、冰蓝尾灯、纯黑背景；状态同步逻辑沿用 0.3.53。单测 260 个、lint 0，release 3,872,281 bytes |
| **0.3.55（58）** | 按“用小米车模，车的图标大一点，要看得见后备箱”再改：改用**小米 SU7 的侧后 3/4 车模轮廓**，白瓷化、去掉车标/车牌/尾翼，保留冰蓝尾灯；为了真正看见后备箱，从纯正侧改为侧后 3/4，开启态尾门约 30°、深色行李箱开口可见，闭合态尾门贴合车尾；首页车图标 `46dp → 58dp`，小组件 `32dp → 38dp`（只放大后备箱这一枚，其余不动）；状态同步逻辑沿用 0.3.53。单测 260 个、lint 0，release 3,922,157 bytes |
| **0.3.56（59）** | 按用户上传的理想 i6 车控页“前备箱”线性图标模仿：后备箱从 3D 白瓷车模改成**白色线性车侧 + 尾门开合双态**，同一台车、同一裁切，开启态尾门约 40°并露出深色后备箱开口；首页仍 `58dp`、小组件 `38dp`，其余 3D 图标不动；车身卡 18dp 也换成同一套车侧线稿，不再用旧梯形尾门。单测 260 个、lint 0，release 3,704,401 bytes |
| **0.3.57（60）** | 按“还是自己设计吧，风格要统一，好看”撤回 0.3.56 的线性版：首页/小组件四枚动作统一回 **3D 白瓷 + 烟灰玻璃 + 冰蓝边缘光**；后备箱自主设计为**车尾 3/4 白瓷车模**，开启态尾门抬起、露深色后备箱，闭合态贴合车尾，仍 `58dp` / `38dp`；车身卡 18dp 保持线性车侧 glyph（与车身卡其它 18dp 线性图标同一套），不再与首页混材质。单测 260 个、lint 0，release 3,921,737 bytes |
| **0.3.58（61）** | 后备箱再次重新设计：从“整车缩在图标里”改成**车尾 3/4 特写**，车顶、后轮、尾灯和后备箱占满 58/38dp；开启态尾门抬起、黑色行李厢开口更大，闭合态尾门缝与贯穿尾灯贴合；两态同裁切、同缩放。四枚动作仍是统一 3D 白瓷；车身卡 18dp 保持线性 glyph。单测 260 个、lint 0，release 4,061,669 bytes |
| **0.3.59（62）** | 后备箱再重新设计：放弃 3/4 裁切，改成**正后方白瓷车尾**，车身左右对称、背对用户；闭合态贯穿式冰蓝尾灯 + 尾门缝直接说明“这是后备箱”，开启态尾门整块抬起约 35°、露出大面积黑色行李厢，58/38dp 下开口最大；两态同一机位、同一裁切、同一缩放，图标随 `trunkOpen` 切换。四枚动作仍是统一 3D 白瓷；车身卡 18dp 保持线性 glyph。单测 260 个、lint 0，release 4,136,613 bytes |
| **0.3.60（63）** | 按用户再次上传的小米车控选择器截图，把**首页/小组件四枚动作全部改成同线宽的浅灰圆角轮廓图标**：挂锁、三叶风扇、车侧轮廓、喇叭+声波，统一 3.0dp 左右线宽、透明底，不再混用 3D 白瓷；后备箱仍是车侧轮廓双态，开启态在车尾画出抬起的尾门和开口，闭合态保持整车轮廓；首页 50dp（后备箱 58dp）、小组件 34dp（后备箱 38dp）。单测 260 个、lint 0，release 3,071,153 bytes |
| **0.3.61（64）** | 落地改进清单 P0-3/P0-4：新增 `ControlFeedback`/`ControlFeedbackCopy` 统一出口，首页、小组件、门锁/空调/电量三块磁贴对“已排队/结果确认中/待确认/未生效/无法确认”只用一套词；“结果确认中”提示条不可点关闭；`ControlOutcome.Queued` 不再复用失败文案。新增 `ControlTargetOutcome` 与 `targetFeedback()`，座椅这类多目标支持逐目标 `主驾：已确认 / 左后：待确认 / 右后：未下发` 与 `2/4 已确认` 的部分成功。`WidgetUpdateReceiver` 补 `BOOT_COMPLETED`、`CONFIGURATION_CHANGED`、显式 `REFRESH_WIDGET`，Manifest 加 `RECEIVE_BOOT_COMPLETED`；boot/显式刷新重画并拉一次车况，配置变化/覆盖安装只重画。单测 272 个、lint 0，release 3,078,629 bytes |
| **0.3.62（65）** | 按“图标还很简陋，不够精致”重做首页/小组件四枚一级动作：从 0.3.60 的浅灰线性 PNG 换成**磨砂冰晶玻璃 + 银白描边 + 冷蓝边缘光**的透明底位图（锁/开锁/三叶风扇/玻璃号角/正后方车尾开合双态），首页 50dp（后备箱 58dp、寻车 56dp）、小组件 34dp（后备箱 44dp、寻车 38dp）；后备箱首版 3/4 车尾在 58dp 下像冰块，改为左右对称的正后方车尾，开启态露出深色行李厢；六枚 320px 无损 WebP 共约 309 KB，删除已无引用的 `ic_line_*`。单测 272 个、lint 0，release 3,269,471 bytes |
| **0.3.63（66）** | 按“景德镇陶瓷感，不要玻璃感”改材质：六枚一级动作从半透明冰晶玻璃改为**景德镇白瓷 + 青花点睛**——不透明乳白瓷胎、极淡影青釉、柔和高光；锁孔/扇轴/号角内壁/尾灯为青花钴蓝。外形、正后方车尾双态与透明底保留；首页 50dp（后备箱 54dp、寻车 52dp）、小组件 34dp（后备箱 40dp、寻车 36dp）；六枚 320px 无损 WebP 共约 308 KB，APK 仅比 0.3.62 增 5,716 bytes。单测 272 个、lint 0，release 3,275,187 bytes |
| **0.3.64（67）** | 数据页从“数字看板”补成“可判断的结论”：周趋势在柱图下给出最新周/上一周/窗口均值/环比，Hero 顶部再放一条本周方向；概览新增服务端充电次数、枪端电量与最近一次充电；分栏下固定数据新鲜度（正常/上次成功/仅本地）；“近 7 天”标签改为按真实日期窗口判断，接口回退时显示“最近记录”。不恢复行程、7/30、导出与估算电费。单测 351 个、lint 0，release 3,456,887 bytes |
| **0.3.65（68）** | 清理数据页行程状态链：`HistorySnapshot` 删除 `trips`，刷新不再调用 `TripBuilder`；`DataStats` 删除 `rangeTripKm`；`EnergyReportResult` 与 `DataUiState` 删除全部无 UI 出口的行程字段。里程改为采样首末里程表差直接对账。`Trip` 模型、`trip_samples` 表与 `TripHistoryRepository` 仅保留为历史兼容层，无生产采样写入/读取路径（只有清库会碰表）。单测 347 个（减少 4 个已删行为的用例）、lint 0，release 3,457,879 bytes |
| **0.3.66（69）** | 清理高频运行时浪费：`HistoryRepository.record` 在事务外快速判重，空转轮询不再读设置、不再开 Room 写事务；`batteryKwh` 不再写入采样，旧行保留；每日清理移到进程级 IO scope，不再挡首次刷新。冷启动不再重复全量重画桌面，交给 `WidgetUpdateReceiver` 与车况刷新推送。首页轮询间隔改为 settings 流更新，循环内不再每轮读 DataStore。车况信号直接 `Map` 解码，省掉 `Map → JSONObject → Map` 往返；`EnergyParser` 正则提成常量，原始字段遍历上限 120 条。数据页映射不再二次过滤窗口，`stats` 与 `sessions` 共用同一批会话。单测 349 个、lint 0，release 3,457,695 bytes |
| **0.3.67（70）** | 收口数据页同源状态与行程兼容层：删除 `DataUiState.sessions`，本地窗口会话只从 `stats.rangeSessions` 出；服务端充电概览/充电段共用同一个惰性 `ServerChargeSummary`，不再各自求和。删除 `computeDataStats` 与对应测试，窗口入界改由 `HistoryAggregator` 的 3 个边界用例直接覆盖。下线无生产调用的 `VehicleRepository.loadTripHistory`、`AuthApi/EnergyApi.energyTrips`、`TripHistoryRepository.load/enrich/pruneKeepDays`；保留 `Trip`/`trip_samples`/`TripSampleStore.clear` 作为清库兼容层。清理失败时回退 `lastCleanupMs` 占位，下一次插入可重试。单测 349 个、lint 0，release 3,455,971 bytes |
| **0.3.68（71）** | 拆掉运行时假依赖与假刷新态：数据页刷新不再读 `SettingsRepository`，`EnergyReportResult` 删除没有 UI 消费方的 `settings/settingsError`，数据页失败不再因读设置失败降级为空态；首页 30 秒轮询不再把 `refreshing` 置真，下拉指示与 TopBar 刷新按钮只在用户主动刷新时出现；退出登录后 `seedJob` 置空，再登录可重建首帧缓存预载；一次 Loaded 只读一次 `StatusMirror` 快照；离页清掉残留的 `refreshing`；`HistoryRepository.snapshot` 的窗口起点只算一次。单测 347 个（删除 2 个 settings 失败用例）、lint 0，release 3,454,551 bytes |
| **0.3.69（72）** | 会话隔离与裁决收口：`SessionRepository` 增加持久化 `sessionEpoch`（登录/登出递增、登出不删除），`ExecuteControlCommandUseCase` 发送前钉住账号+车辆+代次，网络返回/取消/异常后都重核，旧回执只结旧队列、不再写事件/镜像/桌面；`ControlWorker` 同样用代次 fence，并把发送前 `preState` 改用当前镜像重算后随 `markRunning` 落库；后备箱/车窗到期 `MISMATCH` 改 `UNVERIFIED`，锁存型仍 `FAILED`；数据页新鲜度短路的 `Refresh` 也会更新 `nowMs`。删除 `VehicleStatusSnapshot.name/pushedSurface` 两个无生产消费方字段。单测 352 个（新增会话代次、旧回执抑制、瞬态裁决、数据页时钟用例）、lint 0，release 3,458,691 bytes |
| **0.3.70（73）** | 补齐 P0 的队列侧漏洞：`pending_control` 行本身没有会话身份，同账号登出再登录后 Worker 会拿新会话去执行旧 PENDING 行。新增 `ControlQueueSessionLedger` 旁路账本（只存 pendingId → sessionEpoch），入队时钉住代次；`ControlWorker` 发送前、`ReplayPendingCommandsUseCase` 补发前、`AdjudicateUncertainCommandsUseCase` 裁决每个旧行前都核对，缺失账本（0.3.69 及更早的行）直接 `CANCELLED`，不再发送/写事件/写镜像。单测 354 个（新增队列账本与入队代次用例）、lint 0，release 3,461,655 bytes |
| **0.3.71（74）** | 收口 P1：首页首帧 `seedFromCache` 的 `StatusMirror.peek()` 改走 `HomeMirror.peekOnIo()`，在 IO 上完成首次 SharedPreferences 读取后再回 Main 更新 state；`DataViewModel` 与 Glance/磁贴的同步读保持原样。`ControlQueueSessionLedger` 改 KTX `edit {}`，清掉 0.3.70 引入的 3 条 `UseKtx` warning。新增 `tools/status.ps1`，从版本文件、JUnit XML、lint XML、APK 与 apksigner 读取事实刷新 `docs/status.md` 标记区；`tools/verify.ps1` 成功后自动调用，状态表不再手写。新增 `HomeMirrorIoTest` 锁住 seed 读取不在调用线程执行。单测 355 个、lint 0，release 3,461,791 bytes |
| **0.3.72（75）** | 收口 P2：`StatusRefreshWorker.schedulePeriodic` 进程启动改用 `ExistingPeriodicWorkPolicy.KEEP`，已有同名周期 Work 时不再重复 `UPDATE`；设置/登录变更仍走 `applySchedule` 的 `UPDATE`。补发路径先 `pruneIfDue`（进程内 24h 节流）再用 `activeCount == 0` 短路，空队列回到前台不再跑 `failExhaustedPending`/`inFlightCount`/`pendingForReplay`。删除无消费方的 `EnergyReportResult.vehicleId`。新增 `pruneIfDue` 节流测试；单测 356 个、lint 0，release 3,461,791 bytes |
| **0.3.73（76）** | 收口 P3：`MilanIconButton` 补必填 `contentDescription` 与禁用态语义，首页刷新按钮可读“刷新车况”；组件拆到独立文件，`MilanUi.kt` 447 → 409 行。`StatusRefreshWorker` 未登录冷启动不再重排周期刷新（明确无会话直接取消，读取失败仍保守调度）；周期请求加 `NetworkType.CONNECTED`，离线不唤醒；新增 `spec_version` 标记，0.3.72 及更早的旧 Work 升级后首次启动走一次 `UPDATE`，避免 `KEEP` 留住旧规格。新增图标语义与调度策略测试；单测 365 个、lint 0，release 3,462,271 bytes |
| **0.3.74（77）** | 收尾遗留重试行：删除全局 `failExhaustedPending`，改为 `ControlQueue.closeExhausted(vin, expectedEpoch)`，按 VIN 查询后逐行核对会话账本——当前会话落 `FAILED`，旧会话落 `CANCELLED`，别的 VIN 不受影响。`ReplayPendingCommandsUseCase` 先核对账本/当前会话与 `selectedVin`，再做未知指令的 `mirror.finish`，避免旧会话失败文案刷到当前 VIN。新增跨 VIN/跨代次收口测试；单测 366 个、lint 0，release 3,461,175 bytes |
| **0.3.75（78）** | 首页卡片重设计：状态卡 2×2（锁止/充电/车内温度/哨兵）并补充电预计充满时间；车身拆为「开合状态」+「车身控制」（车门/车窗/后备箱/前舱三态），充电拆为「充电详情」+「充电控制」（充电功率/包电压/电池温度），车辆状态拆为「行驶数据」+「胎压与电池」（四轮位独立胎压）；空调补风量。新增卡片只读真实信号，未新增电费/健康分/估算能耗。新增 `HomeHealthTextTest`、卡片截图与长文件基线下调；单测 375 个、lint 0，release 3,463,883 bytes |
| **0.3.76（79）** | 首页第一性原理收口：Hero 去掉重复 ETA；充电详情只在非 IDLE 时出现，未充电只留控制；电池三项只归充电详情；车身全关收起开合卡；充电控制改单主按钮 + 解锁枪；驻车时行驶数据压成一行；胎压完整时不再重复“4/4 已上报”；空调风量只在开启时显示；700dp 状态/控制、详情/控制、行驶/胎压双列。新增 `HomeStatusCopy.kt`、`DriveCards.kt`、`ChargeMetrics.kt`，`HomeCards.kt` 521 → 482 行；单测 383 个、lint 0，release 3,463,183 bytes |
| **0.3.77（80）** | 首页卡片紧凑化：新增 `HomeDensity`，卡片内边距 22/20/18 → 14dp、卡间 12 → 8dp、分组 26 → 16dp；删除首页五条重复 `SectionHeader`；Hero 电量 54 → 40sp、续航 48 → 34sp；空调四动作 2×2 → 一行四枚紧凑瓦片；常规控制瓦片减高、状态/胎压格收边、位置地图 156 → 120dp；快捷动作圆形点击区 64 → 56dp。组件截图：360dp 状态+空调 336px 高、车身/充电三卡 505px、700dp 双列六卡 577px。长文件基线 `MilanUi.kt` 442 → 417、`HomeCards.kt` 482 → 479、`HomeScreen.kt` 444 → 438；单测 383 个、lint 0，release 3,462,995 bytes |
| **0.3.78（81）** | 首页特斯拉式折叠：Hero + 四快捷动作之后，空调 / 车门与车窗 / 充电 / 车辆状态 / 位置收成五条 48dp 折叠行，默认只显示图标、标题、状态摘要与 chevron，点开才展开原卡片且同时只展开一条；异常只染色不自动弹开。新增 `HomeSectionRow.kt`、`HomeSections.kt`，`HomeScreen.kt` 491 → 410 行，长文件基线 438 → 410；默认首页移除 `OpenPanelHints` 与 `RawSignals`。360dp 首屏截图 360×541，五条入口全部在首屏内；单测 387 个、lint 0，release 3,465,051 bytes |
| **0.3.79（82）** | 首页快捷动作与 4×2 小组件动作改特斯拉式线稿：新增 `ic_tesla_lock/unlock/climate/trunk_closed/trunk_open/horn` 六个 24 viewport、1.8dp 圆头描边矢量；`MilanActionIcon` 支持 tint，首页图标 30dp、保留动作名、状态副标题只留在 contentDescription；小组件 `ActionTile` 删除 44dp 圆角图标床，图标 28/30dp 直接落在黑底、每列保底 48×48dp 点击区并按 enabled/active 着色。空调图标两次返工后改成三条开放叶片 + 中心圆环，30dp 下不再读成三叶草。删除无引用的 `ic_action3d_*`/`ic_premium_*` 共 14 个资源，lint 14 条 `UnusedResources` 清零；单测 387 个、lint 0，release 3,154,046 bytes（-311,005 bytes） |
| **0.3.80（83）** | 特斯拉图标一比一：用 OpenCV 从用户新参考图描摹四枚实心 glyph（无钥匙孔锁、四花瓣风扇、实心闪电、哨兵眼），输出 24 viewport evenOdd 矢量；首页删动作名与副标题，64×64dp 点击区 + 24dp 图标、四枚统一灰色；快捷动作改锁/空调/充电/哨兵，充电按 `ChargeState.isKnown` + `isCharging`、哨兵按 `sentryOn` 三态，未知禁用；小组件 `ActionTile` 改 48×48dp + 24dp 无文字图标，动作同首页；删除 `ic_tesla_trunk_*`/`ic_tesla_horn` 与映射，`QuickControls` 拆到独立文件，`HomeCards.kt` 479 → 341 行；单测 387 个、lint 0，release 3,153,849 bytes，SHA-256 `7d3a4b8c8684e319c1e2e805f0d60f5a1e96e498d2517752670748bc80374c96` |
| **0.3.81（84）** | 卡片图标特斯拉化：新增按参考图「控制」行描摹的实心车头 `ic_tesla_car`（挡风玻璃/头灯镂空）、参考图「地点」行的实心导航箭头 `ic_tesla_arrow`、同语言实心轮圈 `ic_tesla_tire`；折叠行与卡片标题改走 `MilanCardIcon`（18/14dp），车门与车身控制用车头、充电用闪电、位置用箭头、胎压用轮圈，车辆状态保留三根实心柱；`MilanIcons.kt` 511 行超基线，拆出 60 行 `MilanCardIcons.kt` 后回到 464 行；单测 387 个、lint 0，release 3,155,069 bytes，SHA-256 `471e34ce600bcd2d6e1c6d85a5dc4d6a9ead64a4409053db4b542d050f3c51e5` |
| **0.3.82（85）** | 毛玻璃卡片与卡内实心图标：新增 `MilanGlass` 叠层（半透明冷白 + 左上柔光 + 1dp 冷白边 + 顶部高光），`MilanCard`、折叠行、卡内状态格/控制瓦片全部改暗色毛玻璃；首页铺 `HomeBackdrop` 冷灰蓝雾化光斑，折叠行去分割线改 6dp 间距玻璃胶囊；新增 `ic_tesla_window` 双窗、`ic_tesla_trunk` 车尾，`HomeOpenStateCell`/`ControlTile`/哨兵行/开合提示全部走 `MilanCardIcon`；只有 12dp HeroBadge 与 chevron 保留线稿；单测 387 个、lint 0，release 3,161,290 bytes，SHA-256 `1551f680f7eec7ff38eb936e85ba078f5f6a821c99e4a4f15f526dac06aa5482` |
| **0.3.83（86）** | iOS 26 液态玻璃：接入 Haze 2.1 `haze`/`haze-glass`，新增 `HomeGlassHost` 把 `HomeBackdrop` 唯一标成 `hazeSource`、用 `HazeInput.Sources` 避免卡片自采样递归；`MilanCard`/折叠行/卡内瓦片按 24/20/18dp 三套 `GlassStyle` 走真实折射、深度模糊、Fresnel 边缘与 specular，叠 1dp 渐变边 + 左上 2dp 软高光 + 斜向镜面反射；`MilanTheme` 固定 Compose night 外观，修掉浅色系统下 Haze 回退成发白磨砂；背景加右上主光、冷白环、斜向柔光带与卡片下缘反光；单测 387 个、lint 0，release 3,261,786 bytes，SHA-256 `550099d8b706a40c64b459060684f886c711f5bebb54cbc3c088ce48901f3de1` |
| **0.3.84（87）** | iOS 26 液态玻璃 clear 版：三套 `GlassStyle` 从 `GlassOptics.regular` 换到 `GlassOptics.clear`（折射 `.96–1.0`、边缘位移 `40–56dp`、fold `.46–.58`、detail `.90–.95`、中心模糊 `2.2–3.5dp`）；tint `.52/.42/.36 → .26/.22/.18`，`backgroundColor .10 → .02–.03`，去掉整卡斜向灰膜与 8–18dp 厚斜面，只留 1.2dp 白色渐变边、1dp 内侧二次反射、1.6dp 右下暗边、1dp 青/紫色散与顶部 specular；`HomeBackdrop` 提高青/蓝/紫光团和斜向 caustic、降低暗角；`MilanGlass` 拆成入口/样式/绘制三文件，修掉 446 行门禁失败。单测 387 个、lint 0，release 3,305,166 bytes，SHA-256 `3d8ab87fb9e0e24da4fe2893864ddc8b3b29af4db95fca0c473a4d0080a758ca` |
| **0.3.85（88）** | 特斯拉式首页回退：停止液态玻璃方向，首页改纯黑底 + 3/4 前左黑车 Hero + 左上电量/续航/驻车 + 四枚无文字快捷图标 + 五条无卡片全宽折叠行（56dp、1px hairline，展开后才出现实心深灰卡片）。删除 MilanGlass/MilanGlassStyles/MilanGlassPaint/HomeGlassHost/HomeBackdrop 与 Haze 2.1 依赖，MilanCard/ControlTile/卡内格改平涂，HomeSections 去掉 hazeGlassContainer，HomeSectionRow 去掉玻璃与圆角；MilanTheme 不再固定 uiMode。新增 b01_hero.webp（1200×567 透明黑车，无前车牌框）。信息架构与控车逻辑不变。单测 388 个、lint 0，release 3,240,479 bytes，SHA-256 c6237916b3212ab789bceedb5665598479291b10bc01274149055c9c851ab598 |
| **0.3.86（89）** | 首页信息卡回退：保留 0.3.85 的纯黑底、四枚无文字快捷图标与五条无卡片全宽行，Hero 撤掉 3/4 车图，恢复电量/续航信息卡（左侧电量 40sp、右侧剩余续航 34sp、5dp SOC 条、2×2 锁止/充电/空调/车身四状态）。删除 b01_hero.webp 与 Image/BoxWithConstraints 引用，StatusHeroRenderTest 回到数字断言。信息架构与控车逻辑不变。单测 388 个、lint 0，release 3,157,726 bytes，SHA-256 6ab37977ae6dcc58b1eed3e430d9ecb42c426a9e227b1d6714d317d2a85e0df7 |
| **0.3.87（90）** | 圆角与图标统一 + 数据页增量：卡片 24dp→16dp、卡内控件 18dp→12dp；信息卡四状态与底部三 Tab/宽屏 Rail 统一实心 Tesla glyph，新增 ic_tesla_chart/person；数据页里程卡加日均/最高/有行驶天数与均值虚线，能耗构成加附件占比，新增充电习惯卡（均值/快慢充/最大单次/四段时段）。396 单测、lint 0，release 3,164,718 bytes，SHA-256 5665f509b14f1af0e49b6db845484fb14587e6f399a2d7d9b3728d043ed02dbf |
| **0.3.89（92）** | 五步法清理：数据页“驾驶行为”卡改名“行程摘要”（它只有云端均速/最高车速，没有急加速/急刹/怠速）；删除充电摘要卡下线后无消费方的 `ServerChargeSummary.count/latest`，只保留枪端电量求和；B 方案采样层无生产调用但仍保留，等产品决定。401 单测、lint 0，release 3,145,630 bytes，SHA-256 e84a499192e3ebced777c5a9dcf33c39683b3564b1fbc622f82ccfd74cae88bb |
| **0.3.88（91）** | 数据页取消概览/充电分段，充电段并入同一页连续滚动；删除重复的充电摘要卡，保留自上次充电/充电习惯/服务端与本地记录；新增云端驾驶行为卡，只显示行程均速与最高车速（均速含停车等待，急加速/急刹/怠速没有字段）；原始信号保留未映射数字 ID 并支持复制。401 单测（:core 76 + :app 325）、lint 0，release 3,145,242 bytes，SHA-256 de29d6ceb55f36d75aa463e8db8ce707304bdba21dbd2d9bc71194386790d591 |

## 已知限制

- 极验（Geetest）WebView 方案已接入（`ui/login/GeetestCaptchaDialog`）；服务端 `riskType` 变化时需要复验页面脚本。
- `shumei.dex` / `libsmsdk.so` 为第三方 SDK 二进制，请勿公开分发。
- 小组件、磁贴、Doze 后台刷新的实际表现需真机验证。
- lint 当前 0 error / 0 warning；targetSdk 跟进到 37 后仍需真机复核系统行为。
- **首页信息卡是纯 Compose 布局**：电量/续航/SOC 条/2×2 状态均由 `VehicleStatus` 真实字段绘制，不含车图、不依赖图片资产；本机无真机/模拟器，截图来自 Robolectric NATIVE，最终屏幕观感需真机确认。
- **服务端充电历史接口尚未在国内账号真机验证**：契约来自零跑云端公开文档（`charge/daily/detail/page`），国内走 `appgateway.leapmotor.com`，`vin/timeZone/startTime/endTime/pageNum/pageSize` 全部参与网关 HMAC-SHA256；若服务端返回业务拒绝，界面会回退本地采样并显示“服务端充电记录读取失败”的原因。首次真机刷新时重点看这条提示。
- **行程页已删除（0.3.45）**：CN 云端逐段接口不返回、本机采样又缺回程，继续展示只会留下“数据太少 / 少一段”的残页；已移除行程分栏与 `TripCollectorService`。旧 `trip_samples` 表仍留在 Room，清空缓存或退出登录会一并删除，不再新增采样。
- **服务端充电记录不含起止 SOC**：只显示起止时间、AC/DC 与充电枪输出电量；未接入实际电费账单，不按设置电价估算电费。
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
  `QuickControlsLayoutTest`（真实 Grid 测量，断言行数/列距）与 `QuickControlsScreenshotTest`
  （`GraphicsMode.NATIVE` 真实绘制，产出 `docs/shots/quick-controls-{360,700}dp.png`）都在 JVM 上跑；
  真机截图与 Grid 相比 `Row` 的 measure 开销**未验证**（`adb devices` 为空）。








