$ErrorActionPreference = "Stop"
$apkDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$env:JAVA_HOME = "C:\AndroidToolchain\jdk-17"
$env:ANDROID_HOME = "C:\AndroidToolchain\android-sdk"
$env:ANDROID_SDK_ROOT = "C:\AndroidToolchain\android-sdk"
$env:Path = "$env:JAVA_HOME\bin;$env:USERPROFILE\.cargo\bin;$env:Path"

Write-Host "=== 1. Building native Rust JNI libraries ==="
& (Join-Path $apkDir "rust-bridge\build-rust.ps1")

Write-Host "=== 2. Running unit tests & assembling APK ==="
Push-Location $apkDir
try {
    & ".\gradlew.bat" testDebugUnitTest assembleDebug --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed" }
    Copy-Item -Force "app\build\outputs\apk\debug\app-debug.apk" "whatnext-android.apk"
    Write-Host "=== Built: $apkDir\whatnext-android.apk ==="
} finally {
    Pop-Location
}
