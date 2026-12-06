# MILAN 当前状态

<!-- status:auto:begin -->
最后验证：2026-12-06 10:29（`pwsh tools/status.ps1 -ApkPath dist/MILAN-B01-0.4.67-20261206.apk`）

| 项 | 当前值 |
|---|---|
| 版本 | `0.4.67` / `versionCode 170` |
| 生成时 HEAD | `274fe49` |
| 发布清单 | `docs/releases/0.4.67.md`（APK 构建来源、Git、hash） |
| 变体 | release，ABI `arm64-v8a` |
| 单测 | **576 个，576 通过 / 0 失败 / 0 错误 / 0 跳过**：`:core` 89（纯 JVM）+ `:app` 487（Robolectric） |
| lint | `lintDebug` 0 error / 0 warning |
| APK | `dist/MILAN-B01-0.4.67-20261206.apk`，3,118,419 bytes，SHA-256 `cab15fea145ca365af225d6178ecd3612e04a5733fc59e2b482472d91adb0ba8` |
| 签名 | V2 证书 SHA-256 `744859fee215c1d1f5da16a6cb5d2c840843c9654cd56e2d4dcdd38cecbcb116` |
<!-- status:auto:end -->

> “生成时 HEAD”是状态表生成时的本机 HEAD；APK 的构建来源、文件 SHA-256 与签名证书见发布清单。
>
> **2026-12-06 控车信号 overlay**：`StatusMapper.optimisticSignals()` 不再整表复制，改用只读 `SignalOverlay`；300 key 合并微基准 **196.5x**、2,000 key **733.9x**（仅信号合并路径，不是整 App 端到端）。新增 `ControlPhaseMachinePropertyTest` 20,000 组随机事实/事件、`ControlPhaseMachineModelCheckTest` 6,676,992 个抽象转移、`SignalOverlay` 只读视图测试。`pwsh tools/verify.ps1` 为 **576 tests / 0 failure / 0 error / 0 skip**、lint 0；产物 `dist/MILAN-B01-0.4.67-20261206.apk`（SHA-256 `cab15fea…0ba8`）。详见 [`review/2026-12-06-极限工程-性能与不变量.md`](review/2026-12-06-极限工程-性能与不变量.md)。
>
> **2026-12-05 解锁不同步修复后**：桌面推送去掉 `getAppWidgetIds` 预判、App 退后台强制重画，并把“effect 只能覆盖不晚于它的遥测”统一到首页与小组件（同时比较服务端采集/本机接收时间）。本地 `pwsh tools/verify.ps1` 为 **569 tests / 0 failure / 0 error / 0 skip**、lint 0；`:app:assembleRelease`、V2 签名与 `arm64-v8a` 已验，产物为 `dist/MILAN-B01-0.4.66-20261205.apk`（SHA-256 `9f18c424…18c00`）。上一轮 14 处重打磨记录见 [`review/2026-12-05-重打磨-控车链路与测试隔离.md`](review/2026-12-05-重打磨-控车链路与测试隔离.md)。
>
> **读历史段时注意**：下方各版本段记录的是**当时**的实现，其中不少组件后来已被删除。
> 当前代码里已不存在：底部 `TabBar` / 宽屏 `NavigationRail`（`MilanShell` 是单页首页，
> 数据与「我的」收进首页折叠卡）、`MilanDivider`、玻璃系（`MilanGlass*` / `HomeGlassHost` /
> `HomeBackdrop` / `GlassStyle` / `GlassOptics`）、`b01_hero.webp`、`OpenPanelHints`、
> `ServerChargeSummary`、`DrivingBehaviorCard`、`CollectedTrip` / `TripSampleStore`。
>
> **截图**：`docs/shots/` 已于 0.4.59 整体删除（41 张旧图多数画着已删除的界面，如三 Tab 外壳）。
> 历史审查文档里提到的 `docs/shots/*.png` 是当时的产出记录，文件已不存在。
> 当前实现的预览由截图测试写到 `build/reports/screenshots/`，不纳入版本库。

## 0.4.58 已验证的行为（死设置清理 / 系统入口门禁 / 首页乐观合并）

- **删除电价 / 电池容量死设置**：`AppSettings`、设置页“车辆参数”卡、`NumberDialog` 与配套测试全部删除；旧 DataStore 键无读取方，保留为无害残留。
- **小组件 / 磁贴能力门禁**：新增 `VehicleCapabilityStore`，登录与车况刷新解析车辆列表后按账号 + VIN 缓存能力/权限；`enqueue()` 与 `runQueued()` 对“已知不支持”的指令直接拒绝，缓存未知时放行。
- **首页合并桌面 / 磁贴乐观车况**：`StatusSnapshot` 带 `controlEffect` / `controlEffectAtMs`，`VehicleStatus` 带本机 `receivedAtMs`；`HomeSurfacePhase` 只在 effect 新于当前车况时合并，点解锁后锁图标立即翻转，旧 effect 不覆盖新遥测。
- **合并重复映射**：新增 `ControlEffects` 作为唯一字段映射；`StatusOptimism` 只保留信号补丁，`StatusSnapshotStore` 删除重复 `when`。
- **测试**：源码 `:app` 509 + `:core` 99 = **608 通过 / 0 失败 / 0 错误 / 0 跳过**；`lintDebug` 0 error / 0 warning。发布包见 [`docs/releases/0.4.58.md`](releases/0.4.58.md)，2026-12-04 重构建后已包含全部 608 对应的源码（含 `ControlWorker` 历史 `PENDING` 行门禁）。
- **未验证**：无 adb / 模拟器，桌面与磁贴点击后的首页图标翻转、通知与退出登录清通知栏均未真机验证。

## 0.4.57 已验证的行为（全项目体检）

- **能力门禁口径统一**：`VehicleCapabilities` 的能力侧合并 `abilities + funcConfig`、权限侧合并 `rights + moduleRights`，与 `abilitiesKnown/rightsKnown` 完全一致；只下发 `funcConfig`/`moduleRights` 时不再把遮阳帘、电池预热误判成“不支持/未授权”。新增两条回归用例。
- **首页重组路径去分配**：能力词元在构造时归一化一次；`ControlCommands.byLabel()` 从 25 条线性扫描改成 Map 查表。
- **通知与登出收口**：退出登录清 `VehicleAlertStore` 并撤掉通知栏提醒；通知删掉会让第二次同类事件静默的 `onlyAlertOnce`，小图标从 launcher 前景换成单色 `ic_tesla_car`。
- **死代码/格式清理**：删 `AlertMemory.lastSoc`、`ControlCompletionUseCase.finish()` 的 `label/state/cause` 死参数；修 `applyEffect`/`ProfileScreen` 缩进、Manifest 残留注释、`status.ps1` 的 v2 校验。
- **测试**：`:app` 507 + `:core` 99 = **606 通过 / 0 失败 / 0 错误 / 0 跳过**；`lintDebug` 0 error / 0 warning。具体 APK 大小、SHA-256 见 [`docs/releases/0.4.57.md`](releases/0.4.57.md)。

## 0.4.4 已验证的行为

- **空调动作统一为圆形键**：48dp 圆底、20dp 图标、动作名在下；`关空调` 用 Power、`极速降温` 用 Snowflake、`极速升温` 用 Thermo、`极速通风` 用 Window。点击整组（圆 + 文字）而不是只点圆。
- **车身动作统一为圆形键**：车窗通风、开后备箱两颗 48dp 圆键等距排布，标签在下；不再使用 chevron 行，避免“看起来像跳转、实际是立即执行”。
- **充电主按钮**：48dp 通栏、1dp 描边、深色底，和 Tesla 的 Stop Charging 同一层级；解锁枪保留文字链，避免两个同等重量的按钮抢主次。
- **状态与禁用**：圆形键的激活态用更深圆底；busy 时圆内显示 spinner，禁用时整组降到 45% 透明度，语义仍是 Role.Button。
- **测试**：`:core` 83 + `:app` 383 = 466 通过 / 0 失败；`lintDebug` 0 error / 0 warning。具体 APK 大小、SHA-256 与构建来源见 [`docs/releases/0.4.4.md`](releases/0.4.4.md)。

## 0.4.3 已验证的行为

- **卡片信息层级**：按特斯拉 App 的“一个主角数字 + 低对比标签 + 留白分组”重排；卡片标题提高一档亮度，正文不再处处加粗。
- **充电合并为一张能量卡**：电量、充电状态/充满时间、续航、进度、功率/电压/温度、主按钮与解锁枪在同一张卡里；去掉了重复的“详情卡 + 控制卡”和深色指标格。
- **车身状态四列**：车门/车窗/后备箱/前舱从 2×2 小方块改成一行四列读数，异常态才用黄色。
- **车身动作整行入口**：车窗通风、开后备箱改成图标 + 标题 + chevron 的整行点击区；哨兵模式保持独立开关行。
- **车辆与胎压合并**：P 挡/总里程与四轮胎压放进一张“车辆”卡；胎压只报数据完整度，不做健康推断。
- **测试**：`:core` 83 + `:app` 383 = 466 通过 / 0 失败；`lintDebug` 0 error / 0 warning。具体 APK 大小、SHA-256 与构建来源见 [`docs/releases/0.4.3.md`](releases/0.4.3.md)。

## 0.4.2 已验证的行为

- **座椅相关全部取消**：座椅只读模型、加热/通风 cmdid 301/370、四位置档位、座椅对话框、座椅信号映射与相关测试已从 UI 和协议层删除；旧版本队列里残留的座椅指令会被当作未知指令结案，不再补发。
- **保留精确空调**：cmdid 170，16–32°C、1–7 档、自动/制冷/制热/通风，canonical label 可往返；座舱只读保留风量/模式/内外循环/除霜。
- **测试**：`:core` 83 + `:app` 383 = 466 通过 / 0 失败；`lintDebug` 0 error / 0 warning。具体 APK 大小、SHA-256 与构建来源见 [`docs/releases/0.4.2.md`](releases/0.4.2.md)。

## 0.4.1 已验证的行为

- **座椅行可读的不可控原因**：座椅信号存在但当前不能下发时，行右侧直接写“P 挡驻车后可调”；有指令执行中写“控车中…”，不再只靠灰色 chip 让用户猜。
- **删除无生产调用的 `acAirVolume`**：空调风量只由 `ClimateStatus.fanLevel` 读取，避免同一语义两套实现；对应单测随 helper 一起删除。
- **测试**：`:core` 86 + `:app` 386 = 472 通过 / 0 失败；`lintDebug` 0 error / 0 warning。具体 APK 大小、SHA-256 与构建来源见 [`docs/releases/0.4.1.md`](releases/0.4.1.md)。

## 0.4.0 已验证的行为

- **座舱只读模型**：空调卡新增风量/自动-手动/制冷-制热-通风/内外循环/前风挡除霜摘要，以及四个座椅的加热/通风档位；缺失信号逐项保持 `--`，不回落成默认值。座椅行只在至少一个座椅信号存在时出现。
- **精确空调**：`设定空调 22°C 3 档 制冷` 这类参数化指令走 cmdid 170，温度 16–32、风量 1–7、模式自动/制冷/制热/通风；label 与 state 可往返，进程被杀后的补发仍能还原。
- **座椅加热/通风**：cmdid 301/370，位置 `left_front/right_front/left_rear/right_rear`，档位 0–3；单目标下发、信号能力门禁、P 挡门禁。协议与 `leapauto` 的 `buildSeatHeating/buildSeatVentilation` 交叉验证。
- **登录短信代次**：换号作废旧码、重发清空旧输入并提示“请使用最新验证码”，旧请求晚到不会把“已发送”写到新号。
- **测试**：`:core` 86 + `:app` 387 = 473 通过 / 0 失败；`lintDebug` 0 error / 0 warning。具体 APK 大小、SHA-256 与构建来源见 [`docs/releases/0.4.0.md`](releases/0.4.0.md)。
- **明确不做**：公告、3D 车模、保养、应用内更新、多选批量座椅、预约空调、独立副驾温度、每实例小组件配置；前风挡除霜本轮只读，方向盘/后视镜/遮阳帘/电池预热暂缓。

## 0.3.93 已验证的行为

- **登录链路**：`LoginViewModel` 改为普通 `ViewModel`，入口收敛到 `LoginIntent`；短信、数美指纹、token 交换、会话落盘与车辆列表全部走 `AuthRepository`，数美只在 `SecurityGateway` 实现层。新增 8 个登录 ViewModel 用例与登录 UI 边界门禁。
- **设计系统**：`MilanTheme` 增加语义色、`MilanTextSize` 与 `MilanMotion`；`ui/theme` 之外的颜色字面量与裸 `fontSize` 清零，并由 `DesignTokenUsageTest` 在每次全量测试中拦截。
- **卡片尺寸**：手机页面水平留白收紧为 8dp，卡片外宽约 95.5%；`MilanRadius.card` 改为 6dp，首页提示条、数据页卡片与登录错误卡统一使用同一 token。
- **测试**：`pwsh tools/verify.ps1` 为 core 76 + app 367 = 443 tests，lint 0。具体 APK 大小、SHA-256 与构建来源见 [`docs/releases/0.3.93.md`](releases/0.3.93.md)。

## 0.3.92 已验证的行为

- **截图**：`MainActivity` 删除 release 分支的 `FLAG_SECURE`，不再给窗口加截屏/最近任务预览拦截；系统截屏、录屏和最近任务预览可用。代价是车况、位置等画面不再有系统级遮挡，按用户明确要求开放。
- **分割线**：首页五条折叠行删除 1px hairline；个人页 6 处 `MilanDivider` 与组件本身删除；数据页里程说明、充电习惯、充电记录与本地采样列表之间的分隔线全部删除，改由留白和卡片边距分组。
- **Tab 栏**：底部 `TabBar` 顶部 1dp `MilanBorder` 线删除；宽屏 `NavigationRail` 本身没有画线，保留表面色差。
- **测试**：`pwsh tools/verify.ps1` 为 core 76 + app 356 = 432 tests，lint 0。截图测试重新生成 `milan-shell-360dp`、`home-tesla-folded-360dp`、`data-charging-merged-360dp`。
- 具体 APK 大小、SHA-256 与构建来源见 [`docs/releases/0.3.92.md`](releases/0.3.92.md)。

## 0.3.91 已验证的行为

- **控车队列**：PENDING 指令按动作分级硬 TTL（敏感 2 分钟、上锁/关窗 30 分钟、空调/充电 10 分钟、其他 5 分钟）；超时进入 `EXPIRED` 终态。Worker 重试前先看 `markRetry` 影响行数，已取消/已删除的行不再空转。
- **会话与展示一致性**：队列会话账本 `commit=true` 落盘后才返回；状态镜像区分原始遥测与叠加 effect；错误快照带目标 VIN 栅栏，VIN 不一致或目标未解析时先清空旧车镜像。
- **数据层**：数据库升到 v10，删除无读取方的 `status_samples.batteryKwh` 列与 `trip_samples` 表，历史采样保留；状态指纹覆盖 SOC、续航、充电、锁止、空调、车窗、哨兵、门/后备箱、里程、车速、车内温度、剩余充电时间、挡位、胎压、经纬度和 VIN。
- **网络边界**：只允许 `leapmotor.com` / `leapmotor.cn` 根域及子域，强制 HTTPS/443，拒绝用户信息、路径、query、fragment；关闭 OkHttp 重定向，响应体上限 2 MiB。
- **后台调度**：会话订阅失败按 1s→60s 指数退避；车况周期刷新增加 `requiresBatteryNotLow`，控车 Work 不加电池约束，低电量仍允许用户当场发起解锁/上锁。
- **取消语义**：新增 `runCatchingCancellable`，网络与登出路径登记/取消在途 Call；关键路径显式重抛 `CancellationException`。
- **测试**：`pwsh tools/verify.ps1` 为 core 76 + app 356 = 432 tests，lint 0；Room v2/v3 真库升级到 v10 的迁移测试通过。
- 遗留项：P2-9 的 MD5/AES-CBC 兼容风险仍为 OPEN，待安全负责人签字；P0-1/P0-4 未关闭。详见 [`docs/review/2026-11-26-车规级审查-全项目.md`](review/2026-11-26-车规级审查-全项目.md)。

## 0.3.90 已验证的行为

- 修复 0.3.88 遗留的 C 方案可达性问题：`RawSignals` 之前零生产调用，复制按钮在首页没有入口；现在接到“车辆状态”折叠行内，展开后显示“原始信号 N 项”，默认仍折叠，不占首屏。
- 删除首页 `OpenPanelHints` 死组件：没有生产/测试调用，且 `StatusHero` 车身徽章与“车门与车窗”折叠行已覆盖同一提醒。
- 删除首页底部静态说明“数据来自车辆实时上报，下拉可刷新。”；顶部新鲜度与下拉手势已覆盖同一信息。
- 清理 `HomeScreen.kt` 21 个无使用方 import；更新 `HomeCards` / `DataStateBlocks` / `DataScreen` 的过期注释。
- 数据页 `hasOtherData` / `skipOverviewHero` / `hasAnyData` 收敛为纯函数 `dataPageVisibility()` + `DataPageVisibility`，`DataScreen` 只算一次；新增 5 个分支单测。
- 新增首页“车辆状态展开后原始信号入口”测试；具体测试数、lint、APK 大小与 SHA-256 见 [`docs/releases/0.3.90.md`](releases/0.3.90.md)。
- 数据页视觉不变；首页 `home-redesign-health-360dp.png` 重生成，新增“原始信号 17 项 / 复制”入口截图。

## 0.3.89 已验证的行为

- 按五步法审查 0.3.88：保留“合并充电”，删除 `ServerChargeSummary` 在充电摘要卡下线后已无消费方的 `count/latest`，只保留枪端电量求和。
- “驾驶行为”卡改名为“行程摘要”：它只有云端逐段行程的均速/最高车速，没有急加速/急刹/怠速，不能用更大的名字承诺没有的数据。
- 新增 `TripSummaryCard.kt` 取代 `DrivingBehaviorCard.kt`；`serverChargeEnergyKwh` 作为 `DataUiState` 的唯一派生出口，`ServerChargeSummaryTest` 改为 `ServerChargeEnergyTest`。
- 401 个单测全通过（`:core` 76 + `:app` 325），`lintDebug` 0 error / 0 warning；release 3,145,630 bytes，SHA-256 `e84a499192e3ebced777c5a9dcf33c39683b3564b1fbc622f82ccfd74cae88bb`。
- 未执行的最大删除项：B 方案的本地行程采样层（`TripSampleStore.record/load/prune`、`TripHistory.kt`、`CollectedTrip.kt` 及 13 个测试）。它没有生产调用，但删掉会关闭 B 方案；等产品明确不做 B 后再删。

## 0.3.88 已验证的行为

- 数据页取消“概览 / 充电”分段，改为一条 `LazyColumn` 连续滚动；充电内容（自上次充电、充电习惯、服务端/本地记录）并入同一页。
- 删除概览页的充电摘要快捷卡，避免与充电习惯/充电记录重复展示次数与电量；`ChargingSection` 作为合并页的一个 item。
- 新增“驾驶行为”卡：从云端 `mileage/energy/detail` 的 `drivingRecordList` 直接取 `totalMileage/routeStartTs/routeEndTs/maxSpeed`，显示行程均速（总里程 ÷ 总时长，含停车等待）、最高车速、行程里程与最近一段；急加速/急刹/怠速没有字段，不显示也不反推。
- 原始信号保留未映射数字 ID（如 `100017`），并在“原始信号”卡增加一键复制，便于确认 B01 是否上报 SOH/循环/单体温度。
- 401 个单测全通过（`:core` 76 + `:app` 325），`lintDebug` 0 error / 0 warning；release 3,145,242 bytes，SHA-256 `de29d6ceb55f36d75aa463e8db8ce707304bdba21dbd2d9bc71194386790d591`。

## 0.3.87 已验证的行为

- 圆角收紧：卡片 16dp、卡片内控件 12dp、输入框/小面板 14dp、sheet 24dp。
- 电量/续航信息卡的锁、闪电、风扇、车身统一为实心 Tesla glyph（`MilanCardIcon`，13dp），不再混线稿和 Canvas 车。
- 底部三枚 Tab 与宽屏 Rail 统一为实心 glyph；新增实心柱状 `ic_tesla_chart`、实心头肩 `ic_tesla_person`。
- 数据页里程卡增加日均、最高单日、有行驶天数；柱图增加均值虚线。
- 能耗构成增加“附件占整车 X%”；只在附件与整车电量都存在时显示。
- 新增“充电习惯”卡：平均单次/平均功率/充电天数/平均时长、快慢充结构、最大单次、四段开始时段。
- `DataChargeSections.kt` / `DataTrendSections.kt` 拆分，超长文件 402/429 行降至 321/241 行。
- 396 个单测全通过（`:core` 75 + `:app` 321），`lintDebug` 0 error / 0 warning；release 3,164,718 bytes，SHA-256 `5665f509b14f1af0e49b6db845484fb14587e6f399a2d7d9b3728d043ed02dbf`。

## 0.3.86 已验证的行为

- 首页保留 0.3.85 的特斯拉式纯黑底、四枚无文字快捷图标与五条无卡片全宽行；Hero 撤掉 3/4 车图，恢复电量/续航信息卡。
- 信息卡：左侧电量 40sp、右侧剩余续航 34sp，中间 5dp SOC 进度条，下方 2×2 锁止/充电/空调/车身四状态；卡片为实心 `MilanSurface`，不透明玻璃。
- 删除 `b01_hero.webp` 与所有车图相关 `Image`/`BoxWithConstraints` 引用；APK 相应缩小 82,753 bytes。
- 测试更新：`StatusHeroRenderTest` 回到电量/续航数字断言，不再依赖透明 WebP；截图测试继续覆盖 360dp / 700dp 首屏与展开行。
- 388 个单测全通过（`:core` 75 + `:app` 313），`lintDebug` 0 error / 0 warning；release 3,157,726 bytes，SHA-256 `6ab37977ae6dcc58b1eed3e430d9ecb42c426a9e227b1d6714d317d2a85e0df7`。

## 0.3.85 已验证的行为

- 首页改回特斯拉式：纯黑底、3/4 前左黑车 Hero、电量/续航/驻车在左上、四枚无文字快捷图标、五条透明全宽折叠行 + 1px hairline；只有展开后的控制卡使用实心深灰面板。
- 删除 `MilanGlass.kt`、`MilanGlassStyles.kt`、`MilanGlassPaint.kt`、`HomeGlassHost.kt`、`HomeBackdrop.kt`；移除 Haze 2.1 依赖；`MilanTheme` 不再为玻璃固定 `LocalConfiguration.uiMode`。
- `MilanCard`/`ControlTile`/卡内格改平涂 `MilanSurface`/`MilanSurfaceHigh`；`HomeSections` 去掉 `hazeGlassContainer`，`HomeSectionRow` 去掉玻璃、圆角和 6dp 间距。
- 新增 `b01_hero.webp`（1200×567，透明底黑车，无前车牌框）；`StatusHero` 用车图替代原电量卡，首屏只保留电量/续航/驻车，车图下直接接四枚快捷图标。
- 首页信息架构与控车逻辑不变：四个快捷动作、五条折叠行、单条展开、异常染色、待确认文案均保留。
- 388 个单测全通过（`:core` 75 + `:app` 313），`lintDebug` 0 error / 0 warning；release 3,240,479 bytes，SHA-256 `c6237916b3212ab789bceedb5665598479291b10bc01274149055c9c851ab598`。
- 边界：Robolectric NATIVE 截图验证布局/车图解码/文字，本机无真机，最终观感需真机确认。

## 0.3.84 已验证的行为

- 三套 `GlassStyle` 从 `GlassOptics.regular` 换成 `GlassOptics.clear`：卡片折射 `1.0`/位移 `56dp`/fold `.58`/detail `.95`/中心模糊 `3.5dp`，折叠行 `.98/48dp/.52/.92/2.8dp`，瓦片 `.96/40dp/.46/.90/2.2dp`。
- tint 压到 `.26/.22/.18`，`backgroundColor` 降到 `.02–.03`；`edgeShadow` 降到 `.30–.34`，`specularIntensity` 提到 `.82–.90`，`ambientResponse` 提到 `.48–.55`，`fresnelExponent` 降到 `2.2–2.4`；按压 `lightingIntensity .82–.85`、`refractionMultiplier 1.22–1.24`。
- `milanGlassRim` 去掉 8–18dp 宽 bevel、整卡斜向灰膜和 Haze 路径上的 caustic，`edgeSoftness` 收到 `2/1.5/1dp`；只保留 1.2dp 外缘高光、1dp 内侧二次反射、1.6dp 右下暗边、1dp 青/紫色散、顶部 specular；`staticMilanGlass` 改为透明深青玻璃（fill `.40–.56`），保留局部 caustic 与 sheen。
- `HomeBackdrop` 冷色光场加饱和：底 `#0A2233 → #050C15 → #010204`，右上 `#2E86C8 .42`、左上 `#0C8A8A .30`、中左 `#185FA8 .34`、中右 `#6246B8 .28`、下左 `#136F6A .24`、下右 `#8A3E6F .18`；主 caustic `.22–.28`、暗角 `.24`。
- `MilanGlass.kt` 从 446 行拆成 `MilanGlass.kt`（入口/CompositionLocal）、`MilanGlassStyles.kt`（三套 `GlassStyle`）、`MilanGlassPaint.kt`（边缘/静态绘制），回到 400 行门禁内。
- 总测试 387 个全通过，`lintDebug` 0 error / 0 warning；release 3,305,166 bytes，SHA-256 `3d8ab87fb9e0e24da4fe2893864ddc8b3b29af4db95fca0c473a4d0080a758ca`。
- 边界不变：Robolectric 截图走 Haze fallback，只验证背景透出、薄边缘与文字；真实折射/模糊/色散需 Android 13/API 33+ 真机 GPU 复核。

## 0.3.83 已验证的行为

- 接入 Haze 2.1（`dev.chrisbanes.haze:haze:2.1.0` + `haze-glass:2.1.0`）：`HomeGlassHost` 创建 `HazeState`，只把 `HomeBackdrop` 标记为 `hazeSource`；玻璃卡通过 `HazeInput.Sources` 采样这层背景，不在卡片自身递归采样。
- `MilanGlass` 在 Home 源内改走 `hazeGlass`：24dp 卡片、20dp 折叠行、18dp 卡内瓦片三套 `GlassStyle`，启用 `GlassOptics.regular` 的折射、深度模糊、`SurfaceProfile.Squircle/Lip`、Fresnel、`chromaticAberrationStrength(0.08–0.11)` 与左上 specular；非 Home 页面仍走 0.3.82 的静态回退。
- `MilanTheme` 把 Compose `LocalConfiguration.uiMode` 固定为 `UI_MODE_NIGHT_YES`：Haze 的 Glass 按系统外观选深浅，浅色系统下回退路径会把卡片画成约 `#969698` 的发白磨砂；固定 night 后回退也是深色玻璃，真机全渲染路径不受 MaterialTheme 影响。
- 玻璃边缘叠了 1dp 冷白渐变边、左上 2dp 软高光、短 top specular、斜向镜面反射和右下暗边；`HazeInput.Sources` 的完整折射在 Android 13/API 33+ 的 GPU 渲染器上生效，Android 12/12L 只近似 blur/tone，12 以下退回 scrim；Robolectric 截图是 Haze 降级路径，只能验证深色回退、边缘高光与文字可读性，不能替代真机 GPU 复核。
- `HomeBackdrop` 增加右上冷光、冷白环、斜向柔光带、卡片下缘反光与暗角；全部是 Canvas 渐变，不新增全屏 RenderEffect。
- 总测试 387 个全通过，`lintDebug` 0 error / 0 warning；release 3,261,786 bytes，SHA-256 `550099d8b706a40c64b459060684f886c711f5bebb54cbc3c088ce48901f3de1`。

## 0.3.82 已验证的行为

- `MilanCard`、五条折叠行、卡内状态格/控车瓦片全部改暗色毛玻璃：半透明冷白叠层 + 左上 45° 柔光 + 顶部短高光 + 1dp 冷白边；首页背后铺 `HomeBackdrop` 的冷灰蓝雾化光斑，卡片透出背景层次。
- 折叠行从“行 + 分割线”改为 6dp 间距的独立 20dp 玻璃胶囊；展开卡片仍在胶囊下方 6dp。
- 卡内 14dp 状态格与控制按钮全部改 `MilanCardIcon`：新增 `ic_tesla_window` 厚框双窗、`ic_tesla_trunk` 车尾剪影，`Window/Trunk/TrunkClosed` 不再回落到线稿。
- 开合状态四格、车窗通风/后备箱控制瓦片、哨兵模式行、开合异常提示条均使用实心图标；12dp HeroBadge 与 chevron 仍保留线稿，避免小尺寸糊成一团。
- 总测试 387 个全通过，`lintDebug` 0 error / 0 warning；release 3,161,290 bytes，SHA-256 `1551f680f7eec7ff38eb936e85ba078f5f6a821c99e4a4f15f526dac06aa5482`。

## 0.3.81 已验证的行为

- 首页折叠行与卡片标题图标统一换成特斯拉式实心 glyph：空调沿用四花瓣风扇、充电沿用实心闪电，车门与车窗换成从参考图「控制」行描摹的正前方车头剪影，位置换成参考图「地点」行的实心导航箭头，车辆状态保留三根实心柱。
- 新增 `MilanCardIcon`：`Snowflake/Bolt/Car/Location/Shield/Tire` 走 `ic_tesla_climate/bolt/car/arrow/sentry/tire`，其它 kind 回落 `MilanIcon`；折叠行 18dp、卡片标题 14dp。
- 卡片标题同步：开合状态 / 车身控制用实心车头，充电详情 / 充电控制用实心闪电，行驶数据用三根实心柱，四轮胎压用实心轮圈；位置卡地址行、地图未配置占位、导航按钮也改用实心导航箭头。
- 车门与车窗不再使用线稿侧视车，车头 glyph 与参考图「控制」行的前脸、挡风玻璃和左右头灯缺口一致；位置箭头与参考图「地点」行的实心三角形一致。
- `MilanIcons.kt` 加入新映射后到 511 行，触发长文件基线；把 `MilanCardIcon` 与 `cardSurfaceImageRes` 拆到 `MilanCardIcons.kt`，`MilanIcons.kt` 回到 464 行（基线 475 内）。
- 截图：`home-tesla-folded-360dp.png` 折叠行五枚实心图标；`home-redesign-body-charge-360dp.png` 车身/充电卡标题；`home-redesign-health-360dp.png` 行驶数据/胎压卡标题。
- 总测试 387 个全通过，`lintDebug` 0 error / 0 warning；release 3,155,069 bytes，SHA-256 `471e34ce600bcd2d6e1c6d85a5dc4d6a9ead64a4409053db4b542d050f3c51e5`。

## 0.3.80 已验证的行为

- 按用户新上传的黑色 Model Y 特斯拉首页参考图（`docs/refs/tesla-home-black.png`）做像素级描摹：OpenCV 阈值 + `findContours(RETR_CCOMP)` + `approxPolyDP` 得到轮廓，再缩放成 24 viewport 的 `fillType="evenOdd"` 实心 `VectorDrawable`，不再手绘近似。
- 四枚 glyph 与参考图同形：锁是**无钥匙孔**的实心圆角矩形锁体 + 粗圆弧锁梁；风扇是**四个实心花瓣**绕中心留十字缝，不是三条曲线；闪电是实心折线；哨兵是带缺口的长眉 + 眼眶 + 圆形瞳孔。
- 首页 `QuickAction` 改成真正 icon-only：删除动作名与状态副标题，64×64dp 点击区（无障碍文案挂这里）、24dp 图标、视觉高度约 21dp；四枚统一 `MilanSecondary` 灰色，active 不再变白。
- 快捷动作集合改为参考图语义：锁 / 空调 / 充电 / 哨兵。锁按 `locked` 切换开合与“上锁/解锁”；充电按 `ChargeState.isKnown` + `isCharging` 发“开始/停止充电”，未知禁用；哨兵按 `sentryOn` 三态发“开/关哨兵”，未知禁用。后备箱/寻车仍在「车门与车窗」折叠区，不在快捷行。
- 4×2 小组件 `ActionTile` 删除 44dp 图标床、文字标签和 3dp 间隔：48×48dp 点击区 + 24dp 图标，动作同为锁 / 空调 / 充电 / 哨兵；顶部续航与后备箱/空调摘要保留。
- `actionSurfaceImageRes` 只映射 Lock / Unlock / Snowflake / Bolt / Shield；删除 `ic_tesla_trunk_open/closed.xml`、`ic_tesla_horn.xml` 与对应分支，避免 lint `UnusedResources`。状态行的 17–18dp `ic_action_*` 不变。
- `QuickControls` 从 479 行的 `HomeCards.kt` 拆到独立 `QuickControls.kt`；`HomeCards.kt` 降到 341 行，长文件基线不再增长。
- 定向截图：`quick-controls-360dp.png` 四枚全灰无文字、`home-tesla-folded-360dp.png` 快捷行 icon-only、`control-widget-344.png` 四枚无文字 48dp 动作；`compare-quick-row.png` 把参考图图标行与实现行上下拼接，用于核对形状与间距。小组件仍是 Robolectric 下的 Compose 复刻，不是 Glance 真机截图。
- 总测试 387 个全通过，`lintDebug` 0 error / 0 warning；release 3,153,849 bytes，SHA-256 `7d3a4b8c8684e319c1e2e805f0d60f5a1e96e498d2517752670748bc80374c96`。

## 0.3.79 已验证的行为

- 首页四快捷动作与 4×2 小组件动作改成同一套 `ic_tesla_*` 单色线稿：无图标底座、无发光、无 3D 位图，描边 1.8dp、24 viewport。
- 首页 `QuickAction` 图标 30dp、56dp 点击区不变；动作名保留，状态副标题不再显示，`hint` 仍进入 `contentDescription`。
- 小组件 `ActionTile` 删除 44dp 深色圆角图标床，图标默认 28dp、后备箱 30dp，直接落在黑底；每列保底 48×48dp 点击区，Glance `ColorFilter.tint` 按 enabled/active 着色。
- 空调图标返工两次后改成三条开放叶片 + 中心圆环，避免 30dp 下读成三个圆圈/三叶草。
- 删除无引用的 `ic_action3d_*` / `ic_premium_*` 共 14 个资源；lint 14 条 `UnusedResources` 清零，release 3,465,051 → 3,154,046 bytes。
- 截图：`quick-controls-360dp.png`、`home-tesla-folded-360dp.png`、`control-widget-344.png` 均已按新线稿重出。
- 总测试 387 个，lint 0。小组件预览仍是 Compose 复刻，不是 Glance 真机截图。

## 0.3.78 已验证的行为

- 首页从“Hero + 五张常驻卡片”改成“Hero + 四快捷动作 + 五条可展开折叠行”：空调 / 车门与车窗 / 充电 / 车辆状态 / 位置默认只显示图标、标题、状态摘要与 chevron，点开才展开原卡片；同一时间只展开一条。
- 新增 `HomeSectionRow`（平铺行，48dp 保底触控高度；18dp 图标；异常时图标/副标题用警示色）与 `HomeSections`（折叠行编排、默认全部收起、异常不自动弹开）。
- 默认首页移除 `OpenPanelHints` 与 `RawSignals`；车身未关/充电故障仍由 Hero 状态点和副标题承载，不再额外占一条横幅或调试卡。
- `HomeScreen.kt` 拆出 `HomeSections.kt`（109 行）与 `HomeSectionRow.kt`（93 行），自身 491 → 410 行；长文件基线 438 → 410。
- 360dp 首屏截图：`home-tesla-folded-360dp.png` 360×541，五条入口全部在首屏内；展开态 `home-sections-360dp.png` 360×421。
- 总测试 387 个，lint 0。

## 0.3.77 已验证的行为

- 首页卡片统一紧凑：卡片内边距 22/20/18 → 14dp，卡间 12 → 8dp，分组 26 → 16dp，标题到内容 14 → 10dp。
- 删除首页五条分组 `SectionHeader`（空调/车身/充电/车辆状态/位置）：卡片内部已有标题或状态，不再重复一行分组标题。
- Hero 电量 54 → 40sp、续航 48 → 34sp，内边距 22 → 14dp；空调卡温度 38 → 28sp，四个动作从 2×2 改为一行四枚紧凑瓦片（仍保底 48dp 触控高度）。
- 快捷动作圆形点击区 64 → 56dp，四个图标同步缩小；`QuickControlsLayoutTest` 同步改为 56dp，320dp 仍单行四项。
- 常规控制瓦片上下内边距 18 → 14dp；状态格/胎压格 12/11 → 10/8dp，行距 8 → 6dp；车身哨兵行 16/12 → 12/8dp。
- 位置卡地图 156 → 120dp，地址栏 16 → 12dp；导航按钮保底 48dp。
- 360dp 组件截图：状态卡+空调卡 336px 高，车身/充电三卡 505px 高；700dp 双列 6 张卡 577px 高。
- 长文件基线：`MilanUi.kt` 442 → 417，`HomeCards.kt` 482 → 479，`HomeScreen.kt` 444 → 438。

## 0.3.76 已验证的行为

- 首页不新增卡片，按第一性原理去重与条件化：Hero 只留电量/续航/锁止/充电/空调/车身结论，充电 ETA 只归「充电详情」。
- 「充电详情」仅在 `chargeState` 为 CHARGING/COMPLETED/FAULT/SCHEDULED/PAUSED 时渲染；IDLE/null 只留「充电控制」。充电控制改单主按钮（开始/停止二选一）+「解锁枪」，未知状态主按钮禁用。
- 电池电压/温度/充电功率只留在「充电详情」；「四轮胎压」只报四个轮位，`4/4 已上报` 完整时不再占 trailing。
- 车身四门/四窗/尾门/前舱全部明确关闭时收起「开合状态」，只显示「车身控制」；任一未知或打开才展开。
- 驻车（车速明确 0 且 P 挡）时行驶数据压成“已驻车 · P 挡 · 总里程”一行；行驶中展开车速/挡位/总里程。总里程带千位分隔。
- 空调风量只在 `acSwitch == true` 时显示；Hero 四状态点改为锁止/充电/空调/车身。
- 700dp 宽屏把车身「开合/控制」、充电「详情/控制」、车辆「行驶/胎压」并成双列。
- 新增 `HomeStatusCopy.kt`、`DriveCards.kt`、`ChargeMetrics.kt`，`TirePressureCard.kt` 收成纯胎压；`HomeCards.kt` 521 → 482 行，`HomeScreen.kt` 452 → 444 行。
- 新增 `bodyAllClosed`、驻车、里程、状态点、风量、充电主按钮/详情边界用例；总测试 383 个，lint 0。

## 0.3.75 已验证的行为

- 首页状态卡改 2×2 状态点：锁止、充电、车内温度、哨兵；充电中直接补“预计多久后充满 + 预计时钟”，不再只显示“充电中”。
- 车身分区拆成「开合状态」+「车身控制」：车门/车窗/后备箱/前舱按三态展示，前舱的 `hoodStatus`/`fbcmHoodStatus` 任一明确关闭即报关闭；车窗/尾门/哨兵动作保留。
- 充电分区拆成「充电详情」+「充电控制」：详情显示 SOC、预计充满、充电功率、包电压、电池温度；控制保留开始/停止/解锁充电枪，状态未知时两个开关都禁用且不高亮。
- 车辆状态拆成「行驶数据」+「胎压与电池」：四轮位独立显示胎压，电池电压低于 50V 按缺失处理，未充电不输出 0.0 kW。
- 空调卡补 `acAirVolume` 的“风量 N 档”；数据缺失时不显示，不推断循环/模式语义。
- 新增 `HomeHealthTextTest` 与 `HomeCardsScreenshotTest`；`HomeCards.kt` 676 → 521 行，长文件基线下调。

## 0.3.74 已验证的行为

- `ControlQueue.closeExhausted(vin, expectedEpoch)` 取代全局 `failExhaustedPending`：先按 VIN 查出 `PENDING AND retryCount >= maxRetry` 的遗留行，再逐行核对会话账本；当前会话落 `FAILED`，旧会话落 `CANCELLED`，别的 VIN 不受影响。
- `ReplayPendingCommandsUseCase` 先核对账本、当前 `sessionEpoch` 和 `selectedVin`，再做未知指令的 `mirror.finish`；旧会话/已切车的行只取消，不把失败文案刷到当前镜像。
- 新增 `ControlQueueTest.close exhausted is scoped to vin and session epoch`，锁住同 VIN 跨代次与跨 VIN 两条边界。

## 0.3.73 基线

- 首页刷新按钮补必填 `contentDescription`（“刷新车况”）与禁用态 `disabled()` 语义；`MilanIconButton` 拆到独立文件，`MilanUi.kt` 从 447 行降到 409 行，回到 442 行基线内。
- 未登录冷启动不再重排周期刷新：`StatusRefreshWorker.enqueuePeriodic` 先读会话，明确无会话就 `cancelUniqueWork`；会话读取失败仍按旧行为保守调度。
- 周期刷新加 `NetworkType.CONNECTED`，离线时不再被唤醒后重试两次；用户主动 `refreshNow` 不加约束。
- 新增 `spec_version` 旁路标记：0.3.72 及更早的旧周期 Work 在升级后首次启动走一次 `UPDATE`，否则 `KEEP` 会把没有网络约束的旧规格一直留住。
- 新增 `MilanIconButtonTest` 标签/禁用态用例、`StatusRefreshScheduleTest` 调度与规格版本用例。

## 0.3.72 基线

- 周期 Work 的进程启动路径改用 `ExistingPeriodicWorkPolicy.KEEP`：已有同名周期 Work 时不再每进程重复 `UPDATE`；设置开关/周期变更仍走 `applySchedule` 的 `UPDATE`，真正需要替换规格时不会漏。
- 补发维护节流：`ControlQueue.pruneIfDue` 按进程内 24 小时节流清终态行；`ReplayPendingCommandsUseCase` 在镜像闸门后先查 `activeCount`，没有活动行就直接返回，空队列回前台不再跑 `inFlightCount` / `pendingForReplay`。0.3.74 后原来的全局 `failExhaustedPending` 也已改为按 VIN + 代次收口。
- 删除无消费方的 `EnergyReportResult.vehicleId`；显式指定车辆的输入 `VehicleId` 仍保留，数据页继续只用 `vin`。
- 新增 `pruneIfDue` 节流测试。

## 0.3.71 基线

- 首页首帧 seed 的 `StatusMirror.peek()` 改由 `HomeMirror.peekOnIo()` 在 `Dispatchers.IO` 上执行，避免首次 `getSharedPreferences` 的磁盘加载占 Main；网络返回后的加载与控车后同步仍保持原线程语义。
- P1-1/P1-2/P1-3 已随 0.3.69 落地：Worker 用当前镜像重算 `preState`；后备箱/车窗到期 `MISMATCH` 写 `UNVERIFIED`；数据页新鲜度短路仍推进 `nowMs`。
- P1-4 收口：`tools/status.ps1` 从 `build.gradle.kts`、JUnit XML、lint XML、APK 与签名读取事实，只改 `docs/status.md` 的标记区；`tools/verify.ps1` 在测试与 lint 成功后自动调用它，当前表不再手写。
- `ControlQueueSessionLedger` 改用 KTX `SharedPreferences.edit {}`，把 0.3.70 引入的 3 条 `UseKtx` warning 清回 0。

## 0.3.70 基线

- 登录/登出递增持久化 `sessionEpoch`；入队时把 `pendingId → sessionEpoch` 写入旁路账本。
- `ControlWorker` 在发送前、`ReplayPendingCommandsUseCase` 在补发前、`AdjudicateUncertainCommandsUseCase` 在裁决每个旧行前都核对账本；缺失（0.3.69 及更早的行）或代次不一致直接 `CANCELLED`。
- 旧会话的控车回执只结旧队列，不再写事件账本、控车镜像和桌面。
- `ControlWorker` 发送前用当前 `StatusMirror` 重算 `preState`，并随 `markRunning` 落库。
- 后备箱/车窗到期 `MISMATCH` 写 `UNVERIFIED`；上锁/空调/哨兵/充电等锁存型仍可写 `FAILED`。
- 数据页 `Refresh` 在新鲜度短路时只更新 `nowMs`，不重新取数，也不启动每分钟 ticker。

## 未验证 / 未做

- 没有真机 Perfetto / Macrobenchmark / StrictMode 读数；首页 seed 移 IO 只是结构修正，不能写成“冷启动已优化”。
- Glance 在 targetSdk 37 真机、服务端充电历史国内真机仍待复核。
- P0/P1/P2/P3 已收口到 0.3.74；仍没有 WorkManager 调度日志/电耗真机读数，“未登录不排 / 网络约束 / 规格版本只 UPDATE 一次”只能由策略与测试推导，不记“已省电”。
- `status_refresh_schedule` 的 `spec_version` 是旁路标记；若 WorkManager 数据库被系统清掉而 SharedPreferences 仍在，启动路径可能继续按 `KEEP` 认为已有调度。正常应用数据清除会同时清两者。
- 0.3.69/0.3.70 的旧 PENDING 行没有账本，升级后会被 Worker/Replay 直接取消；这是 P0 的保守取舍，用户重新操作即可。



