<#
.SYNOPSIS
    Converts any local 1080p/4K MP4 video (dark-screen kill banner or green-screen FPS hand overlay)
    into a transparent RGBA Vulkan sprite sheet for MeowClient using built-in Windows Media Foundation.
.EXAMPLE
    # Convert a local 1080p dark-screen kill icon clip (1.0s to 3.1s) into a 6x6 Mystbloom sprite sheet:
    .\tools\Extract-VideoSprites.ps1 -Mode dark -InputVideo C:\videos\mystbloom_1080p.mp4 -OutputPng jars\MeowClient\killeffects\mystbloom\pink_5.png -StartSec 9.17 -EndSec 11.02

    # Convert a local 1080p green-screen FPS hand clip (1.1s to 5.1s) into a 6x5 Clove inspect sheet:
    .\tools\Extract-VideoSprites.ps1 -Mode green -InputVideo C:\videos\clove_1080p.mp4 -OutputPng jars\MeowClient\handoverlay\clove\inspect.png -StartSec 1.1 -EndSec 5.15 -Cols 6 -Rows 5
#>
param(
    [Parameter(Mandatory=$true)][ValidateSet('dark','green','scan-dark','scan-green')][string]$Mode,
    [Parameter(Mandatory=$true)][string]$InputVideo,
    [string]$OutputPng = '',
    [double]$StartSec = 0.0,
    [double]$EndSec = 2.0,
    [int]$Cols = 6,
    [int]$Rows = 6,
    [int]$CellWidth = 160,
    [int]$CellHeight = 160,
    [int]$CropSize = 480
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$csPath = Join-Path $PSScriptRoot 'MfVideoExtract.cs'
$exeDir = Join-Path $root 'out\tools'
New-Item -ItemType Directory -Force $exeDir | Out-Null
$exePath = Join-Path $exeDir 'MfVideoExtract.exe'

$csc = 'C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe'
if (-not (Test-Path -LiteralPath $csc)) { throw "C# compiler not found at $csc" }
if (-not (Test-Path -LiteralPath $exePath) -or (Get-Item $csPath).LastWriteTimeUtc -gt (Get-Item $exePath).LastWriteTimeUtc) {
    Write-Host '[MeowTools] Compiling MfVideoExtract.cs...'
    & $csc /nologo /optimize /r:System.Drawing.dll "/out:$exePath" $csPath
    if ($LASTEXITCODE -ne 0) { throw 'Compilation failed.' }
}

switch ($Mode) {
    'scan-dark'  { & $exePath scan-dark $InputVideo }
    'scan-green' { & $exePath scan-green $InputVideo }
    'dark' {
        if (-not $OutputPng) { throw '-OutputPng is required for dark mode' }
        & $exePath sheet-dark $InputVideo $OutputPng $StartSec $EndSec $Cols $Rows $CellWidth $CropSize
    }
    'green' {
        if (-not $OutputPng) { throw '-OutputPng is required for green mode' }
        if ($CellWidth -eq 160 -and $CellHeight -eq 160) { $CellWidth = 640; $CellHeight = 360 }
        & $exePath sheet-green $InputVideo $OutputPng $StartSec $EndSec $Cols $Rows $CellWidth $CellHeight
    }
}
if ($LASTEXITCODE -ne 0) { throw "MfVideoExtract failed with code $LASTEXITCODE" }
