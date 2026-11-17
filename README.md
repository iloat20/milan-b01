# MILAN · 零跑 B01 个人控车

一个自用的 Android 控车 App：登录 → 车况 → 远程控制 → 能耗数据 / 后台刷新 / 桌面小组件 / 快捷设置磁贴。
协议实现参考开源项目 [leapauto](https://github.com/stephenwang1011/leapauto)，仅用于本人车辆。

## 功能

| 模块 | 说明 |
| --- | --- |
| 登录 | 手机号 + 短信验证码；数美设备指纹（`assets/shumei.dex` + `jniLibs/arm64-v8a/libsmsdk.so`）→ 旧版 token → 网关 token |
| 首页车况 | SOC 弧形环、续航、门锁、档位、总里程、车内温度、车速、四轮胎压、位置；30s 自动刷新（可配 15/30/60/120s），下拉刷新 |
| 远程控制 | 上锁/解锁、鸣笛寻车、空调开关与极速降温升温、后备箱开关、车窗、充电开始/停止/解锁枪；后备箱用 `bbcmBackDoorStatus` 遥测确认 |
| 数据 | 平均电耗、累计能耗、趋势柱图、构成占比、本地充电记录与费用估算、电量曲线、7/30 天切换、CSV 导出、原始字段折叠 |
| 我的 | 账户与车辆、电池容量/电价、刷新与后台、数据保留、立即同步、清空缓存、退出登录 |
| 后台 | `StatusRefreshWorker`（WorkManager 周期任务，可开关与设间隔）+ 本地采样 Room 数据库（保留 30/60/90 天） |
| 小组件 | 4×2 / 2×2 车况组件（自适应）+ 4×2 快捷控制组件（锁 / 后备箱 / 空调） |
| 磁贴 | 电量磁贴、门锁磁贴（点按直接切换）、空调磁贴 |

## 环境

- JDK 17、Android SDK（compileSdk 35、build-tools 35）、Gradle 8.9（仓库已带 wrapper）
- 设备需支持 `arm64-v8a`（数美 so 只有 64 位）与 Android 8.0+（minSdk 26）

## 配置（`local.properties`，不进仓库）

```properties
sdk.dir=C:/tools/android-sdk
protocol.appVersion=4.6.1
protocol.rsaPublicKey=MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQ...
# 可选：正式签名
release.storeFile=../milan-release.jks
release.storePassword=******
release.keyAlias=milan
release.keyPassword=******
```

`protocol.*` 由 Gradle 注入为 `BuildConfig.PROTOCOL_APP_VERSION` / `PROTOCOL_RSA_PUBLIC_KEY`；缺失时代码回落到已内置的默认值。

## 构建

Windows 下请注意 `GRADLE_USER_HOME` 要用反斜杠绝对路径（沙箱环境里默认的 `~/.gradle` 可能不可写）：

```powershell
$env:GRADLE_USER_HOME='C:\Users\Administrator\Downloads\work\lp\.gradle-home'
$env:ANDROID_USER_HOME='C:\Users\Administrator\Downloads\work\lp\.android-home'
.\gradlew.bat :app:assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`。正式包 `:app:assembleRelease`（需配置签名，否则输出 unsigned）。

## 目录

```
app/src/main/java/com/milan/b01/
  app/        MainActivity、MilanRoot（登录态分流）、MilanShell（首页/数据/我的）、MilanApplication
  protocol/   ProtocolConfig、Crypto、AuthApi、AuthModels、ControlCommand、HttpTransport
  security/   ShumeiSecurityManager、DeviceSecurity（dex 校验、ELF ABI 校验、回调桥）
  data/       SessionRepository、VehicleRepository、VehicleStatus、SignalTable、
              StatusCache/StatusMirror、SettingsRepository、HistoryRepository（Room）、
              ChargeHistory、EnergyReport、HistoryExporter
  ui/         login、home、data、profile、theme
  work/       StatusRefreshWorker、ControlWorker
  widget/     StatusWidget、ControlWidget
  tile/       StatusTileService、LockTileService、AcTileService
```

## 已知限制

- 极验（Geetest）人机校验尚未接入：触发风控时会提示"需要人机校验"，需补 WebView 方案。
- `shumei.dex` / `libsmsdk.so` 为第三方 SDK 二进制，请勿公开分发。
- 小组件、磁贴、Doze 后台刷新的实际表现需真机验证。
