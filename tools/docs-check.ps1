#Requires -Version 7
<#
.SYNOPSIS
    文档契约检查：把 README / status 里靠人复述的事实变成可执行断言。

.DESCRIPTION
    只做机器能判定的检查，不评价文风。规则：
      R1 版本一致：docs/status.md 自动区的版本/versionCode 必须等于 app/build.gradle.kts。
      R2 禁止复述生成数字：README / AGENT / docs 根目录的 md 不得写测试计数、APK 字节数与 hash。
      R3 链接有效：所有 tracked md 的相对链接必须解析到存在的文件或目录。
      R4 ABI 一致：build.gradle 的 abiFilters 必须等于 app/src/main/jniLibs 下的 ABI 目录集合。
      R5 文档可达：docs 下非历史目录的 md 必须能从 README 沿链接到达（目录链接视为覆盖其下全部文件）。
      R6 指令预算：AGENT.md ≤ 1600 bytes / 30 行；README.md ≤ 7000 bytes。
      R7 单文档预算：非历史目录的 md ≤ 24576 bytes（防止再次出现 248 KB 的计划文档）。

    历史目录（docs/review、docs/releases、docs/archive）不参与 R2/R6/R7，只参与 R3。

.EXAMPLE
    pwsh tools/docs-check.ps1
#>
param()

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    $historyPrefixes = @('docs/review/', 'docs/releases/', 'docs/archive/')
    function Test-History([string]$p) {
        foreach ($h in $historyPrefixes) { if ($p.StartsWith($h)) { return $true } }
        return $false
    }

    $violations = [System.Collections.Generic.List[object]]::new()
    function Add-Violation([string]$rule, [string]$file, [string]$message) {
        $violations.Add([pscustomobject]@{ Rule = $rule; File = $file; Message = $message })
    }

    # 同时覆盖未跟踪但已存在的新文档：提交前就能拦住
    $mdFiles = @((git -c core.quotepath=false ls-files -z --cached --others --exclude-standard -- '*.md') -split "`0" | Where-Object { $_ -and (Test-Path -LiteralPath $_) })

    function Read-Text([string]$p) { [System.IO.File]::ReadAllText((Join-Path $projectRoot $p)) }

    # ---------- R1 版本一致 ----------
    $gradle = Read-Text 'app/build.gradle.kts'
    $versionName = [regex]::Match($gradle, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
    $versionCode = [regex]::Match($gradle, 'versionCode\s*=\s*(\d+)').Groups[1].Value
    if (-not $versionName -or -not $versionCode) {
        Add-Violation 'R1' 'app/build.gradle.kts' '读不到 versionName/versionCode'
    } else {
        $status = Read-Text 'docs/status.md'
        $auto = [regex]::Match($status, '(?s)<!-- status:auto:begin -->(.*?)<!-- status:auto:end -->')
        if (-not $auto.Success) {
            Add-Violation 'R1' 'docs/status.md' '缺少 status:auto 标记区'
        } else {
            $autoName = [regex]::Match($auto.Groups[1].Value, '`(\d+\.\d+\.\d+)`').Groups[1].Value
            $autoCode = [regex]::Match($auto.Groups[1].Value, 'versionCode\s*(\d+)').Groups[1].Value
            if ($autoName -ne $versionName) {
                Add-Violation 'R1' 'docs/status.md' "自动区版本 $autoName != build.gradle $versionName（重新跑 tools/status.ps1）"
            }
            if ($autoCode -ne $versionCode) {
                Add-Violation 'R1' 'docs/status.md' "自动区 versionCode $autoCode != build.gradle $versionCode"
            }
        }
    }

    # ---------- R2 禁止复述生成数字 ----------
    $r2Targets = @('README.md', 'AGENT.md') + @($mdFiles | Where-Object { $_ -match '^docs/[^/]+\.md$' })
    $countPattern = '\b\d{2,4}\s*(?:个\s*)?(?:tests?|通过)'
    $hashPattern = 'SHA-256[^\n]{0,40}[0-9a-fA-F]{64}'
    foreach ($f in $r2Targets) {
        if (-not (Test-Path -LiteralPath $f)) { continue }
        $text = Read-Text $f
        # status.md 的自动区由 tools/status.ps1 生成，允许出现测试数
        if ($f -eq 'docs/status.md') {
            $text = [regex]::Replace($text, '(?s)<!-- status:auto:begin -->.*?<!-- status:auto:end -->', '')
        }
        foreach ($m in [regex]::Matches($text, $countPattern)) {
            Add-Violation 'R2' $f "写死了测试计数：'$($m.Value)'（由 tools/status.ps1 生成）"
        }
        foreach ($m in [regex]::Matches($text, $hashPattern)) {
            Add-Violation 'R2' $f '写死了 APK hash（由发布清单生成）'
        }
    }

    # ---------- R3 链接有效 ----------
    $linkPattern = '\]\(([^)\s]+)(?:\s+"[^"]*")?\)'
    foreach ($f in $mdFiles) {
        if (-not (Test-Path -LiteralPath $f)) { continue }
        if (Test-History $f) { continue }   # 历史记录不回写链接
        $text = Read-Text $f
        $text = [regex]::Replace($text, '(?s)```.*?```', '')
        $text = [regex]::Replace($text, '`[^`\n]*`', '')
        foreach ($m in [regex]::Matches($text, $linkPattern)) {
            $target = $m.Groups[1].Value.Trim('<', '>')
            if ($target -match '^(https?:|mailto:|#)' -or $target -eq '') { continue }
            $pathPart = ($target -split '#')[0]
            if ($pathPart -eq '') { continue }
            $pathPart = [uri]::UnescapeDataString($pathPart)
            $resolved = Join-Path (Split-Path -Parent (Join-Path $projectRoot $f)) $pathPart
            if (-not (Test-Path -LiteralPath $resolved)) {
                Add-Violation 'R3' $f "链接指向不存在的路径：$target"
            }
        }
    }

    # ---------- R4 ABI 一致 ----------
    $abiBlock = [regex]::Match($gradle, '(?s)abiFilters[^\n]*')
    $gradleAbis = @([regex]::Matches($abiBlock.Value, '"([^"]+)"') | ForEach-Object { $_.Groups[1].Value } | Sort-Object)
    $jniRoot = Join-Path $projectRoot 'app/src/main/jniLibs'
    $dirAbis = @()
    if (Test-Path -LiteralPath $jniRoot) {
        $dirAbis = @(Get-ChildItem -LiteralPath $jniRoot -Directory | Select-Object -ExpandProperty Name | Sort-Object)
    }
    if (($gradleAbis -join ',') -ne ($dirAbis -join ',')) {
        Add-Violation 'R4' 'app/build.gradle.kts' "abiFilters [$($gradleAbis -join ',')] != jniLibs [$($dirAbis -join ',')]"
    }

    # ---------- R5 文档可达 ----------
    $reachable = [System.Collections.Generic.HashSet[string]]::new()
    $queue = [System.Collections.Generic.Queue[string]]::new()
    $queue.Enqueue('README.md')
    [void]$reachable.Add('README.md')
    while ($queue.Count -gt 0) {
        $cur = $queue.Dequeue()
        if (-not (Test-Path -LiteralPath $cur)) { continue }
        $text = [regex]::Replace((Read-Text $cur), '(?s)```.*?```', '')
        foreach ($m in [regex]::Matches($text, $linkPattern)) {
            $target = $m.Groups[1].Value.Trim('<', '>')
            if ($target -match '^(https?:|mailto:|#)') { continue }
            $pathPart = ($target -split '#')[0]
            if ($pathPart -eq '') { continue }
            $pathPart = [uri]::UnescapeDataString($pathPart)
            $full = [System.IO.Path]::GetFullPath((Join-Path (Split-Path -Parent (Join-Path $projectRoot $cur)) $pathPart))
            $rel = [System.IO.Path]::GetRelativePath($projectRoot, $full).Replace('\', '/').TrimEnd('/')
            if (Test-Path -LiteralPath $full -PathType Container) {
                foreach ($sub in $mdFiles | Where-Object { $_.StartsWith("$rel/") }) {
                    if ($reachable.Add($sub)) { $queue.Enqueue($sub) }
                }
            } elseif (Test-Path -LiteralPath $full -PathType Leaf) {
                if ($rel.EndsWith('.md') -and $reachable.Add($rel)) { $queue.Enqueue($rel) }
            }
        }
    }
    foreach ($f in $mdFiles) {
        if (-not $f.StartsWith('docs/')) { continue }
        if (Test-History $f) { continue }
        if (-not $reachable.Contains($f)) {
            Add-Violation 'R5' $f '无法从 README 到达（没有入口链接）'
        }
    }

    # ---------- R6 指令预算 ----------
    foreach ($budget in @(@{ File = 'AGENT.md'; Bytes = 1600; Lines = 30 }, @{ File = 'README.md'; Bytes = 7000; Lines = 200 })) {
        if (-not (Test-Path -LiteralPath $budget.File)) { continue }
        $item = Get-Item -LiteralPath $budget.File
        $lineCount = (Get-Content -LiteralPath $budget.File).Count
        if ($item.Length -gt $budget.Bytes) {
            Add-Violation 'R6' $budget.File "$($item.Length) bytes > 预算 $($budget.Bytes) bytes"
        }
        if ($lineCount -gt $budget.Lines) {
            Add-Violation 'R6' $budget.File "$lineCount 行 > 预算 $($budget.Lines) 行"
        }
    }

    # ---------- R7 单文档预算 ----------
    foreach ($f in $mdFiles) {
        if (Test-History $f) { continue }
        $len = (Get-Item -LiteralPath $f).Length
        if ($len -gt 24576) {
            Add-Violation 'R7' $f "$len bytes > 24576 bytes（拆成规格或移入历史目录）"
        }
    }

    # ---------- 输出 ----------
    if ($violations.Count -eq 0) {
        Write-Host "docs-check: OK（$($mdFiles.Count) 个 md，R1-R7 全通过）" -ForegroundColor Green
        exit 0
    }
    Write-Host "docs-check: $($violations.Count) 处违规" -ForegroundColor Red
    $violations | Group-Object Rule | Sort-Object Name | ForEach-Object {
        Write-Host "`n[$($_.Name)] $($_.Count) 处" -ForegroundColor Yellow
        $_.Group | ForEach-Object { Write-Host "  $($_.File): $($_.Message)" }
    }
    exit 1
}
finally {
    Pop-Location
}
