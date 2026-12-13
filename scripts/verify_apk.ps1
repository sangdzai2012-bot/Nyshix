# Nyshix APK Verification Script
$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$rootDir = Split-Path -Parent $scriptDir
$distApk = Join-Path $rootDir "dist\Nyshix-3.0.apk"
$buildToolsDir = "C:\Users\SANG\dev\android-sdk\build-tools\37.0.0"
if (!(Test-Path $buildToolsDir)) {
    $buildToolsDir = "C:\Users\SANG\dev\android-sdk\build-tools\34.0.0"
}

if (!(Test-Path $distApk)) {
    Write-Error "APK not found at $distApk"
    exit 1
}

Write-Host "=== Nyshix Release APK Verification ===" -ForegroundColor Cyan
$apkItem = Get-Item $distApk
Write-Host "Path: $($apkItem.FullName)"
Write-Host "Size: $([math]::Round($apkItem.Length / 1MB, 2)) MB ($($apkItem.Length) bytes)"
Write-Host "Modified: $($apkItem.LastWriteTime)"

# 1. Native Libraries Check
Write-Host "`n[1] Checking Native Libraries..." -ForegroundColor Yellow
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($distApk)
$soEntries = $zip.Entries | Where-Object { $_.FullName -like "lib/*/*.so" }
foreach ($entry in $soEntries) {
    Write-Host "  -> $($entry.FullName) ($($entry.Length) bytes)"
}
$zip.Dispose()

# 2. Signature Verification
Write-Host "`n[2] Verifying APK Signature..." -ForegroundColor Yellow
$apksigner = Join-Path $buildToolsDir "apksigner.bat"
if (Test-Path $apksigner) {
    & $apksigner verify --verbose $distApk
} else {
    Write-Warning "apksigner not found at $apksigner"
}

Write-Host "`n=== Verification Complete ===" -ForegroundColor Green
