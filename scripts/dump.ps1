<#
  Prints the companion's diagnostics (alarms as read, what was sent, Gadgetbridge's answers, log)
  and Android's next alarm. Includes alarm labels; the output stays on this PC.
  Usage: powershell -ExecutionPolicy Bypass -File scripts\dump.ps1
#>
. "$PSScriptRoot\common.ps1"
Assert-Device
Invoke-Adb logcat -c | Out-Null
Invoke-AdbShell "am broadcast -n $CompanionPackage/.DebugReceiver -a app.alarma.sync.debug.DUMP" | Out-Null
Start-Sleep -Seconds 2
$lines = Invoke-Adb logcat -d -s AlarmaSync:I
($lines -split "`n") | Where-Object { $_ -match " DUMP " } | ForEach-Object { ($_ -split " DUMP ", 2)[1] }
Write-Host ""
Write-Host "== Android next alarm clock"
Write-Host (Invoke-AdbShell "dumpsys alarm | grep -iE -A4 'next ?alarm ?clock' | head -12")
