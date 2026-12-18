# Builds the Windows distribution of HisabX with jpackage (bundled Java runtime, no JDK needed on the target PC).
#   dist\HisabX\HisabX.exe          portable app folder (double-click HisabX.exe)
#   dist\HisabX-<version>-portable.zip   zipped portable folder
#   dist\HisabX-<version>.exe       Windows installer (Start Menu + Desktop shortcuts, uninstaller)
#
# Usage:  powershell -ExecutionPolicy Bypass -File packaging\build-windows.ps1
#         add -SkipTests to skip the test suite, -PortableOnly to skip the installer.
param(
    [string]$Version = "1.0.0",
    [switch]$SkipTests,
    [switch]$PortableOnly
)
$ErrorActionPreference = "Stop"

$proj = Split-Path -Parent $PSScriptRoot
Set-Location $proj
$dist = Join-Path $proj "dist"
$jpDir = Join-Path $proj "target\jpackage"
$inputDir = Join-Path $jpDir "input"
$ico = Join-Path $PSScriptRoot "hisabx.ico"

# ---------------------------------------------------------------- 1. locate a JDK 21 with jpackage
function Find-Jdk {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
    $candidates += (Get-ChildItem "C:\Program Files\Java" -Directory -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })
    $candidates += (Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })
    foreach ($c in $candidates) {
        if ($c -and (Test-Path (Join-Path $c "bin\jpackage.exe"))) { return $c }
    }
    throw "No JDK with jpackage.exe found. Install JDK 21 and set JAVA_HOME."
}
$jdk = Find-Jdk
$jpackage = Join-Path $jdk "bin\jpackage.exe"
$env:JAVA_HOME = $jdk
Write-Host "JDK: $jdk"

# ---------------------------------------------------------------- 2. build the app + collect runtime jars
Write-Host "`n[1/4] Building HisabX..."
$mvnArgs = @("-q", "package", "dependency:copy-dependencies", "-DincludeScope=runtime", "-DoutputDirectory=$inputDir")
if ($SkipTests) { $mvnArgs = @("-q", "-DskipTests", "package", "dependency:copy-dependencies", "-DincludeScope=runtime", "-DoutputDirectory=$inputDir") }
& (Join-Path $proj "mvnw.cmd") @mvnArgs
if ($LASTEXITCODE -ne 0) { throw "Maven build failed." }

$jar = Get-ChildItem (Join-Path $proj "target") -Filter "HisabX-*.jar" | Where-Object { $_.Name -notmatch "sources|javadoc" } | Select-Object -First 1
if (-not $jar) { throw "Application jar not found in target." }
Copy-Item $jar.FullName (Join-Path $inputDir "HisabX.jar") -Force
$mainJar = "HisabX.jar"

# ---------------------------------------------------------------- 3. icon
if (-not (Test-Path $ico)) {
    & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot "make-icon.ps1")
}

# ---------------------------------------------------------------- 4. package
New-Item -ItemType Directory -Force -Path $dist | Out-Null

$common = @(
    "--input", $inputDir,
    "--name", "HisabX",
    "--app-version", $Version,
    "--vendor", "HisabX",
    "--description", "Simple Accounting & Bookkeeping",
    "--main-jar", $mainJar,
    "--main-class", "com.example.hisabx.Launcher",
    "--icon", $ico,
    "--java-options", "-Dfile.encoding=UTF-8",
    "--java-options", "-Xmx512m",
    "--add-modules", "java.se,jdk.unsupported,jdk.localedata,jdk.crypto.ec"
)

# --- portable app image
Write-Host "`n[2/4] Creating portable app folder..."
$appDir = Join-Path $dist "HisabX"
if (Test-Path $appDir) { Remove-Item $appDir -Recurse -Force }
& $jpackage @common --type app-image --dest $dist
if ($LASTEXITCODE -ne 0) { throw "jpackage app-image failed." }

Write-Host "`n[3/4] Zipping portable folder..."
$zip = Join-Path $dist "HisabX-$Version-portable.zip"
if (Test-Path $zip) { Remove-Item $zip -Force }
Compress-Archive -Path $appDir -DestinationPath $zip -CompressionLevel Optimal

if ($PortableOnly) {
    Write-Host "`nPortable build finished:" -ForegroundColor Green
    Write-Host "  $appDir\HisabX.exe"
    Write-Host "  $zip"
    return
}

# --- Windows installer (.exe) needs WiX Toolset 3.x (candle.exe / light.exe)
function Find-Wix {
    $cmd = Get-Command light.exe -ErrorAction SilentlyContinue
    if ($cmd) { return (Split-Path -Parent $cmd.Source) }
    $local = Join-Path $proj "target\wix"
    if (Test-Path (Join-Path $local "light.exe")) { return $local }
    return $null
}
$wix = Find-Wix
if (-not $wix) {
    Write-Host "`nDownloading WiX Toolset 3.11 (needed by jpackage to build the installer)..."
    $wixDir = Join-Path $proj "target\wix"
    $wixZip = Join-Path $proj "target\wix311-binaries.zip"
    if (-not (Test-Path $wixZip)) {
        Invoke-WebRequest -Uri "https://github.com/wixtoolset/wix3/releases/download/wix3112rtm/wix311-binaries.zip" -OutFile $wixZip -UseBasicParsing
    }
    if (Test-Path $wixDir) { Remove-Item $wixDir -Recurse -Force }
    Expand-Archive -Path $wixZip -DestinationPath $wixDir -Force
    $wix = $wixDir
}
$env:PATH = "$wix;$env:PATH"
Write-Host "WiX: $wix"

Write-Host "`n[4/4] Creating Windows installer (.exe)..."
$installer = Join-Path $dist "HisabX-$Version.exe"
if (Test-Path $installer) { Remove-Item $installer -Force }
$installerArgs = $common + @(
    "--type", "exe",
    "--dest", $dist,
    "--win-menu",
    "--win-menu-group", "HisabX",
    "--win-shortcut",
    "--win-dir-chooser",
    "--win-per-user-install",
    "--win-upgrade-uuid", "4f3c1a2b-7d6e-4f5a-9b8c-1e2d3c4b5a69"
)
& $jpackage @installerArgs
if ($LASTEXITCODE -ne 0) { throw "jpackage installer failed." }

Write-Host "`nWindows build finished:" -ForegroundColor Green
Write-Host "  Installer : $installer"
Write-Host "  Portable  : $appDir\HisabX.exe"
Write-Host "  Zip       : $zip"
