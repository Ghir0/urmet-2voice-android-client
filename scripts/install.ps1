# Installa l'APK di debug sul telefono collegato, concede i permessi e
# imposta le credenziali (lette da probe/.env) nello storage privato dell'app.
$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
$apk = Join-Path $root "android\app\build\outputs\apk\debug\app-debug.apk"
$pkg = "app.citofono"

adb install -r -g $apk
adb shell appops set $pkg USE_FULL_SCREEN_INTENT allow
adb shell pm grant $pkg android.permission.POST_NOTIFICATIONS
adb shell dumpsys deviceidle whitelist +$pkg | Out-Null

$env = @{}
Get-Content (Join-Path $root "probe\.env") | ForEach-Object {
    if ($_ -match '^\s*([^#=]+)=(.*)$') { $env[$Matches[1].Trim()] = $Matches[2].Trim().Trim('"') }
}
function Esc($s) { [System.Security.SecurityElement]::Escape($s) }
$xml = @"
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="email">$(Esc $env.URMET_EMAIL)</string>
    <string name="password">$(Esc $env.URMET_PASSWORD)</string>
    <boolean name="enabled" value="true" />
</map>
"@
$tmp = Join-Path $env:TEMP "citofono_prefs.xml"
[IO.File]::WriteAllText($tmp, $xml, (New-Object Text.UTF8Encoding $false))
adb push $tmp /data/local/tmp/citofono.xml | Out-Null
adb shell "run-as $pkg sh -c 'mkdir -p shared_prefs && cp /data/local/tmp/citofono.xml shared_prefs/citofono.xml'"
adb shell rm /data/local/tmp/citofono.xml
Remove-Item $tmp
adb shell am force-stop $pkg
adb shell am start -n "$pkg/.MainActivity"
"OK"
