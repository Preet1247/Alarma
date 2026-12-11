<#
  Phase 1 baseline: collects phone, Samsung Clock, Gadgetbridge and companion facts into a text
  file in the current directory. Read-only: changes nothing on the phone.
  Alarm labels are not collected. The band's Bluetooth address is, because setup needs it;
  remove it before sharing the file if you prefer.

  Usage: powershell -ExecutionPolicy Bypass -File scripts\collect-baseline.ps1
#>
. "$PSScriptRoot\common.ps1"
Assert-Device

$file = "baseline-$(Get-Date -Format yyyyMMdd-HHmmss).txt"
$report = New-Object System.Text.StringBuilder
function Section([string]$Title, [string]$Command) {
    [void]$report.AppendLine("== $Title")
    [void]$report.AppendLine("`$ adb shell $Command")
    try { [void]$report.AppendLine((Invoke-AdbShell $Command)) }
    catch { [void]$report.AppendLine("(failed) $($_.Exception.Message)") }
    [void]$report.AppendLine()
}

Section "Phone" "getprop ro.product.manufacturer; getprop ro.product.model; getprop ro.product.device; getprop ro.build.version.release; getprop ro.build.version.sdk; getprop ro.build.version.oneui; getprop ro.build.display.id; getprop ro.build.version.security_patch"
Section "Samsung Clock version" "dumpsys package $ClockPackage | grep -E 'versionName|versionCode|lastUpdateTime' | head -5"
Section "READ_ALARM permission definition (protection level decides whether other apps can read the alarm list)" "dumpsys package permissions com.sec.android.app.clockpackage.permission.READ_ALARM"
Section "Samsung Clock alarm provider" "dumpsys package providers | grep -B1 -A6 'com.samsung.sec.android.clockpackage' | head -30"
Section "Alarm provider readable from adb shell? (no labels)" "content query --uri content://com.samsung.sec.android.clockpackage/alarm --projection _id:active:alarmtime:repeattype:alerttime 2>&1 | head -40"
Section "Next alarm clock (Android)" "dumpsys alarm | grep -iE -A4 'next ?alarm ?clock' | head -30"
foreach ($pkg in $GadgetbridgePackages) {
    Section "Gadgetbridge $pkg" "dumpsys package $pkg | grep -E 'versionName|versionCode|firstInstallTime' | head -3"
}
Section "Companion app" "dumpsys package $CompanionPackage | grep -E 'versionName|READ_ALARM|RECEIVE_BOOT' | head -8"
Section "App standby buckets (10 = active, 50 = restricted)" "am get-standby-bucket $CompanionPackage; for p in $($GadgetbridgePackages -join ' '); do echo `$p; am get-standby-bucket `$p 2>/dev/null; done"
Section "Battery optimisation allow-list (Gadgetbridge should be listed)" "dumpsys deviceidle whitelist | grep -iE 'gadgetbridge|alarma'"
Section "Bonded Bluetooth devices (band name and address)" "dumpsys bluetooth_manager | grep -iE -B1 -A1 'Xiaomi|Band' | head -20"
Section "Companion jobs" "dumpsys jobscheduler $CompanionPackage | grep -E 'JOB #|Constraints|Required|Satisfied|Ready' | head -30"

$report.ToString() | Set-Content -Encoding UTF8 $file
Write-Host "Saved $file"
