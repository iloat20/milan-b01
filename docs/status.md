# MILAN 当前状态

<!-- status:auto:begin -->
最后验证：2026-12-22 21:15（`pwsh tools/status.ps1 -ApkPath dist/MILAN-B01-0.4.72-release.apk`）

| 项 | 当前值 |
|---|---|
| 版本 | `0.4.72` / `versionCode 175` |
| 生成时 HEAD | `ba95864` |
| 发布清单 | — |
| 变体 | release，ABI `arm64-v8a` |
| 单测 | **689 个，689 通过 / 0 失败 / 0 错误 / 0 跳过**：`:core` 112（纯 JVM）+ `:app` 577（Robolectric） |
| lint | `lintDebug` 0 error / 0 warning |
| APK | `dist/MILAN-B01-0.4.72-release.apk`，3,067,671 bytes，SHA-256 `7b26b6a054d079006f0a02f35f91c9bbd68eff8bb02b2709f4ecd97574bc3cd9` |
| 签名 | V2 证书 SHA-256 `744859fee215c1d1f5da16a6cb5d2c840843c9654cd56e2d4dcdd38cecbcb116` |
<!-- status:auto:end -->

> 本表由 `pwsh tools/status.ps1` 从 `build.gradle.kts`、JUnit XML、lint XML 与 APK 读取后写入，不要手改。
>
> 逐版本事实见 [`releases/`](releases/)；带日期的取舍原因见 [`review/`](review/)。