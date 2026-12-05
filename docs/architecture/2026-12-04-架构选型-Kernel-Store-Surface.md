# 架构选型：2026 年“最先进”是哪一层，MILAN 该换什么

日期：2026-12-04
范围：`:app`、`:core`（`:benchmark`、`:spike-appstate` 是工具链，不在结论里）

## 结论

**没有一套“世界上最先进的架构”可以整体换上。** 2026 年的代际差不在 MVC / MVP / MVVM / MVI 这些名字上，Google 自己也不指定这些，只给“分层 + 单向数据流”。真正的先进性是五个可验证属性；本项目前两个已经具备，后三个还差一半：

| 层级 | 属性 | 本项目 |
|---|---|---|
| L1 | 分层 + 依赖方向可检查 | 已有，且 `:core` 是纯 JVM |
| L2 | 单向数据流 + 每屏单一 UiState | 已有（`HomeUiState` + `StateFlow`） |
| L3 | **跨 surface 的单一状态所有权** | **半成品**：状态仍在 SharedPreferences 层，靠广播传播 |
| L4 | **纯内核状态机 + 显式效果** | **半成品**：裁决是纯函数，相位迁移仍在持久化层 |
| L5 | 架构约束可执行 + 依赖图编译期校验 | 半成品：原有 5 条架构测试（本轮加到 12 条）；DI 是手写 locator |

所以答案不是“换骨架”，而是**补齐 L3 / L4，顺手把 L5 的门禁加厚**。目标形态叫 **Kernel / Store / Surface（KSS）**：

```text
ui / widget / tile          Surface：只读投影 + 发事件，不写状态、不判断业务
        │ snapshot() / send(event)
        ▼
app/di                      Composition Root：装配、生命周期、跨进程广播
        │
        ▼
data/ControlStateStore      唯一写者：StateFlow<SurfaceState> + 持久化端口
        │ reduce(state, event)
        ▼
core/ControlPhaseMachine    纯函数：Transition(state, effects)，无 Android
```

一句话：**把“靠人记得 publish / refresh”改成“状态提交即传播”，把“口头架构”改成“测试锁住的架构”。**

## 一、2026 年真实的前沿，以及采纳判断

| 技术 | 核心主张 | 成熟度 | 对本项目 | 结论 |
|---|---|---|---|---|
| Google 官方架构建议（2026-11 更新） | 分层、UDF、单一事实来源、`uiState` 单属性、`stateIn(WhileSubscribed(5000))`、ViewModel 只在屏幕级、不要 `AndroidViewModel`、不要一次性事件 | 稳定 | 已经在这么做 | **保持** |
| Jetpack AppState：`Transform` + `StateStore` | 非 UI 层用无 UI 的 `@Composable` 做响应式派生；带 key 的可观察容器跨 Activity / Service / widget 共享状态，可持久化 | **alpha03** | 正好命中“多 surface 共享控车状态” | **只借理念，不进生产** |
| Navigation 3 | 回退栈就是开发者持有的 `SnapshotStateList`；1.2 起类型安全深链 | 1.2，可用 | 单 Activity、4 个主屏、层级浅 | **观察，不换** |
| Slack Circuit | Presenter（`@Composable fun present(): State`）+ 纯 Ui；事件 sink；`CircuitInject` + Anvil/Dagger codegen | 生产级，KMP | 架构理念对，但为多团队/多模块设计 | **借 Presenter 形状，不引依赖** |
| Airbnb Mavericks | `MavericksState` + `setState { copy(...) }`，Airbnb 100% 新屏 | 生产级 | View 时代 MVI，Compose 是补丁 | **不选** |
| Metro | 纯 Kotlin 编译器插件（FIR+IR）的编译期 DI，无 KSP/KAPT 额外轮次，支持 KMP | 新，但活跃 | 可替代手写 locator，收益是编译期校验 | **P3 再评估** |
| KMP ViewModel | `lifecycle-viewmodel` 2.8 起支持 KMP，2.11 起 `-compose` 全目标 | 稳定 | 没有第二端 | **不启动** |

只有 AppState 是“新东西”，其余是既有理念的工程化。AppState 的 `StateStore` 描述的能力，恰好就是本项目 `StatusMirror` + `SurfaceEvent` + `SurfaceRepaintCoordinator` 手写的那一层——这说明方向是对的，也说明现在没必要为一个 alpha API 重写。

## 二、现状：哪些已经对了

先确认“不用换”的部分，避免为了架构而架构：

- **边界干净**：`domain` 没有 `android.*`，`ui` 不 import `work`，`widget` / `tile` 只调 `StatusMirror.peek()`，不碰 store 实现。
- **写入口收敛**：`StatusMirror` 的写方法只从 `data/StatusCache`、`data/*Store` 和 `app/di` 适配器进入；协议下发只在 `ExecuteControlCommandUseCase` 与 `ControlWorker`。
- **已经有 UDF**：`HomeUiState` + `MutableStateFlow`；`ControlOutcome` / `ControlDecision` 是 sealed；`SurfaceEvent` 是类型化事件；`ControlAdjudication` 是纯函数，规则可枚举测试。
- **已经有单一投影**：4×2 小组件一次 `StatusMirror.peek()` 拿到 status + pending/queued/uncertain/verification，不再分四次读。

这套东西放到大多数中小型 Android 项目里都算上游。问题不在“架构名字不够新”，在下面三个结构缺口。

## 三、三个真实缺口

### 缺口 A：状态所有权还在 prefs 层，不在 Store 层

`ControlPhaseStore` 一个文件 389 行、10 处 `StatusMirrorKeys.prefs(context)`，每次写都是“读 prefs → 改 → 写回”。跨 surface 的一致性靠 `SurfaceEvent` 广播 + 防抖重画，**进程内没有一个可观察的单一源**。

这意味着：只要某个新入口忘了 `publish`，桌面就会停在上一个相位。0.4.51–0.53 修的“点解锁不变绿 / 执行中不切终态 / 解锁后小组件不更新”，症状是三个，根因是同一个：**正确性依赖调用方的记性**。

### 缺口 B：相位状态机与持久化耦合

`ControlAdjudication` 证明了这个团队有能力写纯状态机；但 `QUEUED → RUNNING → SUCCEEDED / UNCERTAIN / FAILED / EXPIRED` 的迁移规则写在 store 的写方法里，测试只能通过 prefs 断言结果，不能表驱动穷举“任意 (phase, event) 组合”。

结果是：非法迁移（例如 `EXPIRED` 之后又被 `begin` 拉回 `RUNNING`）只能靠人读代码发现，不能靠编译或测试证明不存在。

### 缺口 C：依赖图与架构约束靠约定

`AppUseCases` 是 209 行手写 locator。漏一个工厂、传错一个实现，只有运行时才炸；`ArchitectureRulesTest` 原来只有 5 条，新增的不变量（单写者、桌面只读、协议下发入口）没有门禁。

## 四、目标架构：Kernel / Store / Surface

| 层 | 位置 | 职责 | 禁止 |
|---|---|---|---|
| Kernel | `:core` | `VehicleSnapshot`、`ControlPhase`、`ControlEvent`、`reduce()` → `Transition(state, effects)` | Android、协程调度、IO |
| Store | `app/data` | 唯一写者；`StateFlow<SurfaceState>`；持久化端口（现在 prefs，未来可换 DataStore / AppState）；提交后发事件 | 业务分支（迁移逻辑调 Kernel） |
| Surface | `ui` / `widget` / `tile` | `snapshot()` 渲染 + `send(event)` | 写状态、拼协议、起 Worker |
| Composition Root | `app` / `app/di` | 装配、生命周期、跨进程广播 | 业务规则 |

依赖只能向下。跨进程仍然需要广播（`APPWIDGET_UPDATE`），但广播从“状态传播机制”降级为“唤醒信号”：状态本身由 Store 持久化，谁被唤醒都读同一份。

## 五、迁移路线

| 阶段 | 内容 | 估算 | 验收 | 回滚 |
|---|---|---|---|---|
| **P0（本轮已完成）** | 决策文档 + 7 条新门禁，锁住目标边界 | 已完成 | `ArchitectureRulesTest` 5 → 12 条，全绿 | 纯测试，无行为 |
| **P1（已完成）** | 抽 `ControlPhaseMachine`：纯 reducer + `Transition`；`ControlPhaseStore` 退化为 load → reduce → save；表驱动覆盖所有 (phase, event) | 已完成 | 563 → 583 用例全绿；`ControlPhaseStore` 389 → 248 行 | 单 commit revert，行为等价 |
| **P2（已完成）** | `ControlStateStore` 成为进程内唯一写者；`StatusMirror` 降为持久化适配器 + 同步快照缓存；删除手动 `publish`（跨进程广播保留） | 已完成 | 590 用例全绿；6 处手写相位 publish 删除；首页新增 `StateFlow` 相位订阅 | 见 P2 文档回滚清单 |
| **P3（可选）** | 依赖图构造注入 + 一条“图完整性”测试；Metro 只在需要 KMP 时再上 | 1 天 | 删除 locator 里的手写工厂后仍全绿 | 独立 commit |
| **P4（观察）** | AppState beta、Navigation 3、KMP | 不排期 | — | — |

每一步的硬门禁相同：单测全绿、`:app:assembleRelease` 通过、APK 增量 ≤ 20 KB、真机 S1–S10 无回归。

### P1 落地记录（2026-12-04）

- `core/src/main/kotlin/com/milan/b01/control/ControlPhaseMachine.kt`：纯 reducer。状态 = 已排队 / 执行中 / 待裁决 / 结果文案，外加 effect 与“已发出待确认”的写指令；不读时钟、不碰 Context。
- `app/src/main/java/com/milan/b01/data/ControlPhasePersistence.kt`：一次 `prefs.all` 读成 `ControlPhaseFacts`，只写新旧差异，仍是一次 `edit {}`。
- `app/src/main/java/com/milan/b01/data/ControlPhaseStore.kt`：389 → 248 行，只剩 VIN 解析、旧 key 迁移、喂内核、清缓存。
- `core/src/test/kotlin/com/milan/b01/control/ControlPhaseMachineTest.kt`：20 条迁移矩阵用例，覆盖迟到 id、另一条 WAITING、effect 归属、失败撤回等边角。
- 全量单测 **583 通过 / 0 失败**（app 484 + core 99）。
- 回归包 `dist/MILAN-B01-0.4.54-p1-kernel.apk`（3,111,879 B，+6,212 B），签名与 0.4.54 一致，版本号未 bump。
- 未验证：真机行为（本机无 adb 设备），P1 的等价性目前由 583 条用例与 release 构建保证。
- 逐条行为对照与回滚说明：[`docs/review/2026-12-04-P1-控车纯内核.md`](../review/2026-12-04-P1-控车纯内核.md)。

### P2 落地记录（2026-12-04）

- `app/src/main/java/com/milan/b01/data/ControlStateStore.kt`：进程级唯一提交点。`state: StateFlow<StatusSnapshot?>` + `commits: SharedFlow<Commit(cause, snapshot)>`；`commit()` 失效缓存 → 一次 `prefs.all` 重算 → 更新状态流 → 发提交事件。
- 所有 store 写路径改为 commit：`StatusSnapshotStore`（write/writeError/clear）、`ControlPhaseStore.apply`（cause 由事件类型映射）、`ControlVerificationStore`（5 处）、`StatusMirror.clearTransient`。
- `AppUseCases.surfaceNotifier` 订阅 `commits` 并转成 `SurfaceEvent.Refresh("commit:<cause>")`；`MilanApplication` 启动即 `startSurfacePipeline()`，后台 Worker 写完也有收集者。
- 删除 `SurfaceEvent.ControlState` 与 6 处手写相位 publish；保留 `Telemetry`/`Refresh`/`Reset` 作为镜像外信号。
- 首页：`HomeMirror.state` 直接暴露 `ControlStateStore.state`；`HomeViewModel` 订阅后用 `HomeSurfacePhase.kt` 只合并控车相位字段，不覆盖 SOC/续航/位置。
- 全量 **590 通过 / 0 失败**（app 491 + core 99）；`HomeViewModel` 467 行，低于 469 行门禁基线。
- 回归包 `dist/MILAN-B01-0.4.55-p2-store.apk`（3,110,071 B，versionCode 158），签名与 0.4.54 一致。
- 详细对照与风险：[`docs/review/2026-12-04-P2-状态唯一提交点.md`](../review/2026-12-04-P2-状态唯一提交点.md)。

### P0 能力门禁 + P1 产品通知（0.4.56，2026-12-04）

- P0：新增 `VehicleCapabilities`/`Vehicle`/`ControlCatalog`；首页遮阳帘、电池预热按云端能力/权限 + 信号双重判断，`executeInline()` 在 preflight 前硬拒绝“车辆不支持/账号未授权”。能力未知时回退信号，不按车型名硬编码。
- P1：新增 `VehicleAlertRules`/`VehicleAlertStore`/`VehicleAlertSink`/`VehicleAlertNotifier`；充电开始/完成/故障、锁车后未关、低电量三类本地提醒，带总开关、分项开关、阈值与 Android 13 权限。
- 全量 **604 通过 / 0 失败**（app 505 + core 99）；`:app:assembleRelease` 与 `lintVitalRelease` 通过。
- 回归包 `dist/MILAN-B01-0.4.56-p0-p1.apk`（3,130,371 B，versionCode 159），签名与 0.4.55 一致。
- 详细改动、边界与验收：[`docs/review/2026-12-04-P0-P1-能力门禁与产品通知.md`](../review/2026-12-04-P0-P1-能力门禁与产品通知.md)。

### 全项目体检（0.4.57，2026-12-04）

- 修正 `VehicleCapabilities` 的 known/匹配口径：能力侧统一 `abilities + funcConfig`、权限侧统一 `rights + moduleRights`，避免“已知但没有”把按钮误判成不支持。
- 把能力词元归一化移到构造时、`ControlCommands.byLabel` 改为 Map，删掉首页重组路径上的每帧分配与线性扫描。
- 退出登录补 `VehicleAlertSink.clear()`（去重边沿 + 通知栏），通知删 `onlyAlertOnce` 与 launcher 前景小图标，删掉只写不读的 `AlertMemory.lastSoc`；`ControlCompletionUseCase.finish()` 的死参数全部收掉。
- 全量 **606 通过 / 0 失败**（app 507 + core 99）；`:app:assembleRelease` 与 `lintVitalRelease` 通过；`tools/status.ps1` 的 v2 校验改 `--verbose` 后实测可用。
- 回归包 `dist/MILAN-B01-0.4.57-audit.apk`（3,131,427 B，versionCode 160），签名与 0.4.56 一致。
- 已修 / 待审完整清单：[`docs/review/2026-12-04-全项目体检.md`](../review/2026-12-04-全项目体检.md)。

### 死设置清理 + 系统入口门禁 + 首页乐观合并（0.4.58，2026-12-04）

- 删除 `electricityPrice` / `batteryKwh` 两个只存不用的设置及 `NumberDialog`，设置页只保留刷新、后台、通知与保留天数。
- 新增 `VehicleCapabilityStore`：登录与车况刷新解析车辆列表后缓存能力/权限；`enqueue()`、`runQueued()` 与 `ControlWorker` 执行历史 `PENDING` 行前都用 `ControlCatalog.blockReason()` 硬拒绝“已知不支持”的指令，缓存未知时按未知放行。
- `StatusSnapshot` 携带 `controlEffect` / `controlEffectAtMs`，`VehicleStatus` 增加本机 `receivedAtMs`；`HomeSurfacePhase` 在 effect 新于当前帧时合并，桌面/磁贴点解锁不再等下一轮轮询。
- 新增 `ControlEffects` 合并字段映射；`StatusOptimism` 只保留信号补丁，`StatusSnapshotStore` 删除重复 `when`。
- 全量 **608 通过 / 0 失败**（app 509 + core 99）；`:app:lintDebug` 0 error / 0 warning；release 构建通过。
- 回归包 `dist/MILAN-B01-0.4.58-optimistic.apk`（3,130,051 B，versionCode 161），签名与 0.4.57 一致。
- 边界：无 adb 设备，桌面/磁贴/首页的 effect 合并未真机验证；`ControlWorker` 直接执行历史 `PENDING` 行仍未加能力门禁。

## 六、明确不采纳

- **整体换 Circuit**：框架本身很好，但它假设多团队、多模块、Dagger + Anvil + KSP codegen。本项目 4 个主屏、25k 行，引入后代码量净增，收益只是“约束更强”——而约束可以用测试拿到。
- **Mavericks**：View 时代的 MVI，Compose 支持是后补；Airbnb 自己也在往 Compose 原生迁。
- **Hilt**：KSP + 运行时图，和现有 locator 的差距主要在编译期校验；真要做，直接上 Metro，不必先经 Hilt。
- **把 AppState alpha03 放进生产**：`:spike-appstate` 实测，冷启动 `syncToDataStore` 完成前读到的是默认值（不是磁盘快照）。小组件首帧会闪空，必须自己做 warm cache——而 `StatusMirror` 已经是 warm cache，现在换等于用 alpha 换掉一个已经验证过的实现。
- **Navigation 3**：回退栈即状态确实更好，但本项目单 Activity、层级浅，迁移成本大于收益。
- **全量 KMP / 拆 20 个模块**：没有第二端，25k 行也撑不起模块化编译收益。

## 七、证据

- `:spike-appstate`（已有，非本轮新增）：
  - 进程死亡后新实例能从同一个文件恢复快照：通过；
  - 冷启动、`sync` 未完成时读到默认值：**已复现**，是小组件首帧的风险；
  - 只有 store 引用的普通对象可在后台线程同步读：通过，实测 < 5 ms；
  - Glance `provideContent` 内部能否读：**未验证**（本机无 adb 设备）。
- 本轮：`ArchitectureRulesTest` 新增 7 条（ui 不依赖调度、domain 不依赖 UI/调度框架、桌面只读、镜像单写入口、prefs 只在 data、UI/桌面不直接下发、core 纯 JVM），12 条全绿；全量单测 563 通过 / 0 失败（app 484 + core 79）。
- 参考：
  - Google 架构建议：https://developer.android.google.cn/topic/architecture/recommendations
  - Transform：http://www.shturl.cc/ba4b3f89a93dee993ecc319380cf233f
  - SavedStateContainer：http://www.shturl.cc/563f86a616be3f8b04786a831345933f
  - Circuit：https://slackhq.github.io/circuit/
  - Mavericks：https://mavericks.airbnb.tech/
  - Metro：https://zacsweers.github.io/metro/latest/
  - Navigation 3：https://developer.android.com/guide/navigation/navigation-3/basics
  - KMP ViewModel：https://developer.android.google.cn/kotlin/multiplatform/viewmodel
