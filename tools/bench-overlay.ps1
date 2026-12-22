param(
    [int]$Keys = 300,
    [int]$Iterations = 200000
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$classes = Join-Path $root 'app\build\intermediates\built_in_kotlinc\debug\compileDebugKotlin\classes'
$out = Join-Path $root 'build\bench-overlay'
$gradleHome = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path $env:USERPROFILE '.gradle' }
$stdlib = Get-ChildItem (Join-Path $gradleHome 'caches\modules-2\files-2.1\org.jetbrains.kotlin\kotlin-stdlib') -Recurse -Filter 'kotlin-stdlib-*.jar' -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -notmatch 'sources|javadoc' } |
    Sort-Object FullName -Descending |
    Select-Object -First 1 -ExpandProperty FullName
if (-not $stdlib) { throw "kotlin-stdlib jar not found under $gradleHome; run '.\gradlew.bat :app:compileDebugKotlin' once first" }

if (-not (Test-Path (Join-Path $classes 'com\milan\b01\data\SignalOverlay.class'))) {
    Push-Location $root
    try {
        & .\gradlew.bat :app:compileDebugKotlin --console=plain
        if ($LASTEXITCODE -ne 0) { throw "compileDebugKotlin failed: $LASTEXITCODE" }
    } finally {
        Pop-Location
    }
}

New-Item -ItemType Directory -Force -Path $out | Out-Null
& 'C:\tools\jdk17\bin\javac.exe' -cp "$classes;$stdlib" -d $out (Join-Path $root 'tools\bench\SignalOverlayBench.java')
if ($LASTEXITCODE -ne 0) { throw "javac failed: $LASTEXITCODE" }

& 'C:\tools\jdk17\bin\java.exe' -cp "$out;$classes;$stdlib" SignalOverlayBench $Keys $Iterations
if ($LASTEXITCODE -ne 0) { throw "benchmark failed: $LASTEXITCODE" }
