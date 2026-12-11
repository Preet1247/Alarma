<#
  Chooses which Xiaomi alarm protocol variant Gadgetbridge (Alarma) uses for the band:
    band10 - zero-based alarm IDs with acknowledgements (default for Smart Band 10 and 11)
    legacy - one-based IDs as for older Xiaomi bands
    auto   - remove the override (model default)
  Use it only if alarms do not arrive or end up in the wrong slot (see TEST_PLAN.md, test P1).
  Needs "Allow 3rd party apps to change settings" (band settings > Developer settings > Intent API).
  Usage: powershell -ExecutionPolicy Bypass -File scripts\gb-alarm-protocol.ps1 -Mac AA:BB:CC:DD:EE:FF -Protocol legacy
#>
param(
    [Parameter(Mandatory = $true)][string]$Mac,
    [Parameter(Mandatory = $true)][ValidateSet("band10", "legacy", "auto")][string]$Protocol
)
. "$PSScriptRoot\common.ps1"
Assert-Device
$Mac = $Mac.ToUpperInvariant()
Assert-Mac $Mac
$gb = Get-GadgetbridgePackage
if (-not $gb) { throw "Gadgetbridge is not installed" }

$value = if ($Protocol -eq "auto") { "" } else { $Protocol }
Write-Host (Invoke-AdbShell "am broadcast -p $gb -a nodomain.freeyourgadget.gadgetbridge.action.SET_DEVICE_SETTING --es device $Mac --es key xiaomi_alarm_protocol --es value '$value'")
Write-Host ""
Write-Host "Set xiaomi_alarm_protocol='$value' in $gb."
Write-Host "Now disconnect and reconnect the band in Gadgetbridge so it re-reads the alarm list."
