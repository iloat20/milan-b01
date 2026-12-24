# MILAN 当前状态

<!-- status:auto:begin -->
最后验证：2026-12-24 20:39（`pwsh tools/status.ps1 -ApkPath dist/MILAN-B01-0.4.74-release.apk`）

| 项 | 当前值 |
|---|---|
| 版本 | `0.4.74` / `versionCode 177` |
| 生成时 HEAD | `5614f3a` |
| 发布清单 | `docs/releases/0.4.74.md`（APK 构建来源、Git、hash） |
| 变体 | release，ABI `arm64-v8a` |
| 单测 | **701 个，701 通过 / 0 失败 / 0 错误 / 0 跳过**：`:core` 105（纯 JVM）+ `:app` 596（Robolectric） |
| lint | `lintDebug` 0 error / 0 warning |
| APK | `dist/MILAN-B01-0.4.74-release.apk`，3,058,903 bytes，SHA-256 `1678064c238a5455d3af762444f2cfe0d0c52c351744e2a94fce80c8f29bc92b` |
| 签名 | V2 证书 SHA-256 `744859fee215c1d1f5da16a6cb5d2c840843c9654cd56e2d4dcdd38cecbcb116` |
<!-- status:auto:end -->

> 本表由 `pwsh tools/status.ps1` 从 `build.gradle.kts`、JUnit XML、lint XML 与 APK 读取后写入，不要手改。
>
> 逐版本事实见 [`releases/`](releases/)；带日期的取舍原因见 [`review/`](review/)。