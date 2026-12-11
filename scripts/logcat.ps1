<#
  Streams the log lines of the companion and of Gadgetbridge's alarm code (Ctrl+C to stop) and
  saves them to a file. For full Gadgetbridge logs enable "Write log files" in its settings.
  Usage: powershell -ExecutionPolicy Bypass -File scripts\logcat.ps1
#>
. "$PSScriptRoot\common.ps1"
Assert-Device
$file = "logcat-$(Get-Date -Format yyyyMMdd-HHmmss).txt"
$pattern = "AlarmaSync|AlarmMirror|DeviceAlarmReceiver|XiaomiScheduleService|XiaomiSupport|NEXT_ALARM|clockpackage"
Write-Host "Logging to $file (Ctrl+C to stop)"
& $Adb logcat -v time | Select-String -Pattern $pattern | Tee-Object -FilePath $file
