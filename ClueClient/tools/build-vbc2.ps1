param(
    [string]$Codec = (Join-Path $PSScriptRoot '..\..\..\VibeCodec'),
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk",
    [switch]$Offline
)
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $Codec = (Resolve-Path $Codec).Path
    $compiler = "$Sdk\ndk\29.0.14206865\toolchains\llvm\prebuilt\windows-x86_64\bin\clang++.exe"
    & "$Codec\tools\build-vbc2.ps1"
    $root = 'app\build\vbc2-native'
    $lib = "$root\libs\arm64-v8a"
    $assets = "$root\assets\shaders"
    New-Item -ItemType Directory -Force $lib,$assets | Out-Null
    foreach ($name in 'restore','restore16','refresh','unpalette','nv12out') {
        Copy-Item -LiteralPath "$Codec\build\shaders\$name.spv" -Destination $assets
    }
    & $compiler --target=aarch64-linux-android33 -std=c++20 -O3 -shared -fPIC -static-libstdc++ "-Wl,-z,max-page-size=16384" `
        "-I$Codec\include" "-I$Codec\compute" app/src/vbc2/native/receiver.cpp "$Codec\compute\engine.cpp" `
        -lvulkan -landroid -lEGL -lGLESv3 -llog -o "$lib\libclue_vbc2.so"
    if ($LASTEXITCODE) { throw 'Native build failed' }
    $flags = @('-Pvbc2',':app:assembleDebug',':app:testDebugUnitTest','--console=plain')
    if ($Offline) { $flags += '--offline' }
    & .\gradlew.bat @flags
    if ($LASTEXITCODE) { throw 'Gradle failed' }
} finally { Pop-Location }
