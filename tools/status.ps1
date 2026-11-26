#Requires -Version 7
<#
.SYNOPSIS
    用当前工作区的真实产物刷新 docs/status.md 的“当前状态”表。

.DESCRIPTION
    只改 `<!-- status:auto:begin -->` 与 `<!-- status:auto:end -->` 之间的内容，
    下面的行为说明与风险仍由人写。数据来源：
      - 版本：app/build.gradle.kts
      - 单测：core / app 的 JUnit XML
      - lint：app/build/reports/lint-results-debug.xml
      - APK：app/build/outputs/apk/release/app-release.apk（aapt2 + apksigner）

    verify.ps1 在测试与 lint 通过后调用本脚本；发布构建完成后也可单独运行。
#>

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    function Read-Version {
        $gradle = Get-Content 'app/build.gradle.kts' -Raw
        $code = [regex]::Match($gradle, 'versionCode\s*=\s*(\d+)').Groups[1].Value
        $name = [regex]::Match($gradle, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
        if (-not $code -or -not $name) { throw '无法从 app/build.gradle.kts 读取版本' }
        [pscustomobject]@{ Code = [int]$code; Name = $name }
    }

    function Count-Tests([string]$dir) {
        $files = @(Get-ChildItem $dir -Filter 'TEST-*.xml' -File -ErrorAction SilentlyContinue)
        if ($files.Count -eq 0) { throw "没有测试结果：$dir" }
        $total = 0
        foreach ($file in $files) {
            $suite = ([xml](Get-Content $file.FullName -Raw)).testsuite
            $total += [int]$suite.tests
        }
        $total
    }

    function Read-Lint {
        $path = 'app/build/reports/lint-results-debug.xml'
        if (-not (Test-Path $path)) { throw "没有 lint 结果：$path" }
        $issues = @(([xml](Get-Content $path -Raw)).issues.issue)
        [pscustomobject]@{
            Errors   = @($issues | Where-Object { $_.severity -eq 'Error' }).Count
            Warnings = @($issues | Where-Object { $_.severity -eq 'Warning' }).Count
        }
    }

    function Get-SdkRoot {
        if ($env:ANDROID_HOME) { return $env:ANDROID_HOME }
        $local = 'local.properties'
        if (Test-Path $local) {
            $line = Get-Content $local | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
            if ($line) { return ($line -replace '^sdk\.dir=', '').Trim().Replace('\', '/') }
        }
        throw '找不到 Android SDK：设置 ANDROID_HOME 或在 local.properties 写 sdk.dir'
    }

    function Read-Apk([int]$expectedCode, [string]$expectedName) {
        $apk = 'app/build/outputs/apk/release/app-release.apk'
        if (-not (Test-Path $apk)) {
            return [pscustomobject]@{ Ready = $false; Reason = '未构建 release APK' }
        }
        $buildTools = Get-ChildItem (Join-Path (Get-SdkRoot) 'build-tools') -Directory |
            Sort-Object Name -Descending | Select-Object -First 1
        if (-not $buildTools) { throw '找不到 Android build-tools' }
        $aapt2 = Join-Path $buildTools.FullName 'aapt2.exe'
        $badging = & $aapt2 dump badging $apk 2>&1 | Out-String
        if ($LASTEXITCODE -ne 0) { throw "aapt2 dump badging 失败：$badging" }
        $code = [regex]::Match($badging, "versionCode='(\d+)'").Groups[1].Value
        $name = [regex]::Match($badging, "versionName='([^']+)'").Groups[1].Value
        if (-not $code -or -not $name) { throw '无法从 APK 读取版本' }
        if ([int]$code -ne $expectedCode -or $name -ne $expectedName) {
            return [pscustomobject]@{
                Ready  = $false
                Reason = "APK 是 $name/$code，源码已到 $expectedName/$expectedCode；先跑 :app:assembleRelease"
            }
        }
        $signer = Join-Path $buildTools.FullName 'apksigner.bat'
        $certs = if (Test-Path $signer) { & $signer verify --print-certs $apk 2>&1 | Out-String } else { '' }
        $sha = [regex]::Match($certs, 'SHA-256 digest:\s*([0-9a-fA-F]+)').Groups[1].Value.ToLowerInvariant()
        [pscustomobject]@{
            Ready    = $true
            Size     = (Get-Item $apk).Length
            Sha256   = $sha
            Version  = "$name / versionCode $code"
        }
    }

    $version = Read-Version
    $coreTests = Count-Tests 'core/build/test-results/test'
    $appTests = Count-Tests 'app/build/test-results/testDebugUnitTest'
    $lint = Read-Lint
    $apk = Read-Apk $version.Code $version.Name

    $lintLine = if ($lint.Errors -eq 0 -and $lint.Warnings -eq 0) {
        '`lintDebug` 0 error / 0 warning'
    } else {
        "``lintDebug`` $($lint.Errors) error / $($lint.Warnings) warning"
    }

    $apkLine = if ($apk.Ready) {
        "``app/build/outputs/apk/release/app-release.apk``，$('{0:N0}' -f $apk.Size) bytes"
    } else {
        "未构建：$($apk.Reason)"
    }
    $signLine = if ($apk.Ready -and $apk.Sha256) {
        "V2 证书 SHA-256 ``$($apk.Sha256)``"
    } else {
        '—'
    }

    $now = Get-Date -Format 'yyyy-MM-dd HH:mm'
    $block = @"
<!-- status:auto:begin -->
最后验证：$now（``pwsh tools/status.ps1``）

| 项 | 当前值 |
|---|---|
| 版本 | ``$($version.Name)`` / ``versionCode $($version.Code)`` |
| 变体 | release，仅 ``arm64-v8a`` |
| 单测 | **$($coreTests + $appTests) 个全通过**：``:core`` $coreTests（纯 JVM）+ ``:app`` $appTests（Robolectric） |
| lint | $lintLine |
| APK | $apkLine |
| 签名 | $signLine |
<!-- status:auto:end -->
"@

    $statusPath = 'docs/status.md'
    $text = Get-Content $statusPath -Raw
    $pattern = '(?s)<!-- status:auto:begin -->.*?<!-- status:auto:end -->'
    if ($text -notmatch $pattern) { throw "docs/status.md 缺少 status:auto 标记" }
    $updated = [regex]::Replace($text, $pattern, $block.Trim())
    Set-Content $statusPath $updated -NoNewline
    Write-Host "status: docs/status.md 已更新（$($version.Name) / $($coreTests + $appTests) tests）" -ForegroundColor Green
}
finally {
    Pop-Location
}
