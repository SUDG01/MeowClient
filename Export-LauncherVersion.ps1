<#
.SYNOPSIS
    Builds and exports a launcher-ready MeowClient (Vulkan / LWJGL 3.3.6) version package
    for PCL2, HMCL, Prism Launcher, or the official Minecraft Launcher.
.DESCRIPTION
    1. Compiles src/ with JDK 8 (pure LWJGL 3.3.6 + GLFW + Vulkan + Shaderc, zero LWJGL 2).
    2. Packages MeowClient.jar containing all compiled classes AND all resources/
       (vanilla assets, Mystbloom 1-6K sprites, Valorant WAVs, Clove hands, Kitasan Black wallpapers).
    3. Generates a clean Vulkan-ready MeowClient.json with LWJGL 3.3.6 libraries (no LWJGL 2 conflict,
       no downloads.client hash that could cause launchers to overwrite your custom JAR).
    4. Optionally deploys directly into your .minecraft directory (-MinecraftDir "F:\.minecraft"),
       pre-populating the 7 LWJGL 3.3.6 jars into libraries\ so it launches offline immediately.
.EXAMPLE
    .\Export-LauncherVersion.ps1
    .\Export-LauncherVersion.ps1 -MinecraftDir "F:\.minecraft"
#>
param(
    [string]$VersionName = 'MeowClient',
    [string]$JdkPath = $env:JAVA_HOME,
    [string]$OutputDir = '',
    [string]$MinecraftDir = '',
    [switch]$SkipCompile
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot

if (-not $JdkPath) {
    $javaDir = Join-Path $env:ProgramFiles 'Java'
    if (Test-Path -LiteralPath $javaDir) {
        $jdk = Get-ChildItem -LiteralPath $javaDir -Directory |
            Where-Object { $_.Name -like 'jdk1.8*' } | Sort-Object Name -Descending | Select-Object -First 1
        if ($jdk) { $JdkPath = $jdk.FullName }
    }
}
$javac = if ($JdkPath) { Join-Path $JdkPath 'bin\javac.exe' } else { (Get-Command javac).Source }
$jarExe = if ($JdkPath) { Join-Path $JdkPath 'bin\jar.exe' } else { (Get-Command jar).Source }
if (-not (Test-Path -LiteralPath $javac)) { throw 'JDK 8 javac.exe not found. Pass -JdkPath.' }
if (-not (Test-Path -LiteralPath $jarExe)) { throw 'JDK 8 jar.exe not found. Pass -JdkPath.' }

if (-not $OutputDir) { $OutputDir = Join-Path $root 'out\export' }
$verDir = Join-Path $OutputDir $VersionName
$stageDir = Join-Path $OutputDir '_stage'
$libsOutDir = Join-Path $OutputDir 'libraries'
New-Item -ItemType Directory -Force $verDir | Out-Null

# 1. Compile src/ cleanly into staging directory
if (-not $SkipCompile) {
    if (Test-Path -LiteralPath $stageDir) { Remove-Item -Recurse -Force $stageDir }
    New-Item -ItemType Directory -Force $stageDir | Out-Null

    Write-Host "[MeowExport] Compiling src/ with JDK 8..."
    $srcList = Join-Path $OutputDir 'sources.txt'
    $files = @(Get-ChildItem -LiteralPath (Join-Path $root 'src') -Recurse -Filter '*.java' |
        ForEach-Object { '"' + $_.FullName.Replace('\', '/') + '"' })
    [System.IO.File]::WriteAllLines($srcList, [string[]]$files, (New-Object System.Text.UTF8Encoding($false)))

    $libCp = Join-Path $root 'lib\*'
    & $javac -encoding UTF-8 -source 8 -target 8 -cp $libCp -d $stageDir ('@' + $srcList)
    if ($LASTEXITCODE -ne 0) { throw 'Compilation failed.' }

    Write-Host "[MeowExport] Copying resources/ (assets, wallpapers, sprites, audio)..."
    Copy-Item -Path (Join-Path $root 'resources\*') -Destination $stageDir -Recurse -Force
}

# 2. Package VersionName.jar
$jarPath = Join-Path $verDir ($VersionName + '.jar')
if (Test-Path -LiteralPath $jarPath) { Remove-Item -Force $jarPath }
Write-Host "[MeowExport] Packaging $jarPath..."
& $jarExe cf $jarPath -C $stageDir .
if ($LASTEXITCODE -ne 0) { throw 'jar packaging failed.' }

# 3. Compute exact hashes for LWJGL 3.3.6 JARs from lib/ and mirror offline copy
$lwjglDefs = @(
    @{ file = 'lwjgl-3.3.6.jar';                         name = 'org.lwjgl:lwjgl:3.3.6';                         path = 'org/lwjgl/lwjgl/3.3.6/lwjgl-3.3.6.jar';                         winOnly = $false },
    @{ file = 'lwjgl-3.3.6-natives-windows.jar';         name = 'org.lwjgl:lwjgl:3.3.6:natives-windows';         path = 'org/lwjgl/lwjgl/3.3.6/lwjgl-3.3.6-natives-windows.jar';         winOnly = $true  },
    @{ file = 'lwjgl-glfw-3.3.6.jar';                    name = 'org.lwjgl:lwjgl-glfw:3.3.6';                    path = 'org/lwjgl/lwjgl-glfw/3.3.6/lwjgl-glfw-3.3.6.jar';               winOnly = $false },
    @{ file = 'lwjgl-glfw-3.3.6-natives-windows.jar';    name = 'org.lwjgl:lwjgl-glfw:3.3.6:natives-windows';    path = 'org/lwjgl/lwjgl-glfw/3.3.6/lwjgl-glfw-3.3.6-natives-windows.jar'; winOnly = $true  },
    @{ file = 'lwjgl-vulkan-3.3.6.jar';                  name = 'org.lwjgl:lwjgl-vulkan:3.3.6';                  path = 'org/lwjgl/lwjgl-vulkan/3.3.6/lwjgl-vulkan-3.3.6.jar';           winOnly = $false },
    @{ file = 'lwjgl-shaderc-3.3.6.jar';                 name = 'org.lwjgl:lwjgl-shaderc:3.3.6';                 path = 'org/lwjgl/lwjgl-shaderc/3.3.6/lwjgl-shaderc-3.3.6.jar';         winOnly = $false },
    @{ file = 'lwjgl-shaderc-3.3.6-natives-windows.jar'; name = 'org.lwjgl:lwjgl-shaderc:3.3.6:natives-windows'; path = 'org/lwjgl/lwjgl-shaderc/3.3.6/lwjgl-shaderc-3.3.6-natives-windows.jar'; winOnly = $true }
)

$lwjglJsonEntries = New-Object System.Collections.Generic.List[object]
foreach ($d in $lwjglDefs) {
    $srcJar = Join-Path (Join-Path $root 'lib') $d.file
    if (-not (Test-Path -LiteralPath $srcJar)) { throw "Missing required LWJGL 3.3.6 library: $srcJar" }
    $fi = Get-Item -LiteralPath $srcJar
    $sha1 = (Get-FileHash -Algorithm SHA1 -LiteralPath $srcJar).Hash.ToLowerInvariant()

    # Copy into out/export/libraries/ for optional offline installation
    $mirrorTarget = Join-Path $libsOutDir ($d.path.Replace('/', '\'))
    New-Item -ItemType Directory -Force (Split-Path -Parent $mirrorTarget) | Out-Null
    Copy-Item -LiteralPath $srcJar -Destination $mirrorTarget -Force

    $entry = [ordered]@{
        downloads = [ordered]@{
            artifact = [ordered]@{
                path = $d.path
                sha1 = $sha1
                size = [int64]$fi.Length
                url  = 'https://repo1.maven.org/maven2/' + $d.path
            }
        }
        name = $d.name
    }
    if ($d.winOnly) {
        $entry['rules'] = @(
            [ordered]@{
                action = 'allow'
                os     = [ordered]@{ name = 'windows' }
            }
        )
    }
    $lwjglJsonEntries.Add($entry)
}

# 4. Build clean Vulkan-ready VersionName.json based on 1.8.8 libraries (stripping all LWJGL 2 & downloads.client)
$baseJsonPath = Join-Path $root 'jars\versions\1.8.8\1.8.8.json'
$baseJson = Get-Content -LiteralPath $baseJsonPath -Raw -Encoding UTF8 | ConvertFrom-Json

$filteredLibs = New-Object System.Collections.Generic.List[object]
foreach ($lib in $baseJson.libraries) {
    $n = [string]$lib.name
    if ($n -like 'org.lwjgl.lwjgl:*') { continue }            # Remove all legacy LWJGL 2.9.x
    if ($n -like 'com.paulscode:librarylwjglopenal:*') { continue } # SoundManager uses pure JavaSound
    $filteredLibs.Add($lib)
}
foreach ($lw in $lwjglJsonEntries) {
    $filteredLibs.Add($lw)
}

$outJsonObj = [ordered]@{
    assetIndex             = $baseJson.assetIndex
    assets                 = '1.8'
    complianceLevel        = 0
    id                     = $VersionName
    javaVersion            = [ordered]@{
        component    = 'jre-legacy'
        majorVersion = 8
    }
    libraries              = $filteredLibs
    logging                = $baseJson.logging
    mainClass              = 'net.minecraft.client.main.Main'
    minecraftArguments     = '--username ${auth_player_name} --version ${version_name} --gameDir ${game_directory} --assetsDir ${assets_root} --assetIndex ${assets_index_name} --uuid ${auth_uuid} --accessToken ${auth_access_token} --userProperties ${user_properties} --userType ${user_type}'
    minimumLauncherVersion = 14
    releaseTime            = '2015-07-27T18:31:28+08:00'
    time                   = (Get-Date -Format 'yyyy-MM-ddTHH:mm:ssK')
    type                   = 'release'
    clientVersion          = '1.8.8'
}

$jsonPath = Join-Path $verDir ($VersionName + '.json')
$jsonText = $outJsonObj | ConvertTo-Json -Depth 12
[System.IO.File]::WriteAllText($jsonPath, $jsonText, (New-Object System.Text.UTF8Encoding($false)))

Write-Host "[MeowExport] Exported successfully:"
Write-Host "  JAR : $jarPath ($([math]::Round((Get-Item $jarPath).Length / 1MB, 2)) MB)"
Write-Host "  JSON: $jsonPath"
Write-Host "  LIBS: $libsOutDir (7 offline LWJGL 3.3.6 jars)"

# 5. Optional one-click deploy into user's .minecraft directory (e.g., F:\.minecraft)
if ($MinecraftDir) {
    $mcVerDir = Join-Path (Join-Path $MinecraftDir 'versions') $VersionName
    $mcLibDir = Join-Path $MinecraftDir 'libraries'
    New-Item -ItemType Directory -Force $mcVerDir | Out-Null
    Copy-Item -LiteralPath $jarPath  -Destination (Join-Path $mcVerDir ($VersionName + '.jar'))  -Force
    Copy-Item -LiteralPath $jsonPath -Destination (Join-Path $mcVerDir ($VersionName + '.json')) -Force
    foreach ($d in $lwjglDefs) {
        $srcJar = Join-Path (Join-Path $root 'lib') $d.file
        $dstJar = Join-Path $mcLibDir ($d.path.Replace('/', '\'))
        New-Item -ItemType Directory -Force (Split-Path -Parent $dstJar) | Out-Null
        Copy-Item -LiteralPath $srcJar -Destination $dstJar -Force
    }
    Write-Host "[MeowExport] Deployed directly into $MinecraftDir!"
    Write-Host "  -> $mcVerDir\$VersionName.jar"
    Write-Host "  -> $mcVerDir\$VersionName.json"
    Write-Host "  -> $mcLibDir\org\lwjgl\... (7 LWJGL 3.3.6 jars)"
}
