param(
    [string]$JdkPath = $env:JAVA_HOME,
    [switch]$VerifyUi,
    [switch]$Smoke
)

$ErrorActionPreference = 'Stop'
$protoDir = $PSScriptRoot
$repoRoot = Split-Path -Parent (Split-Path -Parent $protoDir)
$output = Join-Path $repoRoot 'out\vulkan-prototype'
$deps = Join-Path $output 'lwjgl-3.3.6'
$classes = Join-Path $output 'classes'

if (-not $JdkPath) {
    $javaDir = Join-Path $env:ProgramFiles 'Java'
    if (Test-Path -LiteralPath $javaDir) {
        $jdk = Get-ChildItem -LiteralPath $javaDir -Directory | Where-Object { $_.Name -like 'jdk1.8*' } | Sort-Object Name -Descending | Select-Object -First 1
        if ($jdk) { $JdkPath = $jdk.FullName }
    }
}
$javac = if ($JdkPath) { Join-Path $JdkPath 'bin\javac.exe' } else { (Get-Command javac).Source }
$java = Join-Path (Split-Path -Parent $javac) 'java.exe'
if (-not (Test-Path -LiteralPath $javac)) { throw 'JDK 8+ not found. Supply -JdkPath.' }

New-Item -ItemType Directory -Force $classes | Out-Null
$sources = @()
$sources += Get-ChildItem -LiteralPath (Join-Path $repoRoot 'src\cn\sux1ng\client\render\ui') -Filter '*.java' | ForEach-Object { $_.FullName }
$sources += Get-ChildItem -LiteralPath (Join-Path $protoDir 'src') -Filter '*.java' | ForEach-Object { $_.FullName }

$cp = (Join-Path $deps '*')
& $javac -encoding UTF-8 -source 8 -target 8 -cp $cp -d $classes $sources
if ($LASTEXITCODE -ne 0) { throw 'Vulkan UI compilation failed.' }

$runArgs = @()
if ($VerifyUi) { $runArgs += '--verify-ui' }
if ($Smoke) { $runArgs += '--smoke' }

Push-Location -LiteralPath $protoDir
try {
    & $java '-Dorg.lwjgl.system.stackSize=512' -cp "$classes;$cp" VulkanUiShowcase @runArgs
    if ($LASTEXITCODE -ne 0) { throw "VulkanUiShowcase exited with code $LASTEXITCODE" }
} finally {
    Pop-Location
}
