#Requires -Version 7
<#
.SYNOPSIS
    本地提交门禁：单测 + lint，一条命令跑完。

.DESCRIPTION
    只回答“能不能提交”，不构建 release、不修改 docs/status。
    测试 failure/error 或 lint warning 都会非 0 退出；发布构建由 release.ps1 负责。

.EXAMPLE
    pwsh tools/verify.ps1
    pwsh tools/verify.ps1 -SkipLint
#>
param(
    [switch]$SkipLint
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    Write-Host 'verify: docs-check（版本/ABI/链接/文档预算）' -ForegroundColor Cyan
    & pwsh -NoProfile -File (Join-Path $PSScriptRoot 'docs-check.ps1')
    if ($LASTEXITCODE -ne 0) {
        Write-Host 'verify: FAILED (docs-check)' -ForegroundColor Red
        exit $LASTEXITCODE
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
            Detail   = @($issues | Where-Object { $_.severity -in @('Error', 'Fatal', 'Warning') } |
                ForEach-Object { "$($_.severity) $($_.id) @ $($_.location.file):$($_.location.line) — $($_.message)" })
        }
    }

    # 13.9GB 机器上一次 gradle 调用串起静态检查与单测会触发 daemon metaspace OOM；
    # 拆成两批顺序执行：第一批静态检查，第二批测试（+lint），每批后立即检查退出码。
    $staticTasks = @('ktlintCheck', ':core:detektMain', ':app:detektDebug')
    $testTasks = @(':core:test', ':app:testDebugUnitTest')
    if (-not $SkipLint) { $testTasks += ':app:lintDebug' }

    Write-Host ("verify: " + ($staticTasks -join ' ')) -ForegroundColor Cyan
    & .\gradlew.bat @staticTasks --console=plain
    $code = $LASTEXITCODE
    if ($code -ne 0) {
        Write-Host "verify: FAILED ($code)" -ForegroundColor Red
        exit $code
    }

    Write-Host ("verify: " + ($testTasks -join ' ')) -ForegroundColor Cyan
    & .\gradlew.bat @testTasks --console=plain
    $code = $LASTEXITCODE
    if ($code -ne 0) {
        Write-Host "verify: FAILED ($code)" -ForegroundColor Red
        exit $code
    }

    $coreTests = Read-TestResults 'core/build/test-results/test'
    $appTests = Read-TestResults 'app/build/test-results/testDebugUnitTest'
    if ($coreTests.Total -eq 0 -or $appTests.Total -eq 0) {
        throw "verify: 测试结果为 0（core=$($coreTests.Total), app=$($appTests.Total)），门禁无效"
    }
    $failures = $coreTests.Failures + $appTests.Failures + $coreTests.Errors + $appTests.Errors
    if ($failures -gt 0) {
        throw "verify: 测试未全通过（failures=$($coreTests.Failures + $appTests.Failures), errors=$($coreTests.Errors + $appTests.Errors)）"
    }

    if (-not $SkipLint) {
        $lint = Read-Lint
        if ($lint.Errors -gt 0 -or $lint.Warnings -gt 0) {
            $lint.Detail | ForEach-Object { Write-Host "  $_" -ForegroundColor Yellow }
            throw "verify: lint 未通过（$($lint.Errors) error / $($lint.Warnings) warning）"
        }
    }

    Write-Host "verify: OK（core $($coreTests.Total) + app $($appTests.Total) = $($coreTests.Total + $appTests.Total) tests）" -ForegroundColor Green
}
finally {
    Pop-Location
}
