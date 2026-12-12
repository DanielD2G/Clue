param(
    [string]$Source,
    [switch]$Desktop,
    [Parameter(Mandatory)][string]$Serial,
    [string]$Codec = (Join-Path $PSScriptRoot '..\..\..\VibeCodec'),
    [ValidateRange(1,300)][int]$Seconds = 125,
    [string]$Adb = 'C:\Program Files\DroidScreen\adb\adb.exe',
    [switch]$Install,
    [switch]$CheckOnly,
    [switch]$Usb
)
$ErrorActionPreference='Stop'
$pkg = 'com.clue.client.debug.vbc2'
$ticket = [guid]::NewGuid().ToString('N')
$port = Get-Random -Minimum 35000 -Maximum 48000
function Invoke-Tablet {
    & $Adb -s $Serial @args
    if ($LASTEXITCODE) { throw "ADB failed" }
}
$Codec = (Resolve-Path $Codec).Path
if ($Desktop) {
    if ($Source) { throw 'Choose either -Source or -Desktop' }
    $Usb = $true
    $Source = '--desktop'
} else {
    if (!$Source) { throw 'Supply a raw NV12 -Source or use -Desktop with USB' }
    $Source = (Resolve-Path $Source).Path
}
$sender = (Resolve-Path "$Codec\build\vbc2cast.exe").Path
$apkDir = (Resolve-Path "$PSScriptRoot\..\app\build\outputs\apk\debug").Path
if ((Get-Content "$apkDir\output-metadata.json" -Raw | ConvertFrom-Json).applicationId -ne $pkg) { throw 'Build the isolated APK first' }
if ([int](Invoke-Tablet shell getprop ro.build.version.sdk) -lt 33) { throw 'Android 13 or later required' }
if ((Invoke-Tablet shell getprop ro.product.model) -notmatch 'TB323FU') { throw 'Expected the Legion Tab' }
if (Invoke-Tablet shell dumpsys activity activities | Select-String 'topResumedActivity.*(limelight.Game|Vbc2Activity)') { throw 'A game or receiver is already active' }
$run = Join-Path (Resolve-Path "$PSScriptRoot\..\build") ('vbc2-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
if ($CheckOnly -and $Install) { throw "Choose -CheckOnly or -Install" }
if ($Install) { Invoke-Tablet install -r "$apkDir\app-debug.apk" }
$installed = (Invoke-Tablet shell pm path $pkg)
if (!$installed -or $installed -notmatch '^package:(/data/app/[A-Za-z0-9_./~=+-]+/base\.apk)$') { throw 'Use -Install to install the isolated APK' }
$apkHash = ((Invoke-Tablet shell sha256sum $Matches[1]) -split '\s+')[0].ToUpperInvariant()
if ($apkHash -notmatch '^[A-F0-9]{64}$') { throw 'Could not verify installed package' }
$device = '127.0.0.1'
$peer = $device
if (!$Usb) {
    $address = Invoke-Tablet shell 'ip -4 addr show wlan0 | grep inet'
    if ($address -notmatch 'inet (\d+\.\d+\.\d+\.\d+)/') { throw 'Missing Wi-Fi IPv4' }
    $device = $Matches[1]
    $route = [System.Net.Sockets.UdpClient]::new()
    try {
        $route.Connect($device,$port)
        $peer = $route.Client.LocalEndPoint.Address.ToString()
    } finally { $route.Dispose() }
}
$session = [ordered]@{target_fps=165;frames=$Seconds*165;transport=$(if ($Usb) {'adb'} else {'wifi-tcp'})
    source=$(if ($Desktop) {'dxgi-primary'} else {(Get-FileHash $Source).Hash}); sender=(Get-FileHash $sender).Hash; apk=$apkHash}
if ($CheckOnly) { $session | ConvertTo-Json; return }
New-Item -ItemType Directory $run | Out-Null
Write-Output "Session $run"
$session | ConvertTo-Json | Set-Content "$run\session.json" -Encoding ascii
$forwarded = $false
try {
    if ($Usb) {
        Invoke-Tablet forward --no-rebind "tcp:$port" "tcp:$port"
        $forwarded = $true
    }
    Invoke-Tablet shell am force-stop $pkg
    Invoke-Tablet shell am start -W -n "$pkg/com.clue.video.Vbc2Activity" --es ticket $ticket --es peer $peer --ei port $port
    $appPid = (Invoke-Tablet shell pidof $pkg).Trim()
    Start-Sleep -Milliseconds 500
    $arguments = @($device, $port, $ticket, $Seconds, ('"' + $Source + '"'), ('"' + $run + '"'))
    $process = Start-Process -FilePath $sender -ArgumentList $arguments -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput "$run\sender.txt" -RedirectStandardError "$run\stderr.txt"
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $next = 3
    while (!$process.WaitForExit(320)) {
        if ($clock.Elapsed.TotalSeconds -gt (3*$Seconds+45)) { throw 'Session timed out' }
        if ($clock.Elapsed.TotalSeconds -lt 3) { continue }
        $t = $clock.ElapsedMilliseconds
        $snap = Invoke-Tablet shell "dumpsys SurfaceFlinger --frametimeline -all | grep -E '^Display Frame |Layer - TX - .*SurfaceView.*Vbc2Activity' || true"
        $displays = @($snap | Select-String '^Display Frame ').Count
        $tx = @($snap | Select-String 'Layer - TX - ').Count
        "$t,$displays,$tx" | Add-Content "$run\timeline.csv" -Encoding ascii
        if ($clock.Elapsed.TotalSeconds -ge $next) {
            "sample=$t" | Add-Content "$run\overlay.txt" -Encoding ascii
            Invoke-Tablet shell "dumpsys SurfaceFlinger | grep -A1 -E 'SurfaceView.*Vbc2Activity.*BLAST.*#[0-9]+$' || true" |
                Add-Content "$run\overlay.txt" -Encoding ascii
            $next += 15
        }
    }
    Start-Sleep -Milliseconds 300
    Invoke-Tablet logcat -d --pid=$appPid -s 'ClueVBC2:I' | Tee-Object -FilePath "$run\client.txt"
    Get-Content "$run\sender.txt"
    if ($process.ExitCode) {
        Get-Content "$run\stderr.txt"
        throw 'Sender failed'
    }
} finally {
    if ($process -and !$process.HasExited) {
        Invoke-Tablet shell am force-stop $pkg
        [void]$process.WaitForExit(7000)
    }
    if ($forwarded) { Invoke-Tablet forward --remove "tcp:$port" }
}
