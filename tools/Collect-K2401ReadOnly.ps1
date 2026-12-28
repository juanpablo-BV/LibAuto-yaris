# Read-only K2401 inventory for Codex. Connect ONLY your authorized headunit.
# Does not run su, adb root, remount, reboot, unlock, dd, flash, or alter settings.
param([string]$OutputDirectory = (Join-Path $PWD "headunit-inventory"))
$ErrorActionPreference = "Stop"
$adb = (Get-Command adb -ErrorAction Stop).Source
$devices = @(& $adb devices | Where-Object { $_ -match '^\S+\s+device\s*$' })
if ($devices.Count -ne 1) {
    throw "Connect exactly one authorized headunit via USB ADB. Confirm its authorization on-screen; no network ADB."
}
$serial = ($devices[0] -split '\s+')[0]
New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
$report = Join-Path $OutputDirectory ("k2401-readonly-" + (Get-Date -Format "yyyyMMdd-HHmmss") + ".txt")
function Invoke-Read([string]$Command) {
    $ErrorActionPreference = "Continue"
    $text = @(& $adb -s $serial shell $Command 2>&1 | ForEach-Object { "$_" })
    Add-Content -LiteralPath $report -Encoding UTF8 -Value ("`n> adb shell " + $Command)
    Add-Content -LiteralPath $report -Encoding UTF8 -Value $text
}
Set-Content -LiteralPath $report -Encoding UTF8 -Value "K2401 authorized inventory; device serial omitted."
$properties = @(
    "ro.build.fingerprint","ro.build.display.id","ro.build.version.release","ro.build.version.sdk",
    "ro.build.version.security_patch","ro.build.type","ro.build.tags","ro.debuggable","ro.secure",
    "ro.product.board","ro.product.device","ro.product.model","ro.product.manufacturer",
    "ro.hardware","ro.board.platform","ro.product.cpu.abilist","ro.boot.hardware","ro.boot.bootloader",
    "ro.boot.slot_suffix","ro.boot.dynamic_partitions","ro.boot.verifiedbootstate",
    "ro.boot.vbmeta.device_state","ro.boot.flash.locked","ro.boot.veritymode","ro.boot.avb_version"
)
foreach ($property in $properties) { Invoke-Read "getprop $property" }
Invoke-Read "id"
Invoke-Read "getenforce"
Invoke-Read "cat /proc/partitions"
Invoke-Read "ls -l /dev/block/by-name"
Invoke-Read "ls -l /dev/block/bootdevice/by-name"
Invoke-Read "command -v su"
Write-Host "Report: $report"
Write-Host ("SHA256: " + (Get-FileHash -LiteralPath $report -Algorithm SHA256).Hash)
Write-Host "No privileged commands were executed. Review output and share only if desired."
