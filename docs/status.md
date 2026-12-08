# MILAN 当前状态

<!-- status:auto:begin -->
最后验证：2026-12-08 13:23（`pwsh tools/status.ps1 -ApkPath dist/MILAN-B01-0.4.70-release.apk`）

| 项 | 当前值 |
|---|---|
| 版本 | `0.4.70` / `versionCode 173` |
| 生成时 HEAD | `699c42d` |
| 发布清单 | `docs/releases/0.4.70.md`（APK 构建来源、Git、hash） |
| 变体 | release，ABI `arm64-v8a` |
| 单测 | **687 个，687 通过 / 0 失败 / 0 错误 / 0 跳过**：`:core` 111（纯 JVM）+ `:app` 576（Robolectric） |
| lint | `lintDebug` 0 error / 0 warning |
| APK | `dist/MILAN-B01-0.4.70-release.apk`，3,070,355 bytes，SHA-256 `bda4af50e1ed9ebcd13973064eaccc2ff524a73b687497111f6e1df37c0ac98a` |
| 签名 | V2 证书 SHA-256 `744859fee215c1d1f5da16a6cb5d2c840843c9654cd56e2d4dcdd38cecbcb116` |
<!-- status:auto:end -->

> 本表由 `pwsh tools/status.ps1` 从 `build.gradle.kts`、JUnit XML、lint XML 与 APK 读取后写入，不要手改。
>
> 逐版本事实见 [`releases/`](releases/)；带日期的取舍原因见 [`review/`](review/)。