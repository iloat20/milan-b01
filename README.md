# MILAN · 零跑 B01 个人控车

一个自用的 Android 控车 App：登录 → 车况 → 远程控制 → 能耗摘要 / 后台刷新 / 桌面小组件 / 快捷设置磁贴。协议实现参考开源项目 [leapauto](https://github.com/stephenwang1011/leapauto)，仅用于本人车辆。

版本、APK 指纹与测试结果以 [当前状态](docs/status.md) 为准；该表由 `tools/status.ps1` 生成，不手写。

## 下载

- [MILAN-B01-0.4.73-release.apk](dist/MILAN-B01-0.4.73-release.apk)（release，`arm64-v8a`，minSdk 26 / targetSdk 37）
- 本版事实见 [0.4.73 发布清单](docs/releases/0.4.73.md)。

0.4.73 是遗留项全量修复版：首页镜像读取全部移出主线程（F8）、一轮车况刷新读会话从 4~6 次收到 3 次（F4）、回执轮询只在鉴权失败时重读凭证（F9）、相位读改写按 VIN 上锁（M-04）、边界门禁能抓内联全限定名（M-07）、`EnergyReport`/`DrivingRecordRange` 零消费字段全删、收口后跳过重叠的 0s 全量回拉（F6）、待下发队列换复合索引并迁移 v11（F7）、TTL/陈旧判定改用单调校准墙钟（M-03）、`AuthApi` 门面收敛为端口出口（R-05）。逐项结果与回退记录见 [2026-12-22 遗留项全量修复](docs/review/2026-12-22-遗留项全量修复.md)；上一轮见 [2026-12-22 第一性原理审查](docs/review/2026-12-22-第一性原理审查与升级.md)。

## 现在是什么

登录后的主界面是**单页首页**，没有底部 Tab，也没有独立的全屏数据页：

- 顶部电量 / 续航 / 驻车信息卡，下面是锁止 / 充电 / 空调 / 车身四状态；
- 四个高频动作：锁 / 空调 / 后备箱 / 寻车；
- 五条可展开的全宽行：空调、车门与车窗、充电、车辆状态、位置；同一时间只展开一条；
- 「用车数据」与「我的」收在首页折叠卡里。

单页不是为了极简好看，而是避免首页与 Tab 页各维护一份车况、各写一套控车入口：`MilanShell` 只有一个内容出口。

## 三条边界

- 只出 `arm64-v8a`：数美 so 只有 64 位，32 位 / x86 包只会增大体积，还会让模拟器误判可装。
- `:core` 是纯 Kotlin/JVM，运行期 classpath 不出现 `androidx*` / `android.jar`（`NoAndroidDependencyTest`）。
- 入口只调 UseCase；回执分类、队列终态、事件账本、镜像相位只有一份实现（`ArchitectureBoundaryTest`）。

## 配置（`local.properties`，不进仓库）

- `protocol.appVersion` / `protocol.rsaPublicKey`：注入 `BuildConfig`；缺失时 `:core` 回落到内置官方默认值。
- `map.amapKey`：高德「Web 服务」Key，用于位置卡静态图与逆地理编码；缺失或配额用尽时只显示坐标与“导航到车辆”。
- `release.*`：正式签名参数；`release.storeFile` 相对**仓库根目录**解析。密钥库与口令务必备份——丢失后已装机版本无法覆盖升级。

## 构建与发布

仓库已带 wrapper；依赖走默认 `%USERPROFILE%\.gradle`，仓库内不保留 Gradle 用户目录（脚本按 `$env:GRADLE_USER_HOME` 回退到默认路径）。

- 提交门禁：`pwsh tools/verify.ps1`（ktlint 格式、`:core`/`:app` detekt 死代码、单测、lint、文档契约）。
- CI：GitHub Actions [verify](.github/workflows/verify.yml) 在 push / PR 上跑同一套门禁；push 与手动触发并行跑 `:core:pitest`（PR 跳过），每周一 02:00（北京时间）保留一次定时变异。
- 发布：`pwsh tools/release.ps1 -Version x.y.z`（要求工作区干净、versionCode 单调前进、tag 尚不存在）；`dist/` 里的 APK 与 `.sha256` 随发布**同一 commit** 提交入库，上面的下载链接直接指向它。

## 已知边界

- 没有真机 Perfetto / Macrobenchmark / StrictMode 读数；Robolectric 只验证逻辑、布局与降级路径。
- Glance 在 targetSdk 37 真机、服务端充电历史国内真机仍待复核。
- 控车裁决的并发正确性由 `markFinished` 返回值与单测保证，没有多进程 / 多 Worker 压测。

## 文档

- [当前状态](docs/status.md)（自动生成）
- [计划](docs/plan/)
- [发布清单](docs/releases/)
- [架构与选型](docs/architecture/)
- [审查与修复记录](docs/review/)
- [性能与统计口径](docs/perf-and-stats-spec.md)
