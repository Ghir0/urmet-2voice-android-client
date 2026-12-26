# Scarica dal telefono il registro persistente dell'app (build debug).
New-Item -ItemType Directory -Force (Join-Path (Split-Path $PSScriptRoot -Parent) "logs") | Out-Null
$out = Join-Path (Split-Path $PSScriptRoot -Parent) "logs\device.log"
cmd /c "adb exec-out run-as app.citofono sh -c ""cat files/citofono.log.1 files/citofono.log 2>/dev/null"" > ""$out"""
(Get-Item $out).Length
