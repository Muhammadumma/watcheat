$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$apkDir = Split-Path -Parent $scriptDir
$jniLibs = Join-Path $apkDir "app\src\main\jniLibs"
$cargoBin = "$env:USERPROFILE\.cargo\bin"
$ndkBin = "C:\AndroidToolchain\android-sdk\ndk\27.2.12479018\toolchains\llvm\prebuilt\windows-x86_64\bin"

$env:Path = "$cargoBin;$ndkBin;$env:Path"
$env:ANDROID_NDK_HOME = "C:\AndroidToolchain\android-sdk\ndk\27.2.12479018"
$env:CARGO_NET_GIT_FETCH_WITH_CLI = "true"

# Target C compilers and archivers for cc crate (ring, libsqlite3-sys)
$env:CC_aarch64_linux_android = "$ndkBin\aarch64-linux-android26-clang.cmd"
$env:CXX_aarch64_linux_android = "$ndkBin\aarch64-linux-android26-clang++.cmd"
$env:AR_aarch64_linux_android = "$ndkBin\llvm-ar.exe"
$env:RANLIB_aarch64_linux_android = "$ndkBin\llvm-ranlib.exe"
$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER = "$ndkBin\aarch64-linux-android26-clang.cmd"

$env:CC_x86_64_linux_android = "$ndkBin\x86_64-linux-android26-clang.cmd"
$env:CXX_x86_64_linux_android = "$ndkBin\x86_64-linux-android26-clang++.cmd"
$env:AR_x86_64_linux_android = "$ndkBin\llvm-ar.exe"
$env:RANLIB_x86_64_linux_android = "$ndkBin\llvm-ranlib.exe"
$env:CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER = "$ndkBin\x86_64-linux-android26-clang.cmd"

# Use space-free target dir to avoid C/linker issues with spaces in path
$targetDir = "C:\AndroidToolchain\cargo-target-whatnext"
$env:CARGO_TARGET_DIR = $targetDir

Push-Location $scriptDir
try {
    Write-Host "=== Building aarch64-linux-android (release) ==="
    & "$cargoBin\cargo.exe" build --release --target aarch64-linux-android
    if ($LASTEXITCODE -ne 0) { throw "arm64 build failed" }

    Write-Host "=== Building x86_64-linux-android (release) ==="
    & "$cargoBin\cargo.exe" build --release --target x86_64-linux-android
    if ($LASTEXITCODE -ne 0) { throw "x86_64 build failed" }

    New-Item -ItemType Directory -Force -Path "$jniLibs\arm64-v8a", "$jniLibs\x86_64" | Out-Null
    Copy-Item -Force "$targetDir\aarch64-linux-android\release\libwhatnext_android.so" "$jniLibs\arm64-v8a\libwhatnext_android.so"
    Copy-Item -Force "$targetDir\x86_64-linux-android\release\libwhatnext_android.so" "$jniLibs\x86_64\libwhatnext_android.so"

    Write-Host "=== Copied JNI libraries ==="
    Get-Item "$jniLibs\arm64-v8a\libwhatnext_android.so", "$jniLibs\x86_64\libwhatnext_android.so" | Select-Object FullName, Length

    Write-Host "=== Verifying exported JNI symbols (arm64-v8a) ==="
    & "$ndkBin\llvm-nm.exe" -D --defined-only "$jniLibs\arm64-v8a\libwhatnext_android.so" | Select-String "Java_com_whatnext_android"
} finally {
    Pop-Location
}
