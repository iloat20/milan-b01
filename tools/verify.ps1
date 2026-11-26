#Requires -Version 7
<#
.SYNOPSIS
    本地门禁：单测 + lint + 边界规则，一条命令跑完。

.DESCRIPTION
    仓库没有 CI，也没有 androidTest：这个脚本就是"提交前 3 分钟知道有没有把边界弄坏"。
    任一步失败即以非 0 退出，便于在 pre-commit / 手动流程里直接使用。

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
    $tasks = @(':core:test', ':app:testDebugUnitTest')
    if (-not $SkipLint) { $tasks += ':app:lintDebug' }

    Write-Host ("verify: " + ($tasks -join ' ')) -ForegroundColor Cyan
    & .\gradlew.bat @tasks --console=plain
    $code = $LASTEXITCODE
    if ($code -ne 0) {
        Write-Host "verify: FAILED ($code)" -ForegroundColor Red
        exit $code
    }

    # 状态表只从真实产物生成，避免 README/status 手写数字再次漂移。
    & (Join-Path $PSScriptRoot 'status.ps1')

    Write-Host 'verify: OK' -ForegroundColor Green
}
finally {
    Pop-Location
}
