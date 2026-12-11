<#
  Creates test alarms in Samsung Clock through Android's public SET_ALARM intent, then shows what
  the companion read and sent. Labels start with "Alarma test" so they are easy to find and delete.
    -Case weekday : 06:58 Mon-Fri
    -Case ring    : one-time alarm 3 minutes from now: it must ring on the phone AND on the band
    -Case weekend : 09:15 Sat+Sun
  Edit / disable / delete cannot be done through public intents: do those by hand in Samsung Clock
  (TEST_PLAN.md lists the steps) and run scripts\dump.ps1 afterwards.
  Usage: powershell -ExecutionPolicy Bypass -File scripts\samsung-clock-test.ps1 -Case ring
#>
param([ValidateSet("weekday", "ring", "weekend")][string]$Case = "weekday")
. "$PSScriptRoot\common.ps1"
Assert-Device

$extra = "android.intent.extra.alarm"
switch ($Case) {
    "weekday" { $h = 6; $m = 58; $days = "--eial $extra.DAYS 2,3,4,5,6"; $label = "Alarma_test_weekday" }
    "weekend" { $h = 9; $m = 15; $days = "--eial $extra.DAYS 7,1"; $label = "Alarma_test_weekend" }
    "ring" {
        $phoneTime = (Invoke-AdbShell "date +%H:%M").Trim().Split(":")
        $t = (Get-Date -Hour ([int]$phoneTime[0]) -Minute ([int]$phoneTime[1]) -Second 0).AddMinutes(3)
        $h = $t.Hour; $m = $t.Minute; $days = ""; $label = "Alarma_test_ring"
    }
}
Write-Host ("Creating Samsung Clock alarm {0:D2}:{1:D2} '{2}'" -f $h, $m, $label)
Write-Host (Invoke-AdbShell "am start -a android.intent.action.SET_ALARM -p $ClockPackage --ei $extra.HOUR $h --ei $extra.MINUTES $m --es $extra.MESSAGE $label --ez $extra.SKIP_UI true $days")
Write-Host "Waiting 20 s for the companion and Gadgetbridge..."
Start-Sleep -Seconds 20
& "$PSScriptRoot\dump.ps1"
if ($Case -eq "ring") {
    Write-Host ""
    Write-Host "Check at the alarm time: the BAND itself must show its alarm screen and vibrate."
    Write-Host "A phone notification forwarded to the band is NOT a pass (TEST_PLAN.md, test R1)."
}
