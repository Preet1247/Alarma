# Xiaomi Smart Band 11 alarm protocol

**Status: not verified on a Smart Band 11.** Everything below comes from Gadgetbridge's Xiaomi
code, its protobuf definitions, and captures of a Smart Band 10 published in upstream PR #6910.
Band 11 is assumed to behave like Band 10 because Gadgetbridge models it as a Band 10
variant, not because anyone has shown its alarm messages. The brief says not to assume this,
so the implementation lets you switch the variant per device and the test plan starts with
the test that decides it (P1).

## Upstream reports (checked 2026-12-11)

* Upstream Gadgetbridge `master` is still at the pinned commit `00d8747a`; PR #6910 (Band 10
  alarms) is open, and its alarm code was last changed on 2026-10-02, the version in patch 0002.
* Band 11 support came with upstream PR #7054 (October 2026), tested on "Xiaomi Smart Band 11
  3C8D", hardware M2616B1, firmware 4.100.139: it connected and initialised. Issue #6919 reports
  a Chinese-market Band 11 (`miwear.watch.q66cn`) on firmware HyperOS 4.100.156.
* Later Band 11 issues (#7262, #7375, #7450, #7602) are about sleep, steps and workout parsing.
  **None of the upstream reports mentions alarms on a Band 11**, so the protocol question below
  is still open.
* The "Xiaomi Smart Band 11 Active" is a different device with its own driver
  (`MiBand11ActiveCoordinator`, generic Xiaomi code, legacy alarm protocol). Patch 0005's name
  pattern does not match it.
* The Band 11 auth key comes from the Xiaomi account; it is not a Zepp device, so Zepp-based key
  extraction does not work for it (issue #6919).

## Transport

* Bluetooth Classic SPP (`XiaomiSppSupport`), Xiaomi protobuf "Command" messages, encrypted
  after authentication with the per-device auth key. Gadgetbridge handles all of this; the
  alarm code only builds `Command` messages.
* Alarm commands: `Command.type = 17` (schedule), subtypes:

| Subtype | Meaning | Payload |
|---|---|---|
| 0 | get alarm list | reply `schedule.alarms` |
| 1 | create | `schedule.createAlarm` = `AlarmDetails` |
| 2 | edit | `schedule.editAlarm` = `AlarmInfo {id, details}` |
| 4 | delete | `schedule.deleteAlarm` = `AlarmDelete {repeated id}` |
| 5 | toggle enabled (seen on Band 10) | `schedule.editAlarm` |

## Data structures (`GBProtobufGenerator/src/main/proto/xiaomi/wear_clock.proto`)

```
message Alarms       { repeated AlarmInfo alarm = 1; optional uint32 maxAlarms = 2; ... }
message AlarmInfo    { optional uint32 id = 1; optional AlarmDetails alarmDetails = 2; }
message AlarmDetails {
  optional HourMinute time = 2;
  optional uint32 repeatMode = 3;   // 0 once, 1 daily, 5 weekly (7 monthly, 8 yearly seen)
  optional uint32 repeatFlags = 4;  // weekly only: Mon=1, Tue=2, Wed=4 ... Sun=64
  optional bool enabled = 5;
  optional uint32 smart = 7;        // 1 smart wake-up, 2 normal
}
message AlarmDelete  { repeated uint32 id = 1; }
```

| Question from the brief | Answer |
|---|---|
| Maximum alarms | reported by the band (`maxAlarms`); 10 on the captured Band 10. Gadgetbridge stores it as the slot count |
| Repeat days | `repeatMode` + `repeatFlags` bit mask, Monday = bit 0 |
| Alarm identifiers | assigned by the band on create; Gadgetbridge maps them to slot positions |
| Enable / disable | `enabled` in an edit, or the toggle subtype (Band 10) |
| Deletion | delete with a list of ids |
| Labels | **no title field**: band alarms have no label. Titles are kept in Gadgetbridge only |
| Authentication | per-device auth key (Gadgetbridge pairing); nothing extra for alarms |

## Two variants in Gadgetbridge

| | `legacy` (Mi Band 8/9 and older Xiaomi watches) | `band10` (from PR #6910) |
|---|---|---|
| ids | 1-based (slot = id − 1) | 0-based (slot = id) |
| acks | only for create | create, edit, delete, toggle (status checked) |
| enable/disable | edit | toggle subtype 5 when only `enabled` changed |
| batching | sent immediately | whole batch counted; list re-read when all acks arrived, or after 30 s |
| before first read | sent immediately | queued until the alarm list has been read |

Upstream Gadgetbridge currently uses the legacy logic for Band 10/11, and Band 10 users report
it broken (#5323: alarms "can be sent to band but cannot be read back"; PRs #6596/#6597:
id 0 and duplicates). The Alarma build defaults Band 10 **and Band 11** to the `band10`
variant and adds a per-device override:

* preference `xiaomi_alarm_protocol` = `band10`, `legacy`, or empty (model default);
* set it with `scripts\gb-alarm-protocol.ps1 -Mac … -Protocol legacy|band10|auto`
  (needs *Allow 3rd party apps to change settings*, band settings → Developer settings → Intent API), then reconnect.

## How to establish the Band 11 variant (test P1 in TEST_PLAN.md)

1. With the default (`band10`), run `scripts\gb-sync-test.ps1 -Mac … -List weekday`.
2. In the band's own Alarm app, check that exactly 06:58 Mon–Fri (on) and 09:15 Sat/Sun (off)
   exist, and in the log (`scripts\logcat.ps1`) that `AlarmMirror` reports `in_sync` with
   `verified`.
3. Run `-List empty`: both must disappear from the band.
4. If alarms are missing, duplicated, shifted to another slot, or the log shows the alarm list
   ignored while acks are pending until the 30 s timeout, switch to `legacy`, reconnect, and
   repeat. Record the result in TEST_RESULTS.md.
5. If neither works, enable Gadgetbridge *Settings → Write log files*: the log then contains a
   hex dump of every command the band sends ("Got command"). Compare ids and subtypes with the
   table above, or capture an Android Bluetooth HCI snoop log while the band's own app edits an
   alarm on a spare phone.
