<#
  Tests Gadgetbridge and the band alone, without Samsung Clock or the companion app: sends a fixed
  alarm list straight to Gadgetbridge's SYNC_ALARMS intent. Watch the band and scripts\logcat.ps1.
    -List weekday  : 06:58 Mon-Fri (enabled) and 09:15 Sat+Sun (disabled)
    -List ring     : one alarm 3 minutes from now, weekly on that weekday only (like the companion
                     sends one-time alarms) - it should ring ON THE BAND. Send -List empty after it.
    -List empty    : no alarms (removes all band alarms)
    -Stop          : Gadgetbridge forgets the list (band alarms stay as they are)
  WARNING: the band's alarm list is replaced by the list sent. The companion app sends its own
  list again on its next sync; switch "Automatic sync" off in the app while testing this way.
  Usage: powershell -ExecutionPolicy Bypass -File scripts\gb-sync-test.ps1 -Mac AA:BB:CC:DD:EE:FF -List ring
#>
param(
    [Parameter(Mandatory = $true)][string]$Mac,
    [ValidateSet("weekday", "ring", "empty")][string]$List = "weekday",
    [switch]$Stop
)
. "$PSScriptRoot\common.ps1"
Assert-Device
$Mac = $Mac.ToUpperInvariant()
Assert-Mac $Mac
$gb = Get-GadgetbridgePackage
if (-not $gb) { throw "Gadgetbridge is not installed" }
$request = "adb$(Get-Date -Format HHmmss)"

if ($Stop) {
    Write-Host (Invoke-AdbShell "am broadcast -p $gb -a nodomain.freeyourgadget.gadgetbridge.command.SYNC_ALARMS --es device $Mac --ez stop true --es request_id $request")
    return
}

# Gadgetbridge parses this with Android's lenient org.json, so keys and strings need no double
# quotes; that keeps the command safe to pass through PowerShell and the phone's shell.
switch ($List) {
    "weekday" { $json = "[{hour:6,minute:58,days:[2,3,4,5,6],enabled:true,title:Alarma_T1},{hour:9,minute:15,days:[7,1],enabled:false,title:Alarma_T2}]" }
    "ring" {
        # the phone's own date and time, in case the PC's differ
        $p = (Invoke-AdbShell "date +%Y:%m:%d:%H:%M").Trim().Split(":")
        $t = (Get-Date -Year ([int]$p[0]) -Month ([int]$p[1]) -Day ([int]$p[2]) -Hour ([int]$p[3]) -Minute ([int]$p[4]) -Second 0).AddMinutes(3)
        # Calendar day (Sunday = 1): a band "once" alarm would be switched back on after ringing
        $day = [int]$t.DayOfWeek + 1
        $json = "[{hour:$($t.Hour),minute:$($t.Minute),days:[$day],enabled:true,title:Alarma_ring}]"
        Write-Host ("Band alarm at {0:HH:mm} phone time" -f $t)
    }
    "empty" { $json = "[]" }
}
Write-Host (Invoke-AdbShell "am broadcast -p $gb -a nodomain.freeyourgadget.gadgetbridge.command.SYNC_ALARMS --es device $Mac --es alarms '$json' --es request_id $request")
Write-Host "Sent request $request to $gb. Results: scripts\logcat.ps1 (tag ...externalevents.AlarmMirror)"
