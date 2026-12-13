# Aether: Bundle ADB Binary for Wireless Pairing
# This script downloads the Android platform-tools and extracts the `adb` binary
# to be bundled inside the APK for self-contained wireless pairing.
#
# Usage: Run from the project root directory
# .\scripts\bundle_adb.ps1

$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
if (-not $ProjectRoot) { $ProjectRoot = Get-Location }

$AssetsDir = Join-Path $ProjectRoot "flutter_app\android\app\src\main\assets\bin"
$NativeLibsDir = Join-Path $ProjectRoot "flutter_app\src\main\jniLibs"

Write-Host "=== Aether ADB Binary Bundler ===" -ForegroundColor Cyan
Write-Host ""

# Method 1: If adb is already installed on this PC, copy it
$localAdb = Get-Command adb -ErrorAction SilentlyContinue
if ($localAdb) {
    Write-Host "Found local adb at: $($localAdb.Source)" -ForegroundColor Green

    # We need the Android ARM64 version, not the Windows version.
    # Download platform-tools for Linux ARM64
}

# Method 2: Download platform-tools for Linux (the adb binary runs on Android which is Linux)
$PlatformToolsUrl = "https://dl.google.com/android/repository/platform-tools-latest-linux.zip"
$TempDir = Join-Path $env:TEMP "aether_adb_bundle"
$ZipFile = Join-Path $TempDir "platform-tools.zip"

Write-Host "Downloading Android platform-tools (Linux)..." -ForegroundColor Yellow
New-Item -ItemType Directory -Force -Path $TempDir | Out-Null

try {
    Invoke-WebRequest -Uri $PlatformToolsUrl -OutFile $ZipFile -UseBasicParsing
    Write-Host "Downloaded to: $ZipFile" -ForegroundColor Green
} catch {
    Write-Host "Failed to download: $_" -ForegroundColor Red
    Write-Host ""
    Write-Host "Alternative: Manually download from:" -ForegroundColor Yellow
    Write-Host "  $PlatformToolsUrl" -ForegroundColor White
    Write-Host "Extract 'adb' binary and place it at:" -ForegroundColor Yellow
    Write-Host "  $AssetsDir\adb" -ForegroundColor White
    exit 1
}

# Extract adb binary
Write-Host "Extracting adb binary..." -ForegroundColor Yellow
Expand-Archive -Path $ZipFile -DestinationPath $TempDir -Force

$adbBinary = Join-Path $TempDir "platform-tools\adb"
if (-not (Test-Path $adbBinary)) {
    Write-Host "Error: adb binary not found in extracted archive" -ForegroundColor Red
    exit 1
}

# Copy to assets directory
New-Item -ItemType Directory -Force -Path $AssetsDir | Out-Null
Copy-Item -Path $adbBinary -Destination (Join-Path $AssetsDir "adb") -Force

Write-Host ""
Write-Host "=== Done ===" -ForegroundColor Green
Write-Host "ADB binary bundled at: $AssetsDir\adb" -ForegroundColor Cyan
Write-Host ""
Write-Host "NOTE: This is the x86_64 Linux adb binary." -ForegroundColor Yellow
Write-Host "For ARM64 Android devices, you may need to cross-compile adb" -ForegroundColor Yellow
Write-Host "or use the adb binary from an ARM64 Linux distribution." -ForegroundColor Yellow
Write-Host ""
Write-Host "Alternative approach (recommended for production):" -ForegroundColor Cyan
Write-Host "  1. Download adb for aarch64 from a trusted source" -ForegroundColor White
Write-Host "  2. Rename it to 'libadb.so'" -ForegroundColor White
Write-Host "  3. Place it in: flutter_app\src\main\jniLibs\arm64-v8a\libadb.so" -ForegroundColor White
Write-Host "  4. AdbPairingClient will auto-detect it from the native libs dir" -ForegroundColor White

# Cleanup
Remove-Item -Recurse -Force $TempDir -ErrorAction SilentlyContinue
