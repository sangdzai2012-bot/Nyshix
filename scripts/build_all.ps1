# Nyshix Full Build Script for Windows
$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$rootDir = Split-Path -Parent $scriptDir
$rustDir = Join-Path $rootDir "rust_core"
$composeDir = Join-Path $rootDir "compose_app"
$distDir = Join-Path $rootDir "dist"

Write-Host "=== Nyshix Build Pipeline ===" -ForegroundColor Cyan

# 1. Environment Verification
$env:JAVA_HOME = "C:\Users\SANG\dev\jdk-17.0.12+7"
$env:ANDROID_HOME = "C:\Users\SANG\dev\android-sdk"
$env:ANDROID_SDK_ROOT = "C:\Users\SANG\dev\android-sdk"
$env:PATH = "C:\Users\SANG\dev\jdk-17.0.12+7\bin;C:\Users\SANG\dev\android-sdk\platform-tools;" + $env:PATH

# 2. Build Rust Native Libraries
Write-Host "`n[1/3] Building Rust Core Native Libraries..." -ForegroundColor Yellow
$targets = @(
    @{ Triple = "aarch64-linux-android"; Abi = "arm64-v8a" },
    @{ Triple = "armv7-linux-androideabi"; Abi = "armeabi-v7a" },
    @{ Triple = "x86_64-linux-android"; Abi = "x86_64" }
)

Push-Location $rustDir
foreach ($t in $targets) {
    Write-Host "  Building for $($t.Triple) ($($t.Abi))..."
    cargo build --target $($t.Triple) --release
    if ($LASTEXITCODE -ne 0) { throw "Rust build failed for $($t.Triple)" }

    $destJni = Join-Path $composeDir "core\src\main\jniLibs\$($t.Abi)"
    if (!(Test-Path $destJni)) { New-Item -ItemType Directory -Path $destJni -Force | Out-Null }
    Copy-Item "target\$($t.Triple)\release\libnyshix_core.so" (Join-Path $destJni "libnyshix_core.so") -Force
}
Pop-Location

# 3. Build Compose Release APK
Write-Host "`n[2/3] Building Compose Release APK..." -ForegroundColor Yellow
Push-Location $composeDir
.\gradlew.bat :app:assembleRelease --no-daemon
if ($LASTEXITCODE -ne 0) { throw "Gradle assembleRelease failed" }
Pop-Location

# 4. Copy to Dist
Write-Host "`n[3/3] Copying to Dist..." -ForegroundColor Yellow
if (!(Test-Path $distDir)) { New-Item -ItemType Directory -Path $distDir -Force | Out-Null }
$srcApk = Join-Path $composeDir "app\build\outputs\apk\release\app-release.apk"
if (!(Test-Path $srcApk)) {
    $srcApk = Join-Path $composeDir "app\build\outputs\apk\release\app-release-unsigned.apk"
}
$destApk = Join-Path $distDir "Nyshix-3.0.apk"
Copy-Item $srcApk $destApk -Force

Write-Host "`n=== Build Complete! ===" -ForegroundColor Green
Write-Host "Output APK: $destApk"
Get-Item $destApk | Select-Object Name, Length, LastWriteTime
