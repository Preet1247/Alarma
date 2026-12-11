#!/usr/bin/env bash
# Alarma adb helper for Linux / macOS / WSL. Same functions as the PowerShell scripts.
#
#   ./alarma-adb.sh baseline                 collect device facts into baseline-*.txt (read-only)
#   ./alarma-adb.sh install [release-dir]    install the APKs
#   ./alarma-adb.sh configure MAC [auto|next_alarm]
#   ./alarma-adb.sh dump                     companion diagnostics + Android's next alarm
#   ./alarma-adb.sh logcat                   stream relevant log lines (Ctrl+C to stop)
#   ./alarma-adb.sh protocol MAC band10|legacy|auto
#   ./alarma-adb.sh gb-sync MAC weekday|ring|empty|stop
#   ./alarma-adb.sh clock-test weekday|weekend|ring
set -euo pipefail

ADB="${ADB:-adb}"
COMPANION=app.alarma.sync
CLOCK=com.sec.android.app.clockpackage
GB_PACKAGES="nodomain.freeyourgadget.gadgetbridge.alarma nodomain.freeyourgadget.gadgetbridge nodomain.freeyourgadget.gadgetbridge.nightly nodomain.freeyourgadget.gadgetbridge.nightly_nopebble"
EXTRA=android.intent.extra.alarm
HERE="$(cd "$(dirname "$0")" && pwd)"

die() { echo "$*" >&2; exit 1; }
sh_() { "$ADB" shell "$1"; }
need_device() { [ "$("$ADB" get-state 2>/dev/null)" = device ] || die "No phone connected (enable USB debugging)."; }
check_mac() { [[ "$1" =~ ^([0-9A-F]{2}:){5}[0-9A-F]{2}$ ]] || die "MAC must look like AA:BB:CC:DD:EE:FF (upper case)"; }
gb_package() {
    local installed; installed="$(sh_ "pm list packages nodomain.freeyourgadget.gadgetbridge" | tr -d '\r')"
    for p in $GB_PACKAGES; do
        if grep -qx "package:$p" <<<"$installed"; then echo "$p"; return; fi
    done
    die "Gadgetbridge is not installed"
}
# Phone time 3 minutes from now: hour, minute and Calendar weekday (Sunday = 1).
in_3_minutes() {
    local now; now="$(sh_ "date +%H:%M:%w" | tr -d '\r')"
    local h=${now%%:*} rest=${now#*:}; local m=${rest%%:*} w=${rest#*:}
    local total=$(( 10#$h * 60 + 10#$m + 3 ))
    echo "$(( (total % 1440) / 60 )) $(( total % 60 )) $(( (10#$w + total / 1440) % 7 + 1 ))"
}

section() { echo "== $1"; echo "\$ adb shell $2"; sh_ "$2" 2>&1 || echo "(failed)"; echo; }

cmd="${1:-}"; shift || true
need_device
case "$cmd" in
baseline)
    out="baseline-$(date +%Y%m%d-%H%M%S).txt"
    {
        section "Phone" "getprop ro.product.manufacturer; getprop ro.product.model; getprop ro.product.device; getprop ro.build.version.release; getprop ro.build.version.sdk; getprop ro.build.version.oneui; getprop ro.build.display.id; getprop ro.build.version.security_patch"
        section "Samsung Clock version" "dumpsys package $CLOCK | grep -E 'versionName|versionCode|lastUpdateTime' | head -5"
        section "READ_ALARM permission definition" "dumpsys package permissions com.sec.android.app.clockpackage.permission.READ_ALARM"
        section "Samsung Clock alarm provider" "dumpsys package providers | grep -B1 -A6 'com.samsung.sec.android.clockpackage' | head -30"
        section "Alarm provider readable from adb shell? (no labels)" "content query --uri content://com.samsung.sec.android.clockpackage/alarm --projection _id:active:alarmtime:repeattype:alerttime 2>&1 | head -40"
        section "Next alarm clock (Android)" "dumpsys alarm | grep -iE -A4 'next ?alarm ?clock' | head -30"
        for p in $GB_PACKAGES; do section "Gadgetbridge $p" "dumpsys package $p | grep -E 'versionName|versionCode|firstInstallTime' | head -3"; done
        section "Companion app" "dumpsys package $COMPANION | grep -E 'versionName|READ_ALARM|RECEIVE_BOOT' | head -8"
        section "App standby buckets" "am get-standby-bucket $COMPANION; for p in $GB_PACKAGES; do echo \$p; am get-standby-bucket \$p 2>/dev/null; done"
        section "Battery optimisation allow-list" "dumpsys deviceidle whitelist | grep -iE 'gadgetbridge|alarma'"
        section "Bonded Bluetooth devices" "dumpsys bluetooth_manager | grep -iE -B1 -A1 'Xiaomi|Band' | head -20"
        section "Companion jobs" "dumpsys jobscheduler $COMPANION | grep -E 'JOB #|Constraints|Required|Satisfied|Ready' | head -30"
    } > "$out"
    echo "Saved $out" ;;
install)
    dir="${1:-$HERE/../release}"
    for apk in "$dir"/*.apk; do echo "Installing $apk"; "$ADB" install -r "$apk"; done ;;
configure)
    mac="${1:-}"; mode="${2:-auto}"; check_mac "$mac"
    sh_ "am broadcast -n $COMPANION/.DebugReceiver -a app.alarma.sync.debug.CONFIGURE --es mac $mac --ez enabled true --es mode $mode"
    sleep 1
    sh_ "am broadcast -n $COMPANION/.DebugReceiver -a app.alarma.sync.debug.SYNC"
    echo "Now enable 'Allow 3rd party apps to set alarms' for the band in Gadgetbridge, then run: $0 dump" ;;
dump)
    "$ADB" logcat -c
    sh_ "am broadcast -n $COMPANION/.DebugReceiver -a app.alarma.sync.debug.DUMP" >/dev/null
    sleep 2
    "$ADB" logcat -d -s AlarmaSync:I | tr -d '\r' | grep ' DUMP ' | sed 's/.* DUMP //'
    echo; echo "== Android next alarm clock"
    sh_ "dumpsys alarm | grep -iE -A4 'next ?alarm ?clock' | head -12" ;;
logcat)
    out="logcat-$(date +%Y%m%d-%H%M%S).txt"; echo "Logging to $out (Ctrl+C to stop)"
    "$ADB" logcat -v time | grep --line-buffered -E 'AlarmaSync|AlarmMirror|DeviceAlarmReceiver|XiaomiScheduleService|XiaomiSupport|NEXT_ALARM|clockpackage' | tee "$out" ;;
protocol)
    mac="${1:-}"; proto="${2:-}"; check_mac "$mac"
    case "$proto" in band10|legacy) value="$proto" ;; auto) value="" ;; *) die "protocol: band10|legacy|auto" ;; esac
    sh_ "am broadcast -p $(gb_package) -a nodomain.freeyourgadget.gadgetbridge.action.SET_DEVICE_SETTING --es device $mac --es key xiaomi_alarm_protocol --es value '$value'"
    echo "Disconnect and reconnect the band in Gadgetbridge now." ;;
gb-sync)
    mac="${1:-}"; list="${2:-weekday}"; check_mac "$mac"; gb="$(gb_package)"; req="adb$(date +%H%M%S)"
    case "$list" in
        weekday) json="[{hour:6,minute:58,days:[2,3,4,5,6],enabled:true,title:Alarma_T1},{hour:9,minute:15,days:[7,1],enabled:false,title:Alarma_T2}]" ;;
        ring) read -r h m d < <(in_3_minutes); json="[{hour:$h,minute:$m,days:[$d],enabled:true,title:Alarma_ring}]"; printf 'Band alarm at %02d:%02d (weekday %d; send "empty" afterwards)\n' "$h" "$m" "$d" ;;
        empty) json="[]" ;;
        stop) sh_ "am broadcast -p $gb -a nodomain.freeyourgadget.gadgetbridge.command.SYNC_ALARMS --es device $mac --ez stop true --es request_id $req"; exit 0 ;;
        *) die "list: weekday|ring|empty|stop" ;;
    esac
    sh_ "am broadcast -p $gb -a nodomain.freeyourgadget.gadgetbridge.command.SYNC_ALARMS --es device $mac --es alarms '$json' --es request_id $req" ;;
clock-test)
    case "${1:-weekday}" in
        weekday) h=6; m=58; days="--eial $EXTRA.DAYS 2,3,4,5,6"; label=Alarma_test_weekday ;;
        weekend) h=9; m=15; days="--eial $EXTRA.DAYS 7,1"; label=Alarma_test_weekend ;;
        ring) read -r h m _ < <(in_3_minutes); days=""; label=Alarma_test_ring ;;
        *) die "case: weekday|weekend|ring" ;;
    esac
    printf 'Creating Samsung Clock alarm %02d:%02d %s\n' "$h" "$m" "$label"
    sh_ "am start -a android.intent.action.SET_ALARM -p $CLOCK --ei $EXTRA.HOUR $h --ei $EXTRA.MINUTES $m --es $EXTRA.MESSAGE $label --ez $EXTRA.SKIP_UI true $days"
    echo "Waiting 20 s..."; sleep 20; "$0" dump ;;
*)
    sed -n '2,12p' "$0"; exit 1 ;;
esac
