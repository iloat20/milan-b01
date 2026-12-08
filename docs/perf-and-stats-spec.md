# 性能与统计口径

只保留阈值和口径。测法、脚本与基线采集在 `benchmark/` 与 `tools/`，这里不复述。

## SLI 预算（P90，中端真机）

| # | SLI | 定义 | 预算 |
|---|---|---|---|
| S1 | 冷启动到首帧 | `StartupTimingMetric.timeToInitialDisplay` | ≤ 900 ms |
| S2 | 冷启动到可用 | `timeToFullDisplay`（首页车况卡可交互） | ≤ 1600 ms |
| S3 | 数据页首屏可用 | 打开数据页 → 首屏数字出现且可滚动 | ≤ 400 ms |
| S4 | 数据页单次刷新查询数 | `status_samples` 1 次 + `events` 1 次 | 2 次 |
| S5 | 帧 deadline miss 率 | 滚动数据页时 `frameOverrunMs > 0` 的帧占比 | ≤ 2% |
| S6 | P99 帧耗时 | `FrameTimingMetric` P99 | ≤ 16.6 ms（60Hz）/ 11.1 ms（120Hz） |
| S7 | 数据页驻留 PSS 增量 | 停留 60 s 后 `dumpsys meminfo` 差值 | ≤ 30 MB |
| S8 | 后台每日唤醒 | `batterystats` 本包 wakeup 次数 | ≤ 100 次/天 |
| S9 | DB 日增字节 | `PRAGMA page_count * page_size` 日增量 | ≤ 120 KB/天 |
| S10 | release APK 体积 | 较上一基线 | ±2% |

所有值首次为「待测」，测完回填并作为回归基线。没有真机读数就写“未验证”，不写“已优化”。

## 统计口径

界面上的每个数字只能是「服务端字段」或「本地原始采样」。禁止这些派生：

- `SOC × 电池容量` 当电量，`电价 × 估算电量` 当电费；
- `充电量 ÷ 里程` 当电耗，总电量减行程耗电当停车 / 附件拆分；
- 用当前车况反推历史行程。

服务端没给的字段显示“—”，不降级成本地推算。周趋势只取服务端点值的算术平均，不补缺失周、不把未完整周外推成整周。

## 守恒律

写成单测（聚合在 `core/src/test`，UI 映射在 `app/src/test`），超限即判定统计实现有 bug。

| 恒等式 | 窗口 | 允许偏差 |
|---|---|---|
| Σ 充电会话 SOC 上升 = fixture 预期 | 同一窗口 | 1% SOC 粒度 |
| 充电会话时长 ≈ `charging` 连续时间 | 同一窗口 | 采样间隔 + 30 min（断档不计） |
| 快照里程 ≈ 采样首末里程表差 | 同一窗口 | 3%（不重建行程） |
| 服务端充电总量 = Σ `chargeInEnergy` | 同一窗口 | 0（只做求和） |

## 验收门禁

| 门禁 | 判据 |
|---|---|
| G1 单测 | `tools/verify.ps1` 全绿，含守恒律用例 |
| G2 构建 | `assembleRelease` 成功 |
| G3 Lint | 0 error（`abortOnError=true`） |
| G4 主线程 IO | debug 构建 StrictMode `detectDiskReads/Writes` 0 violation |
| G5 性能 | S1 / S3 / S6 不劣于基线，改善 > A/A 噪声上界 |
| G6 体积 | S10 不增长超 2% |
| G7 口径 | 不出现本文「统计口径」之外的派生数字 |

G5 无设备时允许跳过，但必须在记录里写明「未验证」。
