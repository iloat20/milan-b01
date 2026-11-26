# 性能与统计基线规格

版本：2026-11-25（v2.6，0.3.74 把遗留重试行收口改为按 VIN + 会话代次处理，Replay 在做任何镜像副作用前复核账本/当前会话/selectedVin；0.3.73 补首页刷新按钮可访问性、未登录冷启动不排周期刷新、周期刷新网络约束与旧规格首次 UPDATE；0.3.72 周期 Work 启动改 KEEP、补发维护查询短路与清表节流、删除无消费方结果字段；0.3.71 把首页首帧 seed 的 Snapshot 读取移到 IO，并让 verify 自动生成状态表；0.3.70 给控车队列行增加会话代次账本，Worker/Replay/裁决拒绝旧会话行；0.3.69 增加会话代次栅栏、瞬态动作裁决与数据页恢复时钟；0.3.68 拆除数据页无消费方的 Settings 读取与首页轮询假刷新态）
适用范围：`app/`（MILAN 零跑 B01 控车）
定位：本文是「更深版本」的验收契约——**更少的代码路径 + 每个结论可被外部复核**，不追求更多图表或更多功能。

---

## 一、原则

1. **先建秤，再改代码。** 任何「变快了 / 算准了」的结论，必须能在同一设备、同一 fixture、同一 build type 下被重复测出来。
2. **深度优先于广度。** 新增一个指标前，先证明它不能被已有的指标推导出来；删掉一个分支前，先量它的命中率。
3. **读时成本可算。** 数据页每次刷新读取的行数/字节数是一个可计算的数，不是「感觉还行」。
4. **统计只报可自证的数字。** 每个数字必须能回答：口径是什么、最小样本量是多少、误差多大。

---

## 二、SLI 与预算表

测法见第四节。首次全部「待测」，测完回填并作为回归基线。

| # | SLI | 定义 | 预算（P90，中端真机） | 当前 |
|---|---|---|---|---|
| S1 | 冷启动到首帧 | `StartupTimingMetric` 的 `timeToInitialDisplay` | ≤ 900 ms | 待测 |
| S2 | 冷启动到可用 | `timeToFullDisplay`（首页车况卡可交互） | ≤ 1600 ms | 待测 |
| S3 | 数据页首屏可用 | 打开数据页 → 首屏大数字出现且可滚动 | ≤ 400 ms | 待测 |
| S4 | 数据页单次刷新 DB 行数 | 刷新时从 `status_samples` 物化的行数 | 1 次 `status_samples` 查询 + 1 次 `events` 查询 | 2 次查询 |
| S5 | 帧 deadline miss 率 | 滚动数据页时 `frameOverrunMs > 0` 的帧占比 | ≤ 2% | 待测 |
| S6 | P99 帧耗时 | `FrameTimingMetric` P99 | ≤ 16.6 ms（60Hz）/ 11.1 ms（120Hz） | 待测 |
| S7 | 数据页驻留 PSS 增量 | 停留 60 s 后 `dumpsys meminfo` 差值 | ≤ 30 MB | 待测 |
| S8 | 后台每日唤醒 | `batterystats` 中本包 wakeup 次数 | ≤ 100 次/天 | 待测 |
| S9 | DB 日增字节 | `PRAGMA page_count * page_size` 日增量 | ≤ 120 KB/天 | 待测 |
| S10 | release APK 体积 | `assembleRelease` 产物 | 不增长（较上一基线 ±2%） | 待测 |

---

## 三、统计口径表

所有数字必须落在这张表的定义内；表外的派生数字视为「未定义口径」，不得展示。

| 指标 | 定义与公式 | 最小样本/门槛 | 误差带 | 数据源 |
|---|---|---|---|---|
| 充电会话（本地） | 连续 charging 采样切分，只展示 `startSoc/endSoc` 与起止时间；**不折算电量** | SOC 增量 ≥ 0.5% | SOC 1% 粒度 | 本地采样 |
| 充电电量 | 服务端 `chargeInEnergy`，即充电枪输出电量 | 服务端返回正值 | 按服务端口径 | 服务端充电历史 |
| 充电平均功率 | `服务端电量 ÷ 服务端起止时长` | 时长 ≥ 1 min，且结果 ≤ 500 kW | 采样断档不报 | 服务端充电历史 |
| 数据页里程 | 窗口内采样首末里程表差；**不重建行程** | 至少 2 个有效里程表采样 | ±0.1 km（里程表分辨率） | 本地采样 |
| 自上次充电 | 最近一次已结束充电的结束点 → 当前采样的里程增量与 SOC 首尾差；**不折算电量** | 基线存在 | 同里程/SOC 粒度 | 本地采样 |
| 综合能耗（服务端） | 服务端 `rankResult.hundredKmEC` 等综合能耗字段 | 正值 | 按服务端口径，不做二次加工 | 网络 detail |
| 综合能耗（推算） | `累计能耗 ÷ 总里程 × 100`；标题必须写明“累计能耗÷总里程” | 总里程 > 1 km，结果 ∈ [1, 60] | 继承两端字段误差 | 网络 detail |
| 每日里程 / 周能耗趋势 | 服务端 `mileageTrend` / `weeklyEC` 原值 | 至少 1 个点 | 按服务端口径 | 网络 detail |
| 周趋势摘要 | 取服务端 `weeklyEC[].hundredKmEC` 的算术平均；最新周/上一周直接取点值；环比 = 最新周 − 上一周，百分比 = 环比 ÷ 上一周（上一周必须 > 0）。不补缺失周，不把当前未完整周外推为整周 | 均值至少 1 个点；环比至少 2 个点 | 完全继承服务端点值误差 | 周能耗接口 |
| 近 7 天里程标签 | 只有 `mileageTrend[]` 的日期全部落在最近 7 个自然日（按车辆运营时区）才显示“近 7 天”；否则显示“最近记录”，并标注“最近 N 个有数据日” | 日期与今天均有效 | 日期解析失败即降级为“最近记录” | 周/里程接口 |

**口径纪律**：界面上的每个数字只能是「服务端字段」或「本地原始采样」。禁止把 `SOC × 电池容量` 当电量、把 `电价 × 估算电量` 当电费、把 `充电量 ÷ 里程` 当电耗、把总电量减行程耗电当停车/附件拆分。服务端没给的字段显示“—”，不降级到本地推算。

**行程展示边界（0.3.36）**：数据页保留“概览 / 充电 / 行程”三段。行程段优先读取服务端里程明细 `GET /carownerservice/v3/api/drivingrecord/mileage/energy/detail` 的 `detail[].drivingRecordList`，显示起止时间、时长、里程、耗电、百公里电耗与最高车速；这些字段与官方行程页同源（前提是 CN 云端真的返回该数组）。起终点地址、起止 SOC/续航不是稳定字段：响应直接带了才显示，没带就显示“—”，禁止拿当前车况或剩余续航反推历史行程。`drivingRecordList` 为空时回退本地采样重建，只显示时间、时长、里程、耗 SOC/续航，并明确标注“本地记录”；耗电、百公里、最高车速显示“—”，因为本地没有逐段电量与车速采样。

**充电分页签名与主机（0.3.35）**：充电历史 `charge/daily/detail/page` 的 body 为 `vin/timeZone/startTime(YYYY-MM-DD)/endTime/pageNum/pageSize`，按 key 排序后拼接，使用网关 `signKey` 做 HMAC-SHA256，结果放 `sign` 请求头；`x-api-signature-version` 为 `2.0`，`timeZone` 固定 `GMT+08:00`，`pageNum/pageSize` 用字符串。请求先发到 `getCarRoute` 返回的 `appCenter`，固定 `appgateway` 在 appCenter 缺失、404 或业务拒绝时兜底；旧链路 `timespan/nonce/deviceID/signStr` 只在网关签名被业务拒绝时作兼容回退。回退前不得把业务错误改写成网络错误。

**行程来源（0.3.36）**：CN 网关没有公开的 `mileage/daily/detail/page`（0.3.32–0.3.35 真机连续 `result=-1`；第三方 CN 逆向资料也记录 `drivingRecordList` 恒空、官方 App 提示因法规不再提供里程详情）。因此行程不再请求分页路径，改为复用已实测可用的 `mileage/energy/detail` GET（毫秒窗口），一次拿近 30 天逐日明细并从 `detail[].drivingRecordList` 解析。空数组是“云端无记录”，不是错误。

**行程展示边界（0.3.37）**：小零助手 0.9.0 的 APK 证明它靠“后台按间隔采样车况 + 服务端/本机重建”，不是隐藏的 CN 逐段接口。MILAN 因此在本机补一条高频链路，但不上传登录凭据、不做服务端 7×24 采集。行程段按三级展示：服务端 `drivingRecordList` → 本机 `trip_samples` 重建 → 旧 5 分钟采样。本机链路只在本机前台服务存活时记录，不回溯历史；耗电为电压×电流积分，采样最高车速是采样点最大值，均标清来源；电压/电流覆盖不足时显示“—”。

**行程退出数据页（0.3.65）**：数据页不再展示、也不在刷新路径计算行程。`HistorySnapshot` 删除 `trips`，`HistoryAggregator` 不再调用 `TripBuilder`，`DataStats` 删除 `rangeTripKm`，`EnergyReportResult` 与 `DataUiState` 删除全部行程字段。数据页里程直接取窗口采样首末里程表差。`Trip` 模型、`trip_samples` 表与 `TripBuilder` 仅作为历史兼容层保留，不再有生产采样写入/读取展示路径，只有清库会碰该表；上述 0.3.36–0.3.37 的行程段落是历史记录，不代表当前页面能力。**P2-4（2026-11-26）已删除 app 侧 `TripSampleStore`/`TripHistoryRepository` 与 `trip_samples` 表（数据库 v10 迁移），`Trip`/`TripBuilder` 纯模型仍留作统计单测。**

**运行时高频路径（0.3.66）**：车况采样在事务外先按“状态变化 / SOC 跨 1% / 充电中 5 分钟 / 空闲 30 分钟”做快速判重，只有可能插入时才进入 Room 写事务，并在事务内复核一次；空转轮询不再读 Settings。`status_samples.batteryKwh` 不再写新值（旧行保留，无读取方）；**P2-3（2026-11-26）已删除该字段，数据库 v10 重建采样表并保留历史采样。**每日 `DELETE` 与事件账本 `prune` 移到进程级 IO scope，不挡车况刷新返回。冷启动不再调用 `SurfaceRefresher.refreshAll`，覆盖安装/重启由 `WidgetUpdateReceiver`、车况刷新推送负责。首页轮询间隔由 settings 流更新，循环内只读 `HomeUiState.pollSeconds`。车况信号从 `Map` 直接解码，不再经过 `JSONObject`；`EnergyParser` 的数值正则提为常量，原始字段遍历上限 120 条、最终仍只展示 60 条。数据页映射不再二次过滤 `HistoryAggregator` 已切好的窗口，`DataUiState.sessions` 与 `stats.rangeSessions` 共用同一批会话引用。

**状态与兼容层收口（0.3.67）**：`DataUiState.sessions` 删除，本地窗口会话只有 `stats.rangeSessions` 一个出口；服务端充电历史新增惰性 `ServerChargeSummary`，概览与充电段共用次数/枪端电量合计/最近一次，不再各自 `sumOf`。`computeDataStats` 与 `DataStatsTest` 删除，窗口入界不再维护第二套过滤实现，改由 3 个直接打 `HistoryAggregator` 的边界用例覆盖。无生产调用的 `VehicleRepository.loadTripHistory`、`AuthApi/EnergyApi.energyTrips`、`TripHistoryRepository.load/enrich/pruneKeepDays` 下线；`Trip`、`trip_samples`、`TripSampleStore` 与 `TripHistoryRepository.clear` 仍作为历史兼容层保留。`HistoryRepository.cleanupIfDue` 失败时回退 `lastCleanupMs` 占位，下一次采样插入可重试，不必等 24 小时或进程重启。

**运行时假依赖与刷新态（0.3.68）**：数据页刷新路径**不再读 `SettingsRepository`**。`EnergyReportResult` 删除 `settings` 与 `settingsError`，`RefreshEnergyReportUseCase` 构造器去掉 `SettingsRepository`，数据页不会因为一次设置读取失败把整页降级成空态。首页 30 秒轮询与首次进入走 `load(showRefreshIndicator = false)`，只有下拉/刷新按钮走 `refresh()` 并置 `refreshing`；轮询不再每 30 秒让下拉指示器和 TopBar 刷新态闪一次。`seedJob` 由构造期 `val` 改为可重建的 `var`，退出登录 cancel 后置 null，再登录 `start()` 会重新预载首帧缓存。一个 `HomeUiState` Loaded 帧只读一次 `StatusMirror.peek()`，控制相位、验证态和反馈来自同一快照。`stop()` 清掉残留 `refreshing`；`HistoryRepository.snapshot` 的 `queryFromMs` 只算一次，samples 与 events 共用。

**会话栅栏与裁决收口（0.3.69）**：`StoredSession` 增加持久化 `sessionEpoch`，登录/登出递增且登出不删除；控车的 inline、Worker 与车况刷新都用 `accountId + selectedVin + epoch` 建立 fence，网络返回/取消/异常/裁决后重核。会话不一致时旧队列行照常落终态，但事件账本、`ControlMirror` 与桌面刷新完全跳过，未送达的旧 Work 不再补发。`ControlWorker` 的发送前 `preState` 改为当前 `StatusMirror.peek()` 重算，并随 `markRunning` 用 `COALESCE(:preState, preState)` 落库。后备箱/车窗这类瞬态动作到期 `MISMATCH` 改判 `UNVERIFIED`；锁存型仍可判 `FAILED`。数据页 `nowMs` 只在页面恢复或手动刷新时推进，新鲜度短路分支也推进，不启动每分钟 ticker。`VehicleStatusSnapshot.name/pushedSurface` 两个无生产消费方字段删除。

**P0 队列会话归属（0.3.70）**：`pending_control` 行本身不带会话身份，0.3.69 的 fence 只覆盖网络返回后的副作用，覆盖不到“同账号重登后旧 PENDING 行被新会话执行”。新增 `ControlQueueSessionLedger`，入队时写 `pendingId → sessionEpoch`（只存代次，不存账号明文）；`ControlWorker` 发送前、`ReplayPendingCommandsUseCase` 补发前、`AdjudicateUncertainCommandsUseCase` 每个旧行裁决前核对账本与当前会话。缺失（0.3.69 及更早行）或不一致直接 `CANCELLED`，不发送、不写事件/镜像。`ControlQueue.markFinished` 删除账本，`clear()` 清账本。

**P1 收口与状态自动生成（0.3.71）**：首页 `HomeViewModel.seedFromCache` 的 `StatusMirror.peek()` 改走 `HomeMirror.peekOnIo()`，在 `Dispatchers.IO` 完成首次 SharedPreferences 读取后再回 Main 更新 state；`DataViewModel` 与 Glance/磁贴的同步读不动。`ControlQueueSessionLedger` 改用 KTX `edit {}`，清掉 0.3.70 引入的 3 条 `UseKtx` warning。新增 `tools/status.ps1`：从 `build.gradle.kts`、JUnit XML、lint XML、`aapt2` 与 `apksigner` 读事实，只替换 `docs/status.md` 的标记区；`tools/verify.ps1` 成功后自动调用，状态表不再手写。没有真机读数，首帧 IO 只能记为结构修正，不记“冷启动优化”。

**P2 收口（0.3.72）**：`StatusRefreshWorker.schedulePeriodic` 进程启动改用 `ExistingPeriodicWorkPolicy.KEEP`，已有同名周期 Work 时不再每进程 `UPDATE`；设置/登录变更仍走 `applySchedule` 的 `UPDATE`。`ControlQueue.pruneIfDue` 按进程内 24 小时节流清终态行；`ReplayPendingCommandsUseCase` 在镜像闸门后先 `activeCount`，无活动行直接返回，空队列回前台不再跑 `failExhaustedPending`/`inFlightCount`/`pendingForReplay`。删除无消费方的 `EnergyReportResult.vehicleId`，显式指定车辆的输入 `VehicleId` 保留。没有真机 WorkManager 调度日志/电耗读数，`KEEP` 只记结构修正，不记“后台耗电优化”。0.3.74 已把当时保留的全局 `failExhaustedPending` 改为按 VIN + 代次收口的 `closeExhausted`。

**P3 收口（0.3.73）**：`MilanIconButton` 补必填 `contentDescription` 与 `disabled()` 语义，首页刷新按钮在 TalkBack 里读“刷新车况”；组件拆到 `MilanIconButton.kt`，`MilanUi.kt` 447 → 409 行以守住“存量超长文件只减不增”。`StatusRefreshWorker.enqueuePeriodic` 先读会话：明确未登录就取消周期 Work，会话读取失败保持保守调度；周期请求加 `NetworkType.CONNECTED`，离线不唤醒，用户主动 `refreshNow` 仍不加约束。`spec_version` 旁路标记让 0.3.72 及更早的旧周期 Work 在升级后首次启动走一次 `UPDATE`，避免 `KEEP` 把旧规格留住。没有真机调度日志/电耗读数，以上只记结构修正，不记“已省电”。

**收尾（0.3.74）**：删除全局 `failExhaustedPending`（`UPDATE ... WHERE status='PENDING' AND retryCount>=...` 不按 VIN/代次过滤）。改为 `ControlQueue.closeExhausted(vin, expectedEpoch)`：先按 VIN 查遗留行，再逐行核对账本；当前会话落 `FAILED`，旧会话落 `CANCELLED`，别的 VIN 保持原状。`ReplayPendingCommandsUseCase` 在未知指令的 `mirror.finish` 之前先复核账本、当前 `sessionEpoch` 与 `selectedVin`，旧会话/已切车的行只取消，不写当前镜像。新增跨 VIN/跨代次队列测试；单测 366 个、lint 0。

---

## 四、度量方法

### 4.1 A/A 噪声校准（先做这个）

同一 APK 连续测 10 轮，记录 S1/S3/S6 的 P50/P90。**噪声上界 = 同 build 两组的 P90 差异最大值**。
只有改动后的改善 > 噪声上界，才允许写成「改善」；否则记为「无统计显著差异」。

### 4.2 分段计时（数据页刷新）

在 `DataViewModel.refresh()` 打 4 个 trace section：

| section | 覆盖 |
|---|---|
| `readSession` | `session.session.first()` |
| `localSnapshot` | `history.snapshot(...)`（含 DB 查询 + 聚合） |
| `remoteEnergy` | `repository.loadEnergy(...)` |
| `remoteChargeHistory` | `repository.loadChargeHistory(...)` |

用 `TraceSectionMetric(mode = Mode.Sum)` 在 Macrobenchmark 中读取；无设备时用 `adb shell atrace` 人工确认。

### 4.3 原始数据抓取

```powershell
# 帧统计（逐帧时间戳）
adb shell dumpsys gfxinfo com.milan.b01 framestats

# 内存分项
adb shell dumpsys meminfo com.milan.b01

# 后台唤醒与耗电
adb shell dumpsys batterystats --charged com.milan.b01

# 真机 trace（10s）
adb shell perfetto -o /data/misc/perfetto-traces/milan.trace -t 10s `
  sched freq am wm gfx view binder_driver dalvik sqlite res memory

# DB 体量与查询计划（设备上取库后）
sqlite3 milan_history.db "EXPLAIN QUERY PLAN SELECT * FROM status_samples WHERE vin=? AND atMs>=?;"
sqlite3 milan_history.db "PRAGMA page_count; PRAGMA page_size;"
```

### 4.4 统计正确性验证

1. **守恒律断言**（单测，见第五节）
2. **差分测试**：新旧实现同 fixture 逐字段比对，要求完全一致
3. **外部溯源**：充电电量 vs 充电桩/家充电表；累计里程 vs 车机仪表

---

## 五、守恒律与阈值

写成单测（聚合层在 `core/src/test`，UI 映射在 `app/src/test`），任何一条超限即判定统计实现有 bug。

| 恒等式 | 窗口 | 允许偏差 | 说明 |
|---|---|---|---|
| Σ充电会话 SOC 上升 = fixture 预期 | 同一窗口 | 1% SOC 粒度 | 只对账 SOC，不折算电量 |
| 充电会话时长 ≈ `charging` 连续时间 | 同一窗口 | 采样间隔 + 30 min | 断档不计 |
| 快照里程 ≈ 采样首末里程表差 | 同一窗口 | 3% | 数据页不再重建行程；直接对账 `mileageKm` |
| 服务端充电总量 = Σ `chargeInEnergy` | 同一窗口 | 0（只做求和） | 服务端字段原值 |

实现方式：合成 fixture（30 天、含跨天充电、3 小时断档、里程表 0.1 km 抖动），断言上述关系。

---

## 六、验收门禁

一次改动只有在下列全部满足时才算「完成」：

| 门禁 | 命令 | 判据 |
|---|---|---|
| G1 单测 | `.\gradlew.bat :app:testDebugUnitTest` | 全绿，含守恒律测试 |
| G2 构建 | `.\gradlew.bat :app:assembleRelease` | 成功，Kotlin 0 warning |
| G3 Lint | `.\gradlew.bat :app:lint` | 0 error（已 `abortOnError=true`） |
| G4 主线程 IO | StrictMode（debug 构建开启 `detectDiskReads/Writes`） | 0 violation |
| G5 性能 | `:benchmark` 的 `startup` / `baselineprofile`（需真机/模拟器） | S1/S3/S6 不劣于基线，改善 > A/A 噪声 |
| G6 体积 | `assembleRelease` + APK Analyzer | S10 不增长超 2% |
| G7 口径 | 本文第三节表格 | 无表外派生数字 |

无设备时 G5 允许跳过，但必须在记录里写明「未验证」，不得写成「已优化」。

---

## 七、变更控制

- 每次性能/统计改动单独提交，提交说明附：改前/改后 SLI 数字、fixture 版本、是否超出噪声。
- 删除统计分支前，先记录该分支的命中率（服务端返回形态分布）；命中率 <5% 才删。
- 新增指标必须同时补：口径表一行、守恒律或差分测试、验收门禁结果。
