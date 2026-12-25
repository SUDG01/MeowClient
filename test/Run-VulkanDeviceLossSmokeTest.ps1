# Supply a disposable game directory with the settings and resource packs to exercise.
# Build the tests first with .\test\Run-R6Checks.ps1, or specify another compiled directory.
param(
    [Parameter(Mandatory = $true)]
    [string]$GameDirectory,
    [Parameter(Mandatory = $true, ParameterSetName = 'Validation')]
    [string]$ValidationLayerPath,
    [Parameter(Mandatory = $true, ParameterSetName = 'Native')]
    [switch]$Native,
    [switch]$Rejoin,
    [string]$BuildDirectory = 'out\r6-checks',
    [string]$ClientJar,
    [string]$NativePath = 'jars\versions\1.8.8\1.8.8-natives'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$resolveInputPath = {
    param([string]$Path)
    $candidate = if ([System.IO.Path]::IsPathRooted($Path)) { $Path } else { Join-Path $root $Path }
    if (-not (Test-Path -LiteralPath $candidate)) { throw "Required test input is missing: $candidate" }
    [System.IO.Path]::GetFullPath($candidate)
}
$build = & $resolveInputPath $BuildDirectory
$game = & $resolveInputPath $GameDirectory
$natives = & $resolveInputPath $NativePath
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { (Get-Command java).Source }
$classpath = "$build;$root\lib\*;$root\resources"
if ($ClientJar) {
    $jar = & $resolveInputPath $ClientJar
    $classpath = "$jar;$classpath"
}

$overrides = @{}
$prefix = ''
if ($Native) {
    # Keep the driver's default implicit layers and handle allocation behavior.
    $prefix = 'Native-'
} else {
    $settings = Join-Path $build 'validation'
    New-Item -ItemType Directory -Force -Path $settings | Out-Null
    Set-Content -LiteralPath (Join-Path $settings 'vk_layer_settings.txt') -Value 'khronos_validation.validate_sync = true' -Encoding ascii
    $overrides = @{
        VK_LAYER_PATH = & $resolveInputPath $ValidationLayerPath
        VK_LAYER_SETTINGS_PATH = $settings
        VK_LOADER_DEBUG = 'layer'
        VK_INSTANCE_LAYERS = 'VK_LAYER_KHRONOS_validation'
        VK_LOADER_LAYERS_DISABLE = '~implicit~'
    }
}
$saved = @{}
Push-Location -LiteralPath (Join-Path $root 'jars')
try {
    foreach ($key in $overrides.Keys) {
        $saved[$key] = [Environment]::GetEnvironmentVariable($key)
        [Environment]::SetEnvironmentVariable($key, $overrides[$key])
    }
    foreach ($test in @('VulkanFrameRegressionTest', 'VulkanDeviceLossSmokeTest')) {
        $log = Join-Path $build "$prefix$test.log"
        & $java "-Djava.library.path=$natives" '-Dorg.lwjgl.system.stackSize=256' "-Dmeow.test.gameDir=$game" "-Dmeow.test.rejoin=$($Rejoin.IsPresent)" -Xmx3G -cp $classpath $test *> $log
        $code = $LASTEXITCODE
        if (-not $Native -and -not (Select-String -LiteralPath $log -Pattern 'Insert(ed)? (instance|device) layer.*VK_LAYER_KHRONOS_validation' -Quiet)) {
            throw "Validation layer did not load. See $log"
        }
        $errors = @(Select-String -LiteralPath $log -Pattern 'Validation Error:|Vulkan error in|VK_ERROR_DEVICE_LOST')
        if ($errors.Count -gt 0) {
            throw "$test reported $($errors.Count) errors. See $log"
        }
        $pass = Select-String -LiteralPath $log -Pattern "^PASS $test\b"
        if ($code -ne 0 -or -not $pass) { throw "$test did not finish successfully (exit $code). See $log" }
        $pass.Line
    }
} finally {
    Pop-Location
    foreach ($key in $saved.Keys) { [Environment]::SetEnvironmentVariable($key, $saved[$key]) }
}
