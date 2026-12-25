param(
    [string]$JdkPath = $env:JAVA_HOME,
    [switch]$SkipCompile,
    [string[]]$GameArgs = @()
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
if (-not $JdkPath) {
    $javaDir = Join-Path $env:ProgramFiles 'Java'
    if (Test-Path -LiteralPath $javaDir) {
        $jdk = Get-ChildItem -LiteralPath $javaDir -Directory | Where-Object { $_.Name -like 'jdk1.8*' } | Sort-Object Name -Descending | Select-Object -First 1
        if ($jdk) { $JdkPath = $jdk.FullName }
    }
}
$javac = if ($JdkPath) { Join-Path $JdkPath 'bin\javac.exe' } else { (Get-Command javac).Source }
$java  = Join-Path (Split-Path -Parent $javac) 'java.exe'
if (-not (Test-Path -LiteralPath $java)) { throw 'JDK 8 not found. Supply -JdkPath.' }

$outDir = Join-Path $root 'out\vk-client'
New-Item -ItemType Directory -Force $outDir | Out-Null
$libs = Join-Path $root 'lib\*'
$res  = Join-Path $root 'resources'

if (-not $SkipCompile) {
    Write-Host '[MeowVulkan] Compiling MeowClient + MC 1.8.9 (pure LWJGL 3.3.6 + Vulkan)...'
    $srcList = Join-Path $outDir 'sources.txt'
    $files = @(Get-ChildItem -LiteralPath (Join-Path $root 'src') -Recurse -Filter '*.java' | ForEach-Object { '"' + $_.FullName.Replace('\', '/') + '"' })
    $files += ('"' + (Join-Path $root 'test\Start.java').Replace('\', '/') + '"')
    [System.IO.File]::WriteAllLines($srcList, [string[]]$files, (New-Object System.Text.UTF8Encoding($false)))
    & $javac -encoding UTF-8 -source 8 -target 8 -cp $libs -d $outDir ('@' + $srcList)
    if ($LASTEXITCODE -ne 0) { throw 'Compilation failed.' }
}

$cp = "$outDir;$libs;$res"
$jarsDir = Join-Path $root 'jars'
Push-Location -LiteralPath $jarsDir
try {
    Write-Host '[MeowVulkan] Launching MeowClient directly on Vulkan...'
    & $java -Xmx2G -Xms512M -XX:+UseG1GC '-Dorg.lwjgl.system.stackSize=256' -cp $cp Start @GameArgs
    if ($LASTEXITCODE -ne 0) { throw "Client exited with code $LASTEXITCODE" }
} finally {
    Pop-Location
}
