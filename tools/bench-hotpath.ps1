param(
    [int]$Keys = 300,
    [int]$EnergyIterations = 20000,
    [int]$FrameIterations = 50000
)

# 热路径 JVM 微基准：EnergyParser.parse 与首页车窗/哨兵聚合取值。
# 先确保 :app:compileDebugKotlin 与 :core:compileKotlin 是最新的，再编译运行 tools/bench/HotPathBench.java。
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$appClasses = Join-Path $root 'app\build\intermediates\built_in_kotlinc\debug\compileDebugKotlin\classes'
$coreClasses = Join-Path $root 'core\build\classes\kotlin\main'
$out = Join-Path $root 'build\bench-hotpath'
$gradleHome = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path $env:USERPROFILE '.gradle' }

function Find-Jar([string]$modulePath, [string]$pattern) {
    $dir = Join-Path $gradleHome "caches\modules-2\files-2.1\$modulePath"
    $jar = Get-ChildItem $dir -Recurse -Filter $pattern -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc' } |
        Sort-Object FullName -Descending |
        Select-Object -First 1 -ExpandProperty FullName
    if (-not $jar) { throw "找不到 $pattern（$modulePath）；先跑一次 gradle 依赖解析" }
    $jar
}

$stdlib = Find-Jar 'org.jetbrains.kotlin\kotlin-stdlib' 'kotlin-stdlib-*.jar'
$json = Find-Jar 'org.json\json' 'json-*.jar'

$needCompile = -not (Test-Path (Join-Path $appClasses 'com\milan\b01\data\VehicleStatus.class')) -or
    -not (Test-Path (Join-Path $coreClasses 'com\milan\b01\data\EnergyReport.class'))
if ($needCompile) {
    Push-Location $root
    try {
        & .\gradlew.bat :core:compileKotlin :app:compileDebugKotlin --console=plain
        if ($LASTEXITCODE -ne 0) { throw "compile failed: $LASTEXITCODE" }
    } finally {
        Pop-Location
    }
}

New-Item -ItemType Directory -Force -Path $out | Out-Null
$cp = "$appClasses;$coreClasses;$stdlib;$json"
& 'C:\tools\jdk17\bin\javac.exe' -cp $cp -d $out (Join-Path $root 'tools\bench\HotPathBench.java')
if ($LASTEXITCODE -ne 0) { throw "javac failed: $LASTEXITCODE" }

& 'C:\tools\jdk17\bin\java.exe' -cp "$out;$cp" HotPathBench $Keys $EnergyIterations $FrameIterations
if ($LASTEXITCODE -ne 0) { throw "benchmark failed: $LASTEXITCODE" }