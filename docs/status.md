# MILAN 当前状态

<!-- status:auto:begin -->
最后验证：2026-12-08 10:51（`pwsh tools/status.ps1 -ApkPath app/build/outputs/apk/release/app-release.apk`）

| 项 | 当前值 |
|---|---|
| 版本 | `0.4.70` / `versionCode 173` |
| 生成时 HEAD | `997a69a` |
| 发布清单 | — |
| 变体 | release，ABI `arm64-v8a` |
| 单测 | **119 个，119 通过 / 0 失败 / 0 错误 / 0 跳过**：`:core` 111（纯 JVM）+ `:app` 8（Robolectric） |
| lint | `lintDebug` 0 error / 0 warning |
| APK | `app/build/outputs/apk/release/app-release.apk`，3,070,355 bytes，SHA-256 `0c103ab689c67908dab9935438798bb6222c174549b957cb0402354855d51bd0` |
| 签名 | V2 证书 SHA-256 `744859fee215c1d1f5da16a6cb5d2c840843c9654cd56e2d4dcdd38cecbcb116` |
<!-- status:auto:end -->

> 本表由 `pwsh tools/status.ps1` 从 `build.gradle.kts`、JUnit XML、lint XML 与 APK 读取后写入，不要手改。
>
> 逐版本事实见 [`releases/`](releases/)；带日期的取舍原因见 [`review/`](review/)。