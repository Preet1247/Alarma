<#
  Configures the companion app from the PC (the same as typing the MAC in the app) and runs a sync.
  Usage: powershell -ExecutionPolicy Bypass -File scripts\configure.ps1 -Mac AA:BB:CC:DD:EE:FF [-Mode auto|next_alarm] [-IncludeDisabled $true]
#>
param(
    [Parameter(Mandatory = $true)][string]$Mac,
    [ValidateSet("auto", "next_alarm")][string]$Mode = "auto",
    [bool]$IncludeDisabled = $true,
    [string]$GadgetbridgePackage = ""
)
. "$PSScriptRoot\common.ps1"
Assert-Device
$Mac = $Mac.ToUpperInvariant()
Assert-Mac $Mac

$gb = if ($GadgetbridgePackage) { $GadgetbridgePackage } else { Get-GadgetbridgePackage }
if (-not $gb) { Write-Warning "No Gadgetbridge installed." }
$disabled = if ($IncludeDisabled) { "true" } else { "false" }
Write-Host (Invoke-AdbShell "am broadcast -n $CompanionPackage/.DebugReceiver -a app.alarma.sync.debug.CONFIGURE --es mac $Mac --ez enabled true --es mode $Mode --ez include_disabled $disabled --es gb_package '$GadgetbridgePackage'")
Start-Sleep -Seconds 1
Write-Host (Invoke-AdbShell "am broadcast -n $CompanionPackage/.DebugReceiver -a app.alarma.sync.debug.SYNC")
Write-Host ""
Write-Host "Configured. In Gadgetbridge ($gb): band settings (gear icon) > Developer settings >"
Write-Host "Intent API > enable 'Allow 3rd party apps to set alarms', if not done yet."
Write-Host "Then run scripts\dump.ps1 to see the result."
