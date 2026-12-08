#Requires -Version 7
<#
.SYNOPSIS
    唯一发布入口：一次 Gradle 调用完成 test/lint/assemble，校验 APK，复制到 dist，生成发布清单并刷新 status。

.DESCRIPTION
    正常发布要求：
      - 工作区干净（源码和版本号已提交）
      - -Version 等于 app/build.gradle.kts 的 versionName
      - versionCode 大于 docs/status.md 里的上一版
      - v<version> tag 尚不存在
    任一不满足即失败。产物写 dist/（默认 gitignore，需 git add -f）和 docs/releases/<version>.md；
    发布清单 / status / APK / .sha256 必须同一 commit 提交，否则 CI docs-check R3 会因 README 链接断链失败。

.EXAMPLE
    pwsh tools/release.ps1 -Version 0.3.91
    pwsh tools/release.ps1 -Version 0.3.90 -AllowExistingTag -AllowDirty  # 只用于复验既有基线
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$Version,
    [switch]$AllowExistingTag,
    [switch]$AllowDirty
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    function Read-SourceVersion {
        $gradle = Get-Content 'app/build.gradle.kts' -Raw
        $code = [regex]::Match($gradle, 'versionCode\s*=\s*(\d+)').Groups[1].Value
        $name = [regex]::Match($gradle, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
        if (-not $code -or -not $name) { throw '无法从 app/build.gradle.kts 读取版本' }
        [pscustomobject]@{ Code = [int]$code; Name = $name }
    }

    function Get-PreviousCode {
        $path = 'docs/status.md'
        if (-not (Test-Path $path)) { return 0 }
        $text = Get-Content $path -Raw
        $match = [regex]::Match($text, 'versionCode\s*(\d+)')
        if ($match.Success) { return [int]$match.Groups[1].Value }
        0
    }

    $source = Read-SourceVersion
    if ($source.Name -ne $Version) {
        throw "版本不一致：-Version $Version，app/build.gradle.kts 是 $($source.Name)"
    }

    $dirty = @(& git status --porcelain 2>$null)
    if ($dirty.Count -gt 0 -and -not $AllowDirty) {
        throw "工作区不干净（$($dirty.Count) 项）；先提交源码和版本号，或仅在复验时用 -AllowDirty"
    }

    $tagName = "v$Version"
    $tagExists = @(& git tag --list $tagName 2>$null)
    if ($tagExists.Count -gt 0 -and -not $AllowExistingTag) {
        throw "tag $tagName 已存在；正常发布请先 bump 版本"
    }

    if (-not $AllowExistingTag) {
        $previousCode = Get-PreviousCode
        if ($source.Code -le $previousCode) {
            throw "versionCode $($source.Code) 不大于上一版 $previousCode；先 bump app/build.gradle.kts"
        }
    }

    $tasks = @(':core:test', ':app:testDebugUnitTest', ':app:lintDebug', ':app:assembleRelease')
    Write-Host ("release: " + ($tasks -join ' ')) -ForegroundColor Cyan
    & .\gradlew.bat @tasks --console=plain
    $code = $LASTEXITCODE
    if ($code -ne 0) {
        Write-Host "release: FAILED ($code)" -ForegroundColor Red
        exit $code
    }

    $dist = Join-Path $projectRoot 'dist'
    New-Item -ItemType Directory -Force -Path $dist | Out-Null
    $outName = "MILAN-B01-$Version-release.apk"
    $outPath = Join-Path $dist $outName
    Copy-Item -LiteralPath 'app/build/outputs/apk/release/app-release.apk' -Destination $outPath -Force

    # status.ps1 校验 build 输出与交付副本逐字节一致、证书、ABI、新鲜度、测试/lint，并返回 facts。
    $facts = & (Join-Path $PSScriptRoot 'status.ps1') -ApkPath $outPath

    $manifestDir = Join-Path $projectRoot 'docs/releases'
    New-Item -ItemType Directory -Force -Path $manifestDir | Out-Null
    $tests = $facts.Tests
    $gitLabel = "$($facts.Git.Commit)"
    if ($facts.Git.Dirty) { $gitLabel = "$gitLabel（工作区 dirty）" }
    $buildTime = $facts.Apk.BuildTime.ToString('yyyy-MM-dd HH:mm')
    $manifest = @"
# $Version 发布清单

- 版本：``$Version`` / versionCode ``$($facts.VersionCode)``
- Git（APK 构建来源）：``$gitLabel``
- 构建时间：$buildTime
- 校验时间：$($facts.VerifiedAt)
- 单测：$($tests.Passed) 通过 / $($tests.Failures) 失败 / $($tests.Errors) 错误 / $($tests.Skipped) 跳过（``:core`` $($tests.Core.Total) + ``:app`` $($tests.App.Total)）
- lint：$($facts.Lint.Errors) error / $($facts.Lint.Warnings) warning
- APK：``$($facts.Apk.Path)``，$('{0:N0}' -f $facts.Apk.Size) bytes
- 文件 SHA-256：``$($facts.Apk.Sha256)``
- V2 证书 SHA-256：``$($facts.Apk.CertSha256)``
- ABI：``$($facts.Apk.Abi)``

> 本清单由 ``tools/release.ps1`` 生成；README、status、review 只引用，不复制数字。
"@
    $manifestPath = Join-Path $manifestDir "$Version.md"
    [IO.File]::WriteAllText($manifestPath, $manifest, (New-Object System.Text.UTF8Encoding($false)))

    $shaPath = Join-Path $dist "$outName.sha256"
    [IO.File]::WriteAllText($shaPath, "$($facts.Apk.Sha256)  $outName", (New-Object System.Text.UTF8Encoding($false)))

    Write-Host "release: OK $Version" -ForegroundColor Green
    Write-Host "  APK    $($facts.Apk.Path)" -ForegroundColor Green
    Write-Host "  size   $('{0:N0}' -f $facts.Apk.Size) bytes" -ForegroundColor Green
    Write-Host "  sha256 $($facts.Apk.Sha256)" -ForegroundColor Green
    Write-Host "  cert   $($facts.Apk.CertSha256)" -ForegroundColor Green
    Write-Host "  tests  $($tests.Passed) passed / $($tests.Failures) failed" -ForegroundColor Green
    Write-Host "  lint   $($facts.Lint.Errors) error / $($facts.Lint.Warnings) warning" -ForegroundColor Green
    Write-Host ''
    Write-Host '下一步（必须同一 commit，否则 README 的 APK 链接会在 CI docs-check R3 断链）：' -ForegroundColor Yellow
    Write-Host "  git add -f docs/status.md docs/releases/$Version.md dist/$outName dist/$outName.sha256"
    Write-Host "  git commit -m 'release: $Version'"
    if (-not $tagExists) {
        Write-Host "  git tag -a v$Version -m '$Version'"
    }
}
finally {
    Pop-Location
}
