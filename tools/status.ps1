#Requires -Version 7
<#
.SYNOPSIS
    用当前工作区的真实产物刷新 docs/status.md 的“当前状态”表，并返回发布事实。

.DESCRIPTION
    只改 `<!-- status:auto:begin -->` 与 `<!-- status:auto:end -->` 之间的内容，
    下面的行为说明与风险仍由人写。数据来源：
      - 版本：app/build.gradle.kts
      - 单测：core / app 的 JUnit XML（tests/failures/errors/skipped）
      - lint：app/build/reports/lint-results-debug.xml
      - APK：显式 -ApkPath（默认 dist/MILAN-B01-<version>-release.apk）
      - 签名/ABI/文件 hash：aapt2 + apksigner + Get-FileHash

    任一失败（测试 failure/error、lint warning、unsigned/wrong cert、非 arm64、APK 过期）
    都会抛错，不写“全通过”状态。成功时输出一个 facts 对象，release.ps1 用它生成清单。
#>
param(
    [string]$ApkPath = '',
    [string]$ExpectedCertSha256 = '744859fee215c1d1f5da16a6cb5d2c840843c9654cd56e2d4dcdd38cecbcb116'
)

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

    function Read-TestResults([string]$dir) {
        $files = @(Get-ChildItem $dir -Filter 'TEST-*.xml' -File -ErrorAction SilentlyContinue)
        if ($files.Count -eq 0) { throw "没有测试结果：$dir" }
        $total = 0
        $failures = 0
        $errors = 0
        $skipped = 0
        foreach ($file in $files) {
            $suite = ([xml](Get-Content $file.FullName -Raw)).testsuite
            $total += [int]$suite.tests
            $failures += [int]$suite.failures
            $errors += [int]$suite.errors
            $skipped += [int]$suite.skipped
        }
        [pscustomobject]@{ Total = $total; Failures = $failures; Errors = $errors; Skipped = $skipped }
    }

    function Read-Lint {
        $path = 'app/build/reports/lint-results-debug.xml'
        if (-not (Test-Path $path)) { throw "没有 lint 结果：$path" }
        $issues = @(([xml](Get-Content $path -Raw)).issues.issue)
        [pscustomobject]@{
            Errors   = @($issues | Where-Object { $_.severity -in @('Error', 'Fatal') }).Count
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

    function Get-LatestWriteTime([string[]]$paths) {
        $latest = [datetime]::MinValue
        foreach ($path in $paths) {
            if (-not (Test-Path $path)) { continue }
            $item = Get-Item $path
            if ($item.PSIsContainer) {
                $files = Get-ChildItem $path -Recurse -File -ErrorAction SilentlyContinue
            } else {
                $files = @($item)
            }
            foreach ($file in $files) {
                if ($file.LastWriteTime -gt $latest) { $latest = $file.LastWriteTime }
            }
        }
        if ($latest -eq [datetime]::MinValue) { throw '找不到用于 APK 新鲜度检查的源码文件' }
        $latest
    }

    function Read-Apk([string]$path, [int]$expectedCode, [string]$expectedName, [string]$expectedCert) {
        if (-not (Test-Path $path)) { throw "找不到 APK：$path" }
        $full = (Resolve-Path $path).Path
        $buildPath = (Resolve-Path 'app/build/outputs/apk/release/app-release.apk' -ErrorAction Stop).Path
        $fileHash = (Get-FileHash $full -Algorithm SHA256).Hash.ToLowerInvariant()

        # 交付副本必须与本次 build 输出逐字节一致，不能拿旧包冒充。
        if ($full -ne $buildPath) {
            $buildHash = (Get-FileHash $buildPath -Algorithm SHA256).Hash.ToLowerInvariant()
            if ($fileHash -ne $buildHash) {
                throw "交付 APK 与 build 输出不一致：$full"
            }
        }

        $latestSource = Get-LatestWriteTime @(
            'app/src/main',
            'core/src/main',
            'app/build.gradle.kts',
            'core/build.gradle.kts',
            'gradle/libs.versions.toml',
            'settings.gradle.kts',
            'gradle.properties'
        )
        $buildTime = (Get-Item $buildPath).LastWriteTime
        if ($buildTime -lt $latestSource) {
            throw "APK 过期：build 输出 $($buildTime.ToString('yyyy-MM-dd HH:mm:ss')) 早于源码 $($latestSource.ToString('yyyy-MM-dd HH:mm:ss'))"
        }

        $buildTools = Get-ChildItem (Join-Path (Get-SdkRoot) 'build-tools') -Directory |
            Sort-Object Name -Descending | Select-Object -First 1
        if (-not $buildTools) { throw '找不到 Android build-tools' }
        $aapt2 = Join-Path $buildTools.FullName 'aapt2.exe'
        $badging = & $aapt2 dump badging $full 2>&1 | Out-String
        if ($LASTEXITCODE -ne 0) { throw "aapt2 dump badging 失败：$badging" }
        $code = [regex]::Match($badging, "versionCode='(\d+)'").Groups[1].Value
        $name = [regex]::Match($badging, "versionName='([^']+)'").Groups[1].Value
        $abi = [regex]::Match($badging, "native-code: '([^']+)'").Groups[1].Value
        if (-not $code -or -not $name) { throw '无法从 APK 读取版本' }
        if ([int]$code -ne $expectedCode -or $name -ne $expectedName) {
            throw "APK 是 $name/$code，源码已到 $expectedName/$expectedCode；先跑 :app:assembleRelease"
        }
        if ($abi -ne 'arm64-v8a') {
            throw "APK ABI 不是仅 arm64-v8a：'$abi'"
        }

        $signer = Join-Path $buildTools.FullName 'apksigner.bat'
        if (-not (Test-Path $signer)) { throw '找不到 apksigner.bat' }
        # 必须带 --verbose：方案校验行（Verified using v2 scheme ...）只在 verbose 输出里，
        # 旧的 `--print-certs` 单独使用时既没有 “V2 Signer:” 也没有 scheme 结果，会误报未签名。
        $certs = & $signer verify --verbose --print-certs $full 2>&1 | Out-String
        if ($LASTEXITCODE -ne 0) { throw "APK 签名无效：$certs" }
        if ($certs -notmatch 'Verified using v2 scheme .*: true') {
            throw "APK 未通过 v2 签名校验：$certs"
        }
        $cert = [regex]::Match($certs, 'certificate SHA-256 digest:\s*([0-9a-fA-F]{64})').Groups[1].Value.ToLowerInvariant()
        if (-not $cert) { throw "无法从 APK 读取签名证书 SHA-256：$certs" }
        if ($cert -ne $expectedCert.ToLowerInvariant()) {
            throw "APK 证书指纹不匹配：$cert"
        }

        $relative = if ([IO.Path]::IsPathRooted($path)) {
            [IO.Path]::GetRelativePath($projectRoot, $full).Replace('\', '/')
        } else {
            $path.Replace('\', '/')
        }
        [pscustomobject]@{
            Path      = $relative
            FullPath  = $full
            Size      = (Get-Item $full).Length
            Sha256    = $fileHash
            CertSha256 = $cert
            Abi       = $abi
            Version   = "$name / versionCode $code"
            BuildTime = $buildTime
        }
    }

    function Get-GitInfo {
        $commit = (& git rev-parse --short HEAD 2>$null | Out-String).Trim()
        if ($LASTEXITCODE -ne 0 -or -not $commit) { $commit = 'unknown' }
        # status/release 自身生成的文档不算“源码脏”，否则发布清单永远显示 dirty。
        $dirtyFiles = @(& git status --porcelain 2>$null | Where-Object { $_ -notmatch 'docs/status\.md|docs/releases/' })
        $dirty = $dirtyFiles.Count -gt 0
        [pscustomobject]@{ Commit = $commit; Dirty = $dirty }
    }

    $version = Read-Version
    $coreTests = Read-TestResults 'core/build/test-results/test'
    $appTests = Read-TestResults 'app/build/test-results/testDebugUnitTest'
    $tests = [pscustomobject]@{
        Total    = $coreTests.Total + $appTests.Total
        Failures = $coreTests.Failures + $appTests.Failures
        Errors   = $coreTests.Errors + $appTests.Errors
        Skipped  = $coreTests.Skipped + $appTests.Skipped
        Passed   = ($coreTests.Total - $coreTests.Failures - $coreTests.Errors - $coreTests.Skipped) +
                   ($appTests.Total - $appTests.Failures - $appTests.Errors - $appTests.Skipped)
        Core     = $coreTests
        App      = $appTests
    }
    if ($tests.Failures -gt 0 -or $tests.Errors -gt 0) {
        throw "测试未全通过：$($tests.Failures) failures / $($tests.Errors) errors"
    }
    if ($tests.Core.Total -eq 0 -or $tests.App.Total -eq 0) {
        throw "测试结果为 0（core=$($tests.Core.Total), app=$($tests.App.Total)），门禁无效"
    }

    $lint = Read-Lint
    if ($lint.Errors -gt 0 -or $lint.Warnings -gt 0) {
        throw "lint 未通过：$($lint.Errors) error / $($lint.Warnings) warning"
    }

    if (-not $ApkPath) {
        $candidate = Join-Path 'dist' "MILAN-B01-$($version.Name)-release.apk"
        if (Test-Path $candidate) {
            $ApkPath = $candidate
        } else {
            throw "没有交付 APK：请用 -ApkPath 指定 dist/MILAN-B01-$($version.Name)-release.apk"
        }
    }
    $apk = Read-Apk $ApkPath $version.Code $version.Name $ExpectedCertSha256
    $git = Get-GitInfo

    $now = Get-Date -Format 'yyyy-MM-dd HH:mm'
    $gitLine = "``$($git.Commit)``"
    $testsLine = "**$($tests.Total) 个，$($tests.Passed) 通过 / $($tests.Failures) 失败 / $($tests.Errors) 错误 / $($tests.Skipped) 跳过**：``:core`` $($tests.Core.Total)（纯 JVM）+ ``:app`` $($tests.App.Total)（Robolectric）"
    $lintLine = "``lintDebug`` $($lint.Errors) error / $($lint.Warnings) warning"
    $apkLine = "``$($apk.Path)``，$('{0:N0}' -f $apk.Size) bytes，SHA-256 ``$($apk.Sha256)``"
    $signLine = "V2 证书 SHA-256 ``$($apk.CertSha256)``"
    $abiLine = "``$($apk.Abi)``"
    $manifestRel = "docs/releases/$($version.Name).md"
    $manifestLine = if (Test-Path $manifestRel) { "``$manifestRel``（APK 构建来源、Git、hash）" } else { '—' }

    $block = @"
<!-- status:auto:begin -->
最后验证：$now（``pwsh tools/status.ps1 -ApkPath $($apk.Path)``）

| 项 | 当前值 |
|---|---|
| 版本 | ``$($version.Name)`` / ``versionCode $($version.Code)`` |
| 生成时 HEAD | $gitLine |
| 发布清单 | $manifestLine |
| 变体 | release，ABI $abiLine |
| 单测 | $testsLine |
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
    [IO.File]::WriteAllText((Join-Path $projectRoot $statusPath), $updated, (New-Object System.Text.UTF8Encoding($false)))

    Write-Host "status: docs/status.md 已更新（$($version.Name) / $($tests.Total) tests / $($apk.Abi)）" -ForegroundColor Green
    [pscustomobject]@{
        Version    = $version.Name
        VersionCode = $version.Code
        Tests      = $tests
        Lint       = $lint
        Apk        = $apk
        Git        = $git
        VerifiedAt = $now
    }
}
finally {
    Pop-Location
}
