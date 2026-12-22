# MILAN 当前状态

<!-- status:auto:begin -->
最后验证：2026-12-22 23:22（`pwsh tools/status.ps1 -ApkPath dist/MILAN-B01-0.4.73-release.apk`）

| 项 | 当前值 |
|---|---|
| 版本 | `0.4.73` / `versionCode 176` |
| 生成时 HEAD | `2dc39ad` |
| 发布清单 | — |
| 变体 | release，ABI `arm64-v8a` |
| 单测 | **696 个，696 通过 / 0 失败 / 0 错误 / 0 跳过**：`:core` 105（纯 JVM）+ `:app` 591（Robolectric） |
| lint | `lintDebug` 0 error / 0 warning |
| APK | `dist/MILAN-B01-0.4.73-release.apk`，3,061,123 bytes，SHA-256 `c85a5c98df244ef875d2b1f40a6051ce2d3cb10352dcef1b426030309d47bb63` |
| 签名 | V2 证书 SHA-256 `744859fee215c1d1f5da16a6cb5d2c840843c9654cd56e2d4dcdd38cecbcb116` |
<!-- status:auto:end -->

> 本表由 `pwsh tools/status.ps1` 从 `build.gradle.kts`、JUnit XML、lint XML 与 APK 读取后写入，不要手改。
>
> 逐版本事实见 [`releases/`](releases/)；带日期的取舍原因见 [`review/`](review/)。