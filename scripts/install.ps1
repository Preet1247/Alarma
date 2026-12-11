<#
  Installs (or updates) the two APKs from the release folder.
  Usage: powershell -ExecutionPolicy Bypass -File scripts\install.ps1 [-ReleaseDir release]
  An APK signed with a different key than the installed one cannot be installed over it:
  uninstall first (Gadgetbridge: export its data first, see README).
#>
param([string]$ReleaseDir = (Join-Path $PSScriptRoot "..\release"))
. "$PSScriptRoot\common.ps1"
Assert-Device

$apks = Get-ChildItem (Join-Path $ReleaseDir "*.apk")
if (-not $apks) { throw "No APKs in $ReleaseDir" }
foreach ($apk in $apks) {
    Write-Host "Installing $($apk.Name)"
    Write-Host (Invoke-Adb install -r $apk.FullName)
}
