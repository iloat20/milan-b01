# MILAN · 零跑 B01 个人控车

一个自用的 Android 控车 App：登录 → 车况 → 远程控制 → 能耗摘要 / 后台刷新 / 桌面小组件 / 快捷设置磁贴。协议实现参考开源项目 [leapauto](https://github.com/stephenwang1011/leapauto)，仅用于本人车辆。

**版本、versionCode、ABI、APK 指纹以 [`docs/status.md`](docs/status.md) 为准；每次发布的事实清单见 [`docs/releases/`](docs/releases/)。**

## 最新构建

- APK：[MILAN-B01-0.4.67-20261206.apk](dist/MILAN-B01-0.4.67-20261206.apk)
- 版本：`0.4.67` / versionCode `170`，`arm64-v8a`，minSdk 26 / targetSdk 37
- 大小：3,118,419 bytes
- SHA-256：`cab15fea145ca365af225d6178ecd3612e04a5733fc59e2b482472d91adb0ba8`
- 签名：V2，`CN=MILAN`，证书 SHA-256 `744859fee215c1d1f5da16a6cb5d2c840843c9654cd56e2d4dcdd38cecbcb116`

本版把控车乐观状态的信号合并从“整表复制”改成只读 overlay：点击解锁/空调/车窗时不再复制几百个原始信号 key，只在真正遍历 `entries` 时合并一次。300 key 的 JVM 微基准从 3,562 ns/op 降到 18 ns/op（**196.5x**），2,000 key 为 **733.9x**；这只覆盖“信号合并”一条微路径，不代表整 App 端到端 100x。另新增控车相位内核的性质测试与 `SignalOverlay` 只读视图测试。0.4.66 的解锁后小组件同步修复保持不变。

## 现在是什么

登录后的主界面是**单页首页**，没有底部 Tab，也没有独立的全屏数据页：

- 顶部是电量 / 续航 / 驻车信息卡，下面是锁止 / 充电 / 空调 / 车身四状态；
- 四个高频动作：锁 / 空调 / 后备箱 / 寻车；
- 五条可展开的全宽行：空调、车门与车窗、充电、车辆状态、位置；同一时间只展开一条；
- 「用车数据」与「我的」收在首页折叠卡里，不再有第二套同源页面。

这样做的原因不是“极简好看”，而是避免首页卡片和 Tab 页各维护一份车况、各写一套控车入口。`MilanShell` 只有一个内容出口。

## 功能

| 模块 | 说明 |
| --- | --- |
| 登录 | 手机号 + 短信验证码；数美设备指纹（`assets/shumei.dex` + `jniLibs/arm64-v8a/libsmsdk.so`）→ 旧版 token → 网关 token。短信请求带代次，换号后旧码不会把“已发送”写到新号。 |
| 首页车况 | 电量、续航、锁止、充电、空调、车身开合、胎压、位置与数据新鲜度。数据缺失显示 `--`，不拿默认值冒充真实值。 |
| 远程控制 | 上锁/解锁、鸣笛寻车、空调开关与极速降温/升温、后备箱、车窗、充电开始/停止/解锁枪。空调支持 16–32°C、1–7 档、自动/制冷/制热/通风。 |
| 控车反馈 | 首页、小组件、三块磁贴统一用“已排队 / 执行中 / 结果确认中 / 待确认 / 未生效 / 无法确认”。瞬时动作（鸣笛、解锁枪）没有可回读目标状态，只报“已发送，无法确认执行”，不占 10 分钟待确认窗口。 |
| 数据 | 首页「用车数据」只保留综合能耗、近 7 天里程、车辆累计三项；数据来自车端 / 服务端已有字段，不做电价、电池容量、SOC×容量之类的本地估算。 |
| 后台 | `StatusRefreshWorker` 周期刷新车况；`ControlWorker` 执行小组件/磁贴落库的控车指令；本地 Room 保存车况采样、充电会话与待下发指令。 |
| 小组件 | 一个 4×2 Glance 控车小组件：续航、控车/车况时间、状态与后备箱/空调摘要，下方锁 / 空调 / 后备箱 / 寻车四枚动作。点按即落库并下发。 |
| 磁贴 | 车况磁贴、门锁磁贴（未锁时一键上锁；已锁时拉起 App 确认后解锁）、空调磁贴；磁贴展示只读同步镜像，门锁/空调点按走同一控车队列与终态实现。 |

## 技术栈

- JDK 17；`compileSdk 37` / `targetSdk 37` / `minSdk 26`；只打 `arm64-v8a`（数美 so 只有 64 位）。
- Gradle 9.9.3；AGP 9.6.0-alpha04（内置 Kotlin，模块不再应用 `kotlin-android`）；Kotlin 2.5 / KSP；Compose BOM 2026.11.01。
- Room、WorkManager、Glance、OkHttp；单元测试用 Robolectric 4.18，`app/src/test/resources/robolectric.properties` 固定 `sdk=35`（compileSdk 37 暂无对应 android-all）。
- 依赖策略是跟随最新版本（含 alpha/beta/RC）；升级前先跑 `testDebugUnitTest` + `assembleRelease`。预发布依赖带来的 lint 告警要清零，不用 `@Suppress` 堆过去。

## 构建

Windows 下 `GRADLE_USER_HOME` 用反斜杠绝对路径；仓库已带 wrapper：

```powershell
$env:GRADLE_USER_HOME='C:\Users\Administrator\Downloads\work\lp\.gradle-home'
$env:ANDROID_USER_HOME='C:\Users\Administrator\Downloads\work\lp\.android-home'

.\gradlew.bat :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk

.\gradlew.bat :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

Release 使用 `local.properties` 里的 `release.*` 签名配置；缺失时输出 unsigned 包。签名信息查 `.\gradlew.bat :app:signingReport`，校验用 `<sdk>/build-tools/37.0.0/apksigner.bat verify --print-certs --verbose app-release.apk`。

## 验证与发布

```powershell
# 提交门禁：:core 单测 + :app 单测 + lint；不构建 release、不改文档
pwsh tools/verify.ps1

# 发布：一次 Gradle 调用完成 test/lint/assemble，校验 APK、签名、ABI、hash，复制到 dist
# 要求工作区干净、版本号已提交、versionCode 单调前进、tag 尚不存在
pwsh tools/release.ps1 -Version 0.4.67
```

`release.ps1` 会生成 `docs/releases/<version>.md` 并刷新 `docs/status.md` 的自动区；APK 只放 `dist/`。

本轮（2026-12-06）控车信号 overlay 与性质测试的定向验证：`pwsh tools/verify.ps1` → **576 tests / 0 failure / 0 error / 0 skip**（`:core` 89 + `:app` 487），`lintDebug` 0 error / 0 warning；`:app:assembleRelease`、R8、lintVital、V2 签名与 `arm64-v8a` 均通过。构建产物已复制到 `dist/MILAN-B01-0.4.67-20261206.apk`，并由 `tools/status.ps1` 校验版本、签名、ABI 与测试结果。基准可复现：`pwsh tools/bench-overlay.ps1 -Keys 300 -Iterations 500000`。

## 配置（`local.properties`，不进仓库）

```properties
sdk.dir=C:/tools/android-sdk
protocol.appVersion=4.6.1
protocol.rsaPublicKey=MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQ...
# 高德开放平台「Web 服务」Key：首页位置卡的静态图 + 逆地理编码
map.amapKey=********
# 正式签名
release.storeFile=keystore/milan-release.jks
release.storePassword=******
release.keyAlias=milan
release.keyPassword=******
```

`release.storeFile` 相对路径按**仓库根目录**解析，不是模块目录。密钥库、口令都不要提交；`local.properties` 已在 `.gitignore`。

> 务必备份 `keystore/milan-release.jks` 和口令。证书 SHA-256 指纹 `74:48:59:FE:…:BC:B1:16`（别名 `milan`，有效期至 2126 年）。密钥丢失后已装机的版本无法覆盖升级，只能卸载重装并丢失本地数据。

`protocol.*` 由 Gradle 注入为 `BuildConfig.PROTOCOL_APP_VERSION` / `PROTOCOL_RSA_PUBLIC_KEY`；缺失时 :core 回落到内置官方默认值。`map.amapKey` 注入为 `BuildConfig.AMAP_WEB_KEY`，必须是「Web 服务」类型；缺失或配额用尽时位置卡只显示坐标与“导航到车辆”，不影响车况与控车。

## 架构边界

```
:core        纯 Kotlin/JVM：协议常量与请求加密、能耗解析、充电周期、窗口聚合
:app         Android：网络、Room/DataStore、Compose、Worker/小组件/磁贴
:benchmark   Macrobenchmark + baseline profile 生成器
```

三条硬边界由测试守住：

- `:core` 运行期 classpath 不出现 `androidx*` / `com.android*` / `android.jar` / `robolectric`，源码不 import `android.` / `androidx.`（`NoAndroidDependencyTest`）。
- `domain` 不 import `widget` / `work` / `ui` / `app`；`data` 不 import `domain`；端口实现只在 `app/di` 组合根接起来（`ArchitectureBoundaryTest`）。
- 入口只调 UseCase：`RefreshVehicleStatusUseCase`、`ExecuteControlCommandUseCase`、`ReplayPendingCommandsUseCase`、`ControlCompletionUseCase`；回执分类、队列终态、事件账本、镜像相位只有一份实现，首页 inline 与 Worker 共用。

## 控车队列

每条后台指令先落一张 `pending_control` 表（Room），再入队 WorkManager：

```
PENDING → RUNNING → SUCCEEDED / EXECUTED / FAILED / UNCERTAIN
              ↘ SENT_UNCONFIRMED / UNVERIFIED / EXPIRED / CANCELLED
```

四条安全约束：

1. **入队即落库**：小组件/磁贴的回调返回后进程随时可能被回收，磁盘行是唯一能跨进程补发的证据。
2. **只有 PENDING 能被 claim**：`markRunning` 是 `WHERE status='PENDING'` 的原子 UPDATE；首页 inline 路径 claim 后崩溃会停在 RUNNING，正好不会被重放成第二次控车。
3. **RUNNING 不等于成功**：取消/进程被杀/HTTP 结果未知一律进 `UNCERTAIN`，由下一份新鲜遥测裁决；没有证据就不说成功。
4. **会话栅栏**：入队时把 `pendingId → sessionEpoch` 写入旁路账本；Worker、Replay、裁决在写事件/镜像前都核对账号、VIN 与代次，旧回执只结旧队列，不污染新会话。

## 目录

```
core/src/main/kotlin/com/milan/b01/   protocol/ data/（纯 JVM）
app/src/main/java/com/milan/b01/
  app/di/       AppUseCases（手写组合根，不引入 Hilt）
  domain/       UseCase + 端口；控车状态机与终态实现
  data/         Session/Vehicle/StatusMirror/ControlQueue/History（Room）
  protocol/     AuthApi、HttpTransport、MilanHttp、ProtocolKeys
  security/     数美、Keystore、设备校验
  ui/           theme / icons / components / login / home / control / data / profile
  work/         StatusRefreshWorker、ControlWorker、ControlWork
  widget/       ControlWidget（Glance）、SurfaceRefresher
  tile/         StatusTileService、LockTileService、AcTileService
benchmark/      StartupBenchmark、BaselineProfileGenerator
docs/           status / releases / review / architecture / INDEX
tools/          verify.ps1、release.ps1、status.ps1
```

## 文档

- [文档索引](docs/INDEX.md)
- [当前状态](docs/status.md)
- [发布清单](docs/releases/)
- [架构说明](docs/architecture/)
- [审查与修复记录](docs/review/)
- [2026-12-05 重打磨记录](docs/review/2026-12-05-重打磨-控车链路与测试隔离.md)
- [0.4.65 之前的完整 README（含版本演进长文）](docs/archive/README-0.4.65-full.md)

## 已知边界

- 没有真机 Perfetto / Macrobenchmark / StrictMode 读数；Robolectric 只能验证逻辑、布局与降级路径，不能替代真机 GPU / 启动耗时。
- Glance 在 targetSdk 37 真机、服务端充电历史国内真机仍待复核；小组件与磁贴点击后的首页翻转、通知与退出登录清通知栏均未真机验证。
- 控车裁决的并发正确性目前由 `markFinished` 返回值 + 单元测试保证，没有多进程/多 Worker 压测；真机弱网下的时序仍需日志观察。
- `docs/status.md` 的自动区是发布时快照；本次提交包含 552 tests 与 `dist/` 工作区 APK，但未走 `release.ps1`、未 bump 版本，发版事实仍以 review 记录和实际构建为准。

