<#
.SYNOPSIS
    Builds IMDb Lense, installs it on a Fire TV and copies the API keys from .env to the app.
.EXAMPLE
    ./scripts/install.ps1 -Device 192.168.1.50
#>
param(
    # IP address of the Fire TV, with or without port
    [Parameter(Mandatory)] [string] $Device,
    # Install the existing APK without building it again
    [switch] $SkipBuild
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$app = 'de.imdblense.direct'
$apk = Join-Path $root 'app/build/outputs/apk/debug/app-debug.apk'
if ($Device -notmatch ':\d+$') { $Device += ':5555' }

# Keys: one per line, in the order the app reads them
$envFile = Join-Path $root '.env'
if (!(Test-Path $envFile)) { throw 'No .env file. Copy .env.example to .env and enter your keys.' }
$keys = foreach ($name in 'TMDB', 'OMDB', 'GEMINI') {
    $value = Get-Content $envFile | ForEach-Object { if ($_ -match "^\s*(?:VITE_)?${name}_API_KEY\s*=\s*[`"']?([^`"'\s]+)") { $Matches[1] } } | Select-Object -First 1
    if (!$value -and $name -ne 'GEMINI') { throw "${name}_API_KEY is missing in .env" }
    if (!$value) { Write-Host 'No Gemini key: covers without readable text stay without a rating.' }
    "$value"
}

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (!$adb) {
    $sdks = $env:ANDROID_HOME, "$env:LOCALAPPDATA/Android/Sdk", "$HOME/Library/Android/sdk", "$HOME/Android/Sdk"
    $adb = $sdks | Where-Object { $_ } | ForEach-Object { "$_/platform-tools/adb.exe", "$_/platform-tools/adb" } |
        Where-Object { Test-Path $_ } | Select-Object -First 1
}
if (!$adb) { throw 'adb not found. Install the Android platform tools or set ANDROID_HOME.' }

function Invoke-Adb {
    $output = & $adb -s $Device @args
    if ($LASTEXITCODE) { throw "adb $($args[0]) failed: $output" }
    $output
}

if (!$SkipBuild) {
    $gradle = if ($env:OS -eq 'Windows_NT') { 'gradlew.bat' } else { 'gradlew' }
    & (Join-Path $root $gradle) -p $root assembleDebug
    if ($LASTEXITCODE) { throw 'Build failed.' }
}

& $adb connect $Device | Out-Null
$state = & $adb -s $Device get-state
if ($state -ne 'device') { throw "Fire TV $Device is not ready. Turn on ADB debugging and confirm the prompt on the TV." }

Write-Host 'Installing the app'
Invoke-Adb install -r $apk | Out-Null
Invoke-Adb shell appops set $app SYSTEM_ALERT_WINDOW allow
Invoke-Adb shell appops set $app GET_USAGE_STATS allow

Write-Host 'Copying the keys'
$local = New-TemporaryFile
$remote = '/data/local/tmp/lense-keys'
try {
    [IO.File]::WriteAllText($local, ($keys -join "`n") + "`n")
    Invoke-Adb push $local $remote | Out-Null
    Invoke-Adb shell "chmod 644 $remote && run-as $app mkdir -p files && run-as $app cp $remote files/keys && run-as $app chmod 600 files/keys"
} finally {
    & $adb -s $Device shell rm -f $remote
    Remove-Item $local
}
Write-Host 'Done. Open "Lense direkt" on the Fire TV and select "Erkennung starten".'
