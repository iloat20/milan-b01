# MILAN — 零跑 B01 个人控车 App 设计规格

- 日期：2026-11-16
- 版本：v1.0
- 状态：待用户审阅
- 参考项目：https://github.com/stephenwang1011/leapauto（仅作接口行为参考，不复制源码、资源与文案）
- 目标车型：2025 款零跑 B01 悦享版（纯电，带座椅加热/通风、哨兵模式）

---

## 1. 背景与目标

MILAN 是一款个人自用的 Android 控车 App，直接对接零跑官方服务接口，提供车况查看、远程控制、历史数据看板和桌面小组件/控制中心磁贴。

目标：

1. 用一套比官方 App 更直接、更少的操作完成高频控车。
2. 以特斯拉 App 的控车体验为参考：深色、极简、大车图首页、快捷操作优先。
3. 在参考项目已有能力之上做两项升级：**全新 UI/UX** 与 **数据看板/历史分析**。
4. 代码独立实现，不复制参考仓库源码、图片、文案与品牌素材。

非目标：

- 不替代官方 App 的售后、商城、社区等功能。
- 不做蓝牙数字钥匙、家庭共享、3D 展厅、车机 OTA、应用内分发。
- 不追求实时性承诺；所有远程控制都受车辆休眠、网络和云端限流影响。

---

## 2. 范围

### 2.1 第一版包含

| 模块 | 内容 |
|---|---|
| 登录与会话 | 手机号 + 短信验证码登录、4 位控车密码、Token 自动续期、退出登录 |
| 车辆与车况 | 车辆列表、当前车辆、实时车况、离线快照、下拉刷新 |
| 远程控制 | 门锁、车窗、后备箱、前备箱（若有）、空调、座椅加热/通风、方向盘加热、充电启停、解锁充电枪、寻车、哨兵（按车辆能力裁剪） |
| 数据看板 | 本周概览、7 日里程、6 周百公里电耗、充电记录、费用估算、电池使用趋势、导出 |
| 小组件 | 4×2 桌面小组件，电量/续航/锁车状态 + 4 个可配置快捷操作 |
| 磁贴 | 锁车/解锁、空调开关两个控制中心磁贴 |
| 设置与安全 | 账户、车辆能力、控车密码、生物识别、数据管理、免责声明 |

### 2.2 第一版不包含

- BLE 蓝牙数字钥匙与近场无感解闭锁
- 家庭共享/成员权限
- 3D 车模、主题商城、自定义皮肤
- 车机 FOTA 升级管理
- 充电完成/异常推送通知（列为后续增强）
- iOS、Web、手表端

### 2.3 车型能力策略

不硬编码「B01 一定支持某项功能」。控制项是否显示由三层共同决定：

1. 车辆列表返回的 `funcConfig`；
2. 实时 `signalMap` 是否出现对应信号；
3. 本地能力配置（首次连接时根据前两者生成，用户可在设置中修正）。

已知 2025 B01 悦享版具备座椅加热/通风与哨兵模式；前备箱、冰箱、天幕遮阳帘等按实际能力显示，不假设存在。

---

## 3. 合规与安全边界

- 本项目为非官方个人项目，应用内显著位置展示免责声明。
- 只使用本人账号与本人车辆，不提供代登录、代控车、账号托管。
- 不复制参考仓库的源代码、图片、图标、文案和主题资源。
- 接口路径、`cmdid`、`signalMap` 等属于互操作所需的事实信息；实现代码、数据结构与 UI 全部自行编写。
- 不公开分发包含官方商标或品牌素材的安装包；如未来分发，需先解决商标与接口使用授权问题。
- 所有凭证（手机号、Token、控车密码、VIN、位置）仅保存在本机，绝不上传到第三方服务。
- 日志与导出文件默认脱敏：手机号中间四位掩码、VIN 仅保留后四位、位置只保留最近一次且可关闭。

---

## 4. 用户与核心场景

单一用户：车主本人，一辆 2025 B01 悦享版。

核心场景：

1. **出门前**：打开 App 看电量与续航，远程开空调，确认车门已锁。
2. **到达后**：锁车，确认车窗/后备箱已关，哨兵开启。
3. **充电时**：查看充电功率与预计充满时间，必要时停止充电或解锁充电枪。
4. **周末复盘**：看本周里程、电耗、充电次数与费用。
5. **不打开 App**：通过桌面小组件或控制中心磁贴完成锁车/开关空调。

---

## 5. 功能需求

### FR-1 登录与会话

- FR-1.1 输入手机号，获取短信验证码并登录。
- FR-1.2 登录成功后依次完成：旧 Token 获取 → 新网关凭证交换 → 车辆列表拉取。
- FR-1.3 首次控车前校验 4 位控车密码；密码只以 Keystore 加密形式保存。若官方账号尚未设置控车密码，引导用户到官方 App 设置后再回来校验。
- FR-1.4 Token 提前续期；收到 401/403 时刷新并重试一次；刷新失败回到登录页。
- FR-1.5 退出登录清除本机 Token、控车密码与车辆缓存；电价、单位、小组件配置等偏好保留。
- FR-1.6 支持多辆车列表与切换；第一版以 B01 为主车。

### FR-2 车辆与车况

- FR-2.1 首页展示：车辆名称、在线状态、锁车状态、电量、续航、车内/外温度、里程。
- FR-2.2 卡片展示：空调状态、充电状态（功率/电压/电流/预计剩余）、四轮胎压与胎温、车辆位置。
- FR-2.3 车况数据带采集时间；超过 2 分钟标记「数据可能已过期」，离线时展示最后快照并标注时间。
- FR-2.4 下拉刷新；手动刷新最小间隔 10 秒。
- FR-2.5 前台每 45 秒自动刷新，App 退到后台后停止轮询。
- FR-2.6 位置支持一键调起系统地图/高德/百度；逆地理地址解析为可选功能，默认关闭。

### FR-3 远程控制

- FR-3.1 指令发送前检查：登录态、车辆路由、车辆能力、控车密码。
- FR-3.2 解锁、开后备箱等高风险操作要求生物识别确认（可在设置中关闭，但默认开启）。
- FR-3.3 指令发出后轮询结果：首次等待 1 秒，之后每 500 毫秒，最长 24 秒。
- FR-3.4 结果成功后刷新车况，最多 4 次、间隔 2 秒，确认目标状态后才显示成功。
- FR-3.5 指令未确认时显示「已发送，待确认」，不显示成功；同一车辆同一指令同时只允许一个进行中请求。
- FR-3.6 禁止自动重发控车指令；用户可手动重试。
- FR-3.7 指令执行与结果写入本地操作日志（脱敏）。

第一版指令清单见附录 C，具体 `cmdid` 与参数在 M2 用真车逐条验证后锁定。

### FR-4 数据看板

- FR-4.1 本周概览：行驶里程、平均百公里电耗、充电次数、估算电费。
- FR-4.2 7 日里程折线图，支持点按查看单日数值。
- FR-4.3 近 6 周百公里电耗柱状图，并与官方返回的同车型排行对比（若接口返回）。
- FR-4.4 充电记录：开始/结束 SOC、充入电量、时长、峰值/平均功率、费用估算。
- FR-4.5 费用估算基于用户在设置中填写的电价；默认单一电价，支持峰/谷两档（可选）。
- FR-4.6 电池使用趋势：快充占比、满充（≥90%）次数、充电区间分布；容量类指标标注「估算」。
- FR-4.7 支持按周/月/自定义时间范围查看。
- FR-4.8 支持导出 CSV/JSON 到系统分享面板。
- FR-4.9 无数据或数据不足时展示明确空态，不用 0 冒充。

### FR-5 小组件与磁贴

- FR-5.1 4×2 小组件展示：电量环、续航、锁车状态、更新时间、4 个快捷操作。
- FR-5.2 快捷操作可配置：锁车、空调、后备箱、寻车、充电、哨兵（按能力过滤）。
- FR-5.3 小组件最低 15 分钟刷新一次，App 内操作后立即触发一次刷新。
- FR-5.4 磁贴：锁车/解锁、空调开关；展示待处理与失败状态。
- FR-5.5 磁贴中的解锁等敏感操作拉起 App 完成生物识别，不在磁贴内静默执行。
- FR-5.6 未登录、会话过期、车辆离线分别展示对应状态，不展示过期数据为在线。

### FR-6 设置与安全

- FR-6.1 账户：掩码手机号、当前车辆、退出登录。
- FR-6.2 安全：更新本地保存的控车密码（输入后调用官方校验接口，通过才替换；本 App 不能修改官方账号的密码本身）、生物识别开关、敏感页面防截屏。
- FR-6.3 数据：立即同步、导出、清空本地历史（需二次确认）。
- FR-6.4 车辆：电池容量（用于费用/电量估算）、电价、能力修正。
- FR-6.5 关于：版本、免责声明、开源许可证、隐私说明（数据仅存本机）。

### FR-7 离线与错误

- FR-7.1 无网络时首页读取本地快照，数据页读取历史库。
- FR-7.2 错误分类展示：网络、会话过期、风控、密码错误、指令被拒、指令超时、车辆休眠、限流。
- FR-7.3 所有错误提供可执行动作：重试、重新登录、更新密码、稍后再试。
- FR-7.4 会话过期不丢本地历史；重新登录后继续同步。

---

## 6. 非功能需求

| 类别 | 要求 |
|---|---|
| 平台 | Android 8.0+（minSdk 26），targetSdk 35 |
| 冷启动 | 中端机 < 1.5 秒；首页首帧优先读缓存，< 300 毫秒 |
| 安装包 | < 15 MB（不含 3D/视频资源） |
| 内存 | 常规使用 < 150 MB |
| 电量 | 前台轮询随生命周期暂停；小组件 15 分钟；无常驻前台服务 |
| 网络 | 连接超时 10 秒、读超时 20 秒；GET 可重试，控车 POST 不自动重试 |
| 安全 | Token/密码 Keystore 加密；日志脱敏；敏感页面 FLAG_SECURE；禁止明文网络 |
| 可访问性 | 触控目标 ≥ 48dp；支持系统字体缩放；内容描述完整；对比度符合 WCAG AA |
| 语言 | 简体中文；资源仅保留 zh-CN 以控制包体 |
| 可维护性 | 网络/加密/存储不依赖 UI；核心逻辑有单元测试；协议常量集中管理 |

---

## 7. 信息架构与 UI

### 7.1 导航

底部四个 Tab：**首页 / 控制 / 数据 / 我的**。

- 登录前只有认证流。
- 小组件和磁贴的敏感操作通过深链进入 App 后弹出生物识别/密码确认，再执行待处理指令。

### 7.2 首页

自上而下：

1. 顶栏：车辆名称、在线状态点、设置入口。
2. 大车图：中性车侧影（默认）或用户上传照片；叠加锁车状态、电量、续航。
3. 快捷操作：锁车、空调、充电、后备箱（可配置为 4 个）。
4. 状态卡片两列：座舱温度/预约、充电功率/剩余时间、四轮胎压、位置/距离。
5. 底部：最近更新时间 + 下拉刷新。

### 7.3 控制页

按组分组，滚动展示：

- **车身**：门锁、车窗（通风/半开/全关 + 百分比滑杆）、后备箱、前备箱（若有）。
- **空调**：开关、16–32°C 步进、风量、前挡除霜、快速除味。
- **座椅**：主驾/副驾加热 0–3 档、通风 0–3 档、方向盘加热。
- **充电**：开始/停止、解锁充电枪、健康充电上限、预约充电（若能力支持）。
- **安防**：寻车鸣笛、哨兵开关。

每个控制项展示：当前状态、是否可用、进行中状态、失败原因。

### 7.4 数据页

1. 时间范围切换：本周 / 本月 / 自定义。
2. 概览卡：里程、平均电耗、充电次数、估算费用。
3. 7 日里程折线图。
4. 6 周电耗柱状图 + 同车型排行。
5. 充电记录列表：时间、SOC 区间、电量、时长、功率、费用。
6. 电池使用趋势与估算说明。
7. 导出按钮。

### 7.5 我的

账户、车辆、安全、数据、关于五组；无主题切换（固定深色）。

### 7.6 设计系统（特斯拉参考，不复刻）

| 项 | 规范 |
|---|---|
| 背景 | `#0B0C0E` |
| 卡片 | `#15171A`，边框 `#262A30` |
| 主文字 | `#F5F7FA`；次文字 `#9AA3AF` |
| 激活色 | 电光蓝 `#4C8DFF` |
| 成功/充电 | 绿色 `#3DDC97` |
| 告警/错误 | 琥珀 `#F5A524` / 红 `#FF5A5F` |
| 圆角 | 卡片 20dp，按钮 16dp，小组件 24dp |
| 字体 | 系统无衬线；数字使用等宽数字 |
| 动效 | 状态切换 200–300ms 弹簧；控车成功/失败触感反馈 |
| 图标 | 自绘线性图标，不引用官方或特斯拉图标 |
| 车图 | 默认中性侧影；用户可上传自己的照片；不使用官方渲染图 |

设计原则：

- 一屏只保留一个主任务；首页不超过 4 个高频按钮。
- 状态优先于装饰：所有数字必须带单位和时间。
- 控件可用性必须可见：不支持的能力直接隐藏，而不是点了报错。
- 动效服务于状态变化，不做无意义循环动画。

### 7.7 状态设计

每个数据区域必须定义五种状态：

1. **加载中**：骨架屏，不用全屏转圈。
2. **正常**：数据 + 更新时间。
3. **过期**：数据 + 「可能已过期」标记。
4. **离线**：最后快照 + 离线图标 + 重试。
5. **错误**：错误原因 + 可执行动作。

控车按钮额外状态：可用、进行中（禁用防连击）、待确认、成功、失败。

---

## 8. 技术架构

### 8.1 技术栈

- Kotlin 2.x，JDK 17
- Jetpack Compose + Material 3
- Navigation Compose
- OkHttp 4.x
- kotlinx.serialization
- Room（历史与快照）
- DataStore（偏好设置）
- WorkManager（小组件同步、历史同步）
- Jetpack Glance（4×2 小组件）
- AndroidX Biometric
- 手动依赖注入（AppContainer），不引入 Hilt
- 测试：JUnit、MockWebServer、Room 内存库、Compose UI Test

### 8.2 包结构

```
com.milan.b01
├── app/                    Application、AppContainer、导航、深链
├── core/
│   ├── crypto/             RsaCipher、Md5Signer、HmacSigner、PinCipher、SignKeyDeriver
│   ├── network/            Hosts、SigningStrategy、OkHttpClientFactory、ApiClient、DTO
│   ├── storage/            SecretStore（Keystore）、SettingsStore（DataStore）、MilanDatabase
│   ├── model/              Vehicle、VehicleStatus、Capability、Command、ControlResult、Analytics
│   └── util/               TimeProvider、Formatters、Result、Redactor
├── data/
│   ├── auth/               SmsAuthRepository、GatewayAuthRepository、SessionManager、DeviceIdentity
│   ├── vehicle/            VehicleRepository、RouteResolver、StatusRepository、SignalTable
│   ├── control/            ControlRepository、CommandCatalog、CommandAuthorizer、ResultPoller
│   ├── analytics/          MileageRepository、ChargingSessionReconstructor、AnalyticsAggregator
│   └── settings/           SettingsRepository、ExportRepository
├── ui/
│   ├── theme/              Color、Type、Shape、MilanTheme
│   ├── components/         CarHero、BatteryRing、QuickAction、StatusCard、TrendChart、StateView
│   ├── auth/               PhoneScreen、SmsScreen、PinScreen、AuthViewModel
│   ├── home/               HomeScreen、HomeViewModel
│   ├── control/            ControlScreen、ControlViewModel
│   ├── analytics/          AnalyticsScreen、AnalyticsViewModel
│   └── settings/           SettingsScreen、SecurityScreen、SettingsViewModel
└── system/
    ├── widget/             StatusWidget、WidgetRenderer、WidgetSyncWorker、WidgetActionActivity
    ├── tile/               LockTileService、ClimateTileService、TileActionCoordinator
    └── worker/             AnalyticsSyncWorker、CommandWorker
```

分层规则：

- `ui` 只能依赖 `data` 的仓库接口与 `core/model`。
- `data` 依赖 `core`，不得引用 Compose。
- `core/network` 不知道车辆业务；只负责签名、发送、解析通用响应。
- 所有协议常量（hosts、路径、cmdid、signal id）集中在 `core/network/Protocol.kt` 与 `data/vehicle/SignalTable.kt`，便于接口变更时单点修改。

### 8.3 网络与签名

三类请求链路：

| 链路 | Host | 签名 | 用途 |
|---|---|---|---|
| 旧用户中心 | `appuser.leapmotor.cn` | 参数 MD5 截断 | 短信、登录、旧 Token 续期 |
| 新网关 | `app-gw-global-master.leapmotor.com` | HMAC-SHA256（登录态）/ SHA256（未登录态） | 网关交换、车辆列表、路由、车况、控车 |
| 旧业务网关 | `appgateway.leapmotor.com` | 旧签名 + 网关身份头 | 行程能耗、密码校验 |

实现要点：

- `SigningStrategy` 为 sealed class，`OldMd5Signing`、`NewGatewaySigning`、`HybridSigning` 三种实现。
- 签名拦截器统一追加公共参数（`timespan`、`nonce`、`deviceID`、`deviceId`、`timestamp` 等，按链路区分大小写）。
- 新网关签名密钥由 `accessToken` 尾段与 `signParam.r2/r3` 异或派生，只在内存中保留。
- 控车密码用 AES-128-CBC 加密为 `oppwd`，密钥/IV 由当前 Token 派生。
- 响应统一解析 `code`/`result`/`message`/`data`，兼容数字与字符串。
- 只对幂等 GET 做一次网络重试；控车 POST 绝不自动重发。
- 调试构建可开关 HTTP 日志，默认脱敏；Release 构建无请求体日志。

### 8.4 鉴权与会话

`SessionManager` 持有：

- 旧 Token、旧 refreshToken、过期时间
- 网关 accessToken（JWT）、网关 refreshToken、`signParam`、过期时间
- accountId、掩码手机号

规则：

- 旧 Token 提前 60 秒续期；网关 Token 提前 5 分钟续期。
- 刷新使用 `Mutex` 单飞；同一时刻只有一个刷新请求。
- 401/403 触发一次刷新并重放原请求；刷新失败清空会话并回登录页。
- 后台 Worker 使用会话快照且 `allowCredentialRefresh = false`，不参与 refresh token 轮换，避免与前台请求竞争。
- 会话写入采用版本号/CAS，防止旧响应覆盖新 Token。
- 所有 Token 与密码经 Android Keystore AES-GCM 加密后存入 DataStore；不写 SharedPreferences 明文。

### 8.5 数据层

Room 表：

| 表 | 关键字段 | 用途 |
|---|---|---|
| `vehicles` | vin、carType、name、isOwner、funcConfigJson、lastSelected、updatedAt | 车辆与能力 |
| `status_snapshots` | vin、capturedAt、soc、rangeKm、odometer、gear、temps、tires、charge*、lock*、seats、sentry、rawJson | 车况快照 |
| `command_logs` | vin、command、cmdid、msgId、status、requestedAt、confirmedAt、errorType | 控车审计 |
| `daily_mileage` | vin、day、mileageKm、source | 里程聚合 |
| `energy_daily` | vin、day、energyKwh、avgConsumption、chargeKwh、costEstimate、source | 能耗聚合 |
| `charging_sessions` | vin、startedAt、endedAt、startSoc、endSoc、energyKwh、peakPower、avgPower、cost、method | 充电记录 |
| `audit_logs` | timestamp、category、action、stage、errorType、httpStatus、durationMs | 脱敏操作日志 |

约束与索引：

- `status_snapshots(vin, capturedAt)` 建索引，只保留最近 30 天。
- `daily_mileage` 与 `energy_daily` 以 `(vin, day)` 唯一，重复同步做 upsert。
- 原始 `signalMap` 仅本地保存，用于调试与字段兼容，不导出。
- 保留策略：车况快照保留 30 天；日/周聚合数据保留至用户清空；控车日志保留 90 天或最多 1000 条；审计日志保留 30 天。

DataStore 设置项：电价、电池容量、刷新间隔、小组件快捷操作、生物识别开关、位置解析开关、历史保留天数、最后同步时间。

### 8.6 系统集成

**小组件（Glance）**

- 4×2，深色，电量环 + 续航 + 锁车状态 + 4 个快捷操作 + 更新时间。
- 数据来自 `WidgetSnapshotStore`（DataStore/Room 快照），由 `WidgetSyncWorker` 更新。
- 刷新：WorkManager 周期任务（最小 15 分钟）+ App 内车况/控车后触发一次。
- 敏感操作（解锁、开后备箱）点击后打开 `WidgetActionActivity` 完成生物识别，再执行。
- 未登录/过期/离线分别展示对应空态，不显示旧数据为在线。

**磁贴**

- `LockTileService`：已锁 → 点击解锁时拉起 App 鉴权；未锁 → 点击锁车可直接执行（仍需有效会话）。
- `ClimateTileService`：切换空调；需要密码时拉起鉴权。
- 执行中显示 pending 状态；失败显示错误并在下次刷新恢复。
- 使用短时 Worker 执行网络请求，不在磁贴里持有长连接。

**Worker**

- `WidgetSyncWorker`：轻量拉取车况，更新小组件快照。
- `AnalyticsSyncWorker`：每天 02:00 同步官方里程/能耗数据，重建充电记录。
- `CommandWorker`：磁贴/小组件触发的控车指令，带唯一工作名防重复。

### 8.7 依赖注入与导航

- `AppContainer` 手动创建单例：OkHttpClient、ApiClient、数据库、各 Repository、SessionManager。
- ViewModel 通过 `viewModelFactory { initializer { ... } }` 获取依赖。
- Navigation Compose：`auth` 图 + `main` 图（四个 Tab）；深链 `milan://action/{command}` 用于小组件/磁贴。
- 深链只接受 `CommandCatalog` 白名单内的动作，并校验登录态；未知动作直接拒绝，不弹任何确认框。

---

## 9. 关键流程

### 9.1 M0：登录可行性门禁

这是正式开发前的 go/no-go 阶段，输出一份简短报告。

验证链路：

1. 发送短信验证码（RSA 加密手机号）。
2. 短信登录，携带 `deviceID` 与 `smDeviceId`。
3. 换取新网关凭证。
4. 拉取车辆列表，确认能看到 B01。

`smDeviceId` 策略按顺序尝试：

| 顺序 | 策略 | 通过条件 | 失败后 |
|---|---|---|---|
| 1 | 设备信息生成稳定指纹 | 登录返回 code=0 | 进入策略 2 |
| 2 | 接入数美 SDK（官方渠道/合法配置） | 登录返回 code=0 | 进入策略 3 |
| 3 | 从官方 App 导入一次性会话 Token | 车辆列表可拉取 | 停止，重新评估方案 |

门禁结论：

- **通过**：按本规格进入 M1。
- **仅策略 3 通过**：先做「会话导入 + 只读车况 + 数据看板」，远程控制延后。
- **全部失败**：暂停开发，改为纯本地数据看板或等待接口变化。

M0 只做最小验证，不写正式 UI；spike 代码放在独立目录，不进入正式工程。

### 9.2 登录流程

```
手机号 → RSA 加密 → 发送验证码
      → 输入验证码 + deviceID + smDeviceId → 旧 Token
      → 网关交换 → accessToken + refreshToken + signParam
      → 车辆列表 → 选择车辆 → 获取路由
      → 输入/校验 4 位控车密码 → 首页
```

失败分支：

- 验证码错误/过期：清空验证码输入，提示重试。
- 发送过频：60 秒倒计时。
- 风控/极验：展示对应验证入口（若实现）。
- 密码错误：允许重试，连续失败 5 次后冷却并提示去官方 App 确认。

### 9.3 车况刷新

```
前台可见 → 立即刷新一次 → 每 45 秒刷新
        → 解析 signalMap → 映射 VehicleStatus
        → 写入快照 → UI 更新 → 小组件快照更新（节流）
```

- 手动刷新最小间隔 10 秒。
- 失败按 2s/4s/8s 退避，最多 3 次；仍失败则展示缓存与错误。
- 车辆休眠导致的空数据不覆盖已有快照。
- 解析器对未知信号保留原始值，不因单个字段异常丢弃整包。

### 9.4 控车流程

```
点击控制
  → 能力/会话/路由检查
  → 生物识别（按策略）
  → AES 加密控车密码
  → POST appremotectl → msgID
  → 轮询结果（1s 首等，500ms 间隔，最长 24s）
  → 成功 → 刷新车况最多 4 次（间隔 2s）→ 确认目标状态
  → 未确认 → 「已发送，待确认」
  → 失败 → 展示原因，允许手动重试
```

- 同一车辆同一指令只允许一个进行中请求。
- 不做自动重发，不做后台静默重试。
- 充电开始/停止的特殊判定：开始只接受 `chargeState=1`；停止只接受 `0/2/4/6`；故障 `3`、未知、缺失均不算成功。
- 控车审计记录发送、轮询、确认三个阶段，便于排查。

### 9.5 历史同步与充电记录重建

官方数据：

- 累计里程与能耗明细；
- 近 7 日里程明细；
- 近 6 周百公里电耗与同车型排行。

本地补充：

- 每次车况快照记录 SOC、充电状态、充电功率、时间。
- 检测 `chargeState` 从充电中转为停止，生成一次充电会话：
  - 充入电量：优先对功率积分；缺失时用 `电池容量 × SOC 差` 估算；
  - 峰值/平均功率：来自快照；
  - 费用：`电量 × 电价`；
  - 标记 `method = integrated | soc_delta`，UI 注明估算。
- 夜间 Worker 合并官方日数据与本地会话，按 `(vin, day)` upsert。

时区固定 `Asia/Shanghai`；跨天充电按开始时间归属并在 UI 注明。

### 9.6 Token 刷新

- 前台请求前检查过期时间；临近过期先刷新再发请求。
- 收到 401/403：尝试刷新一次 → 重放一次 → 仍失败则登出。
- 刷新单飞 + CAS 写入。
- 后台 Worker 不刷新；发现过期直接返回「需要打开 App」。
- 刷新失败不清除本地历史，只清会话。

---

## 10. 错误处理与日志

统一错误模型：

| 类型 | 触发 | UI 行为 |
|---|---|---|
| `Network` | 超时、DNS、无连接 | 展示缓存 + 重试 |
| `AuthExpired` | 401/403、旧 Token 过期 | 自动刷新；失败回登录 |
| `RiskControl` | 风控/验证码 | 展示验证入口或提示稍后 |
| `PinInvalid` | 密码校验失败 | 清空输入，允许重试 |
| `CommandRejected` | 车端拒绝/限流 | 展示原因，不自动重发 |
| `CommandTimeout` | 轮询超时 | 「已发送，待确认」 |
| `VehicleAsleep` | 车辆休眠/无响应 | 提示稍后重试 |
| `RateLimited` | 操作频繁 | 冷却倒计时 |

日志规则：

- 只记录：时间、动作、阶段、错误类型、HTTP 状态、耗时。
- 不记录：Token、密码、完整手机号、完整 VIN、坐标、原始请求/响应体。
- 调试构建可临时查看脱敏请求，Release 关闭。
- 用户可在设置中清空审计日志与导出数据。

---

## 11. 测试策略

### 11.1 单元测试

- 签名：MD5 截断、HMAC-SHA256、SHA256、signKey 异或派生（固定输入 → 固定输出）。
- 加密：RSA 输出格式（URL-Safe Base64、去填充）、AES-CBC 固定向量。
- 解析：登录响应、车辆列表、signalMap、控车结果、历史数据（JSON fixtures）。
- 聚合：日/周/月统计、跨时区、缺失数据、去重。
- 充电重建：功率积分、SOC 差回退、异常状态。
- 能力裁剪：不同 `funcConfig` 组合下控制项显隐。
- 会话：过期判断、单飞刷新、401 重试一次、后台禁止刷新。

### 11.2 集成测试

- MockWebServer 覆盖：登录成功/失败、风控、401 → 刷新 → 重放、控车成功/超时/拒绝、轮询、历史接口。
- Room 内存库：upsert、索引、保留策略。
- WorkManager 测试：小组件同步、充电重建触发。

### 11.3 UI 测试

- 首页：加载、正常、过期、离线、错误。
- 控制页：可用/不可用、进行中、待确认、失败。
- 数据页：空态、有数据、范围切换。
- 登录：验证码倒计时、错误提示。
- 深链：小组件/磁贴动作进入鉴权再执行。

### 11.4 真车冒烟清单（M5）

- 短信登录与 Token 续期
- 车辆列表与 B01 能力识别
- 车况刷新、断网缓存、恢复
- 锁车/解锁（含生物识别）
- 车窗通风/半开/全关
- 后备箱开闭
- 空调开关与温度设置
- 座椅加热/通风
- 哨兵开关
- 充电开始/停止/解锁枪
- 小组件刷新与快捷操作
- 两个磁贴动作
- 进程杀死后恢复
- Token 过期后的无感续期

---

## 12. 里程碑

| 阶段 | 交付物 | 参考工作量 |
|---|---|---|
| M0 | 登录可行性 spike + 报告 + go/no-go | 2–3 天 |
| M1 | 工程骨架、登录、车辆列表、车况首页、本地快照 | 1 周 |
| M2 | 远程控制、密码/生物识别、轮询确认、错误态 | 1–1.5 周 |
| M3 | 数据看板、历史同步、充电重建、导出 | 1 周 |
| M4 | 4×2 小组件、两个磁贴、深色设计打磨、性能 | 1 周 |
| M5 | 真车验收、Release 签名、安装包 | 3–5 天 |

工作量按个人业余开发估算，随 M0 结论与真车接口差异调整。

---

## 13. 风险与缓解

| 风险 | 等级 | 缓解 |
|---|---|---|
| 短信登录风控（`smDeviceId`） | 高 | M0 门禁；三种策略依次验证；不通则缩小范围 |
| 接口/签名变更 | 中 | 协议常量集中；错误分类；快速补丁 |
| B01 指令支持不确定 | 中 | 能力裁剪 + 真车逐条验证；不做假设 |
| Token 轮换竞争 | 中 | 单飞刷新、CAS、后台不刷新 |
| 小组件/磁贴后台限制 | 中 | WorkManager + 拉起 App 鉴权；不承诺实时 |
| 充电记录估算误差 | 低 | 功率积分优先，SOC 差回退；UI 标注估算 |
| 版权/商标风险 | 中 | 独立实现；不使用官方素材；不公开分发 |
| 接口限流/车辆休眠 | 中 | 退避、最小刷新间隔、不自动重发 |
| 电量消耗 | 低 | 前台轮询随生命周期暂停；后台仅 15 分钟同步 |

---

## 14. 验收标准

满足以下全部条件视为第一版完成：

1. 用本人 B01 账号可完成短信登录，重启 App 后会话保持。
2. 首页 3 秒内展示缓存，网络正常时 5 秒内刷新到最新车况。
3. 断网时展示最后快照与时间，恢复网络后可继续刷新。
4. 锁车/解锁、车窗、后备箱、空调、座椅加热/通风、哨兵、充电启停中，车辆实际支持的指令均可用。
5. 控车成功必须经过车况二次确认；未确认时显示「待确认」。
6. 数据页展示官方 7 日里程、6 周电耗，以及本地充电记录与费用估算。
7. 小组件与两个磁贴可刷新并可执行快捷操作；敏感操作必须经过鉴权。
8. 全量单元测试通过；关键 UI 状态有测试覆盖。
9. Release 日志不含 Token、密码、手机号、VIN、位置。
10. Release APK 可签名安装，minSdk 26，targetSdk 35。

---

## 15. 未决事项

以下事项不影响规格定稿，但需在对应阶段前确认：

1. **M0 结果**决定登录实现路径与远程控制是否进入第一版。
2. **B01 指令实测清单**：座椅通风/加热、哨兵、车窗百分比、预约充电、健康充电上限是否可用。
3. **电池容量默认值**：优先从接口/车辆配置读取，读取不到时由用户在设置中填写。
4. **数美 SDK 接入方式**：若策略 1 失败，需要确认官方 SDK 的获取与授权方式。
5. **应用图标**：使用自绘的 MILAN 字母标记，不使用零跑或特斯拉标志。
6. **是否分发**：默认仅个人使用、不公开分发；如需分发，另行评估商标与接口授权。

---

## 附录 A：接口清单（来自公开协议文档，M0/M1 验证）

| 用途 | 方法与路径 |
|---|---|
| 发送短信 | `GET appuser.leapmotor.cn/app-user/applogin/compliance/sendmessagecode` |
| 短信登录 | `POST appuser.leapmotor.cn/app-user/applogin/check_login_with_phone` |
| 旧 Token 续期 | `GET appuser.leapmotor.cn/app-user/appuseroperate/getnewtoken` |
| 网关交换 | `POST app-gw-global-master.leapmotor.com/base/base-user/account/v1/login` |
| 网关续期 | `POST app-gw-global-master.leapmotor.com/base/base-user/token/v1/refresh` |
| 密码校验 | `POST appgateway.leapmotor.com/carownerservice/v3/api/appoperate/verifyoperatepwdnew` |
| 车辆列表 | `GET app-gw-global-master.leapmotor.com/app/app-global-service/v1/vehicle/list` |
| 车辆路由 | `GET app-gw-global-master.leapmotor.com/app/app-global-service/v1/vehicle/getCarRoute?vin=` |
| 实时车况 | `POST {appRegion}/app/app-signal-service/signal/info/query` |
| 控车指令 | `POST {appRegion}/app/app-control-service/v3/api/appremotectl` |
| 控车结果 | `GET {appRegion}/app/app-control-service/v3/api/appremotectl/query?msgID=` |
| 里程能耗 | `GET appgateway.leapmotor.com/carownerservice/v3/api/drivingrecord/mileage/energy/detail` |
| 6 周电耗 | `GET appgateway.leapmotor.com/carownerservice/v3/api/drivingrecord/getLastNweeks100kmECAndRank?carvin=` |

注意：

- 旧链路使用 MD5 截断签名；新网关使用 HMAC-SHA256；旧业务网关使用混合签名。
- 控车请求为 `application/x-www-form-urlencoded; charset=utf-8`，字段包含 `cmdid`、`carvin`、`state`、`oppwd`、`timespan`、`nonce`、`deviceID`、`signStr`。
- 具体 RSA 公钥、请求头版本号、设备指纹配置等常量在 M0 通过本人账号验证后锁定，不在本文档中记录。

---

## 附录 B：signalMap 使用字段（初始子集）

以下字段来自公开文档示例，实际映射在 M1 用真车车况验证并补全：

| 信号 ID | 含义 | 用途 |
|---|---|---|
| `1204` | SOC 百分比 | 电量环 |
| `100003` | 高精 SOC | 精确电量 |
| `3257` | CLTC 纯电续航 | 续航 |
| `3260` | 动态纯电续航 | 续航 |
| `1318` | 总里程 | 里程 |
| `1010` | 挡位 | 状态 |
| `1349` | 温度 | 座舱/环境温度 |
| `2646` / `2653` / `2660` / `2667` | 四轮胎压 | 胎压卡 |
| `3724` / `3725` | 经纬度 | 位置 |
| 充电相关信号 | 充电状态/功率/电压/电流/剩余时间 | 充电卡 |
| 门窗/锁/座椅/哨兵信号 | 状态位 | 控制页与首页 |

`SignalTable` 对每个字段定义：ID、类型、单位、缩放、默认值、是否必需。未知 ID 保留原始值，避免接口新增字段时崩溃。

---

## 附录 C：第一版控车指令（初始子集）

| 控制项 | 指令 | 参数（示例） | 备注 |
|---|---|---|---|
| 锁车 | `lock` | `{"value":"lock"}` | 需密码 |
| 解锁 | `unlock` | `{"value":"unlock"}` | 需密码 + 生物识别 |
| 开后备箱 | `trunkOpen` | `{"value":"true"}` | 需密码；长按确认 |
| 关后备箱 | `trunkClose` | `{"value":"false"}` | 需密码 |
| 开前备箱 | `frunkOpen` | `{"value":"100"}` | 按能力显示 |
| 关前备箱 | `frunkClose` | `{"value":"0"}` | 按能力显示 |
| 车窗通风 | `windowVent` | `{"value":"2"}` | 需密码 |
| 车窗半开 | `windowOpen` | `{"value":"5"}` | 需密码 |
| 车窗全关 | `windowClose` | `{"value":"0"}` | 需密码 |
| 开始充电 | `startCharging` | 待实测 | 需密码 |
| 停止充电 | `stopCharging` | `{"value":"finish"}` | 需密码 |
| 解锁充电枪 | `unlockCharger` | 待实测 | 需密码 |
| 空调开关/温度 | 待实测 | 待实测 | 需密码；16–32°C |
| 座椅加热/通风 | 待实测 | 待实测 | 需密码；0–3 档 |
| 方向盘加热 | 待实测 | 待实测 | 按能力显示 |
| 寻车鸣笛 | 待实测 | 待实测 | 需密码 |
| 哨兵开关 | 待实测 | 待实测 | B01 已确认支持，参数待实测 |

所有 `cmdid` 与参数在 M2 真车验证后写入 `CommandCatalog`，本文档不预填未验证值，避免误发指令。表中「待实测」均为需要真车确认的协议参数，不影响规格定稿；未确认项不进入 UI，也不会被发送。
