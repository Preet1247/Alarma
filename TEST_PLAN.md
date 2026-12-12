# Test plan

Two levels:

* **Automated** (no hardware): JVM / Robolectric unit tests. They run in this repository's
  build and are reported in [TEST_RESULTS.md](TEST_RESULTS.md). They simulate the band and
  Samsung Clock, so **they cannot pass any hardware test below**.
* **Hardware**: your Galaxy S24 Ultra + Smart Band 11 + a Windows PC with adb. Each test
  lists exactly what counts as a pass. Record results in TEST_RESULTS.md.

## Pass rule for "the band rings"

A pass needs the **band's own alarm screen** (alarm icon and time on the band, dismiss/snooze
on the band) with vibration, at the right time, ideally with the phone in another room or
Bluetooth off at that moment (a native alarm rings without the phone). A forwarded phone
notification, or the band vibrating because the phone's alarm notification was mirrored, is a
**fail**. Turn off Gadgetbridge notification forwarding for Samsung Clock during these tests.

## Preparation (once)

1. `scripts\collect-baseline.ps1` → fill in [DEVICE_INFORMATION.md](DEVICE_INFORMATION.md).
2. Install both APKs (`scripts\install.ps1`), connect the band in Gadgetbridge (Alarma).
3. Gadgetbridge (Alarma): band settings → Developer settings → Intent API → enable *Allow 3rd
   party apps to set alarms* and (for test P1 only) *Allow 3rd party apps to change settings*.
4. Gadgetbridge battery: Android settings → Apps → Gadgetbridge (Alarma) → Battery →
   *Unrestricted*. Same for Alarma Sync. Settings → Battery → Background usage limits → *Never
   sleeping apps*: add both. For Alarma Sync, switch off pausing when unused (the app's status
   screen has a button for it if needed).
5. Note any alarms already on the band: syncing replaces them.

## P — protocol (do first)

| Id | Steps | Pass |
|---|---|---|
| P1 | `gb-sync-test.ps1 -Mac … -List weekday`, wait 30 s, look at the band's alarm list; then `-List empty` | band shows exactly 06:58 Mon–Fri (on) and 09:15 Sat+Sun (off); log shows `in_sync … verified`; after `empty` the band shows no alarms. If not: switch protocol (`gb-alarm-protocol.ps1 -Protocol legacy`), reconnect, repeat; record which variant works |
| P2 | `gb-sync-test.ps1 -List ring`; afterwards `-List empty` | band's own alarm screen 3 minutes later (pass rule above) |
| P3 | `gb-sync-test.ps1 -List weekday` twice in a row | no duplicates on the band; second run logs `in_sync` with no device changes |
| P4 | `gb-sync-test.ps1 -Stop` | log `stopped`; band alarms unchanged |

## F — functional, through Samsung Clock

Turn *Automatic sync* on in Alarma Sync (or `configure.ps1 -Mac …`). After each step run
`scripts\dump.ps1` and look at the band. "Mode" is shown in the app (full list / next alarm
only); some expectations differ by mode.

| Id | Steps in Samsung Clock | Pass (full-list mode) | Pass (next-alarm mode) |
|---|---|---|---|
| F1 | create 06:58 Mon–Fri (`samsung-clock-test.ps1 -Case weekday`) | band gets 06:58 Mon–Fri | band gets the next alarm (06:58, weekly on the weekday it next rings) |
| F2 | change F1's time to 07:05 | same band slot now 07:05; no second alarm | band alarm moves to 07:05 |
| F3 | change F1's days to Mon, Wed | repeat days updated | next ring updated |
| F4 | change F1's label | app shows new label; band unchanged (no labels on band) | — |
| F5 | disable F1 | band alarm disabled (or removed if *Keep disabled* is off) | band alarm removed or moved to the next enabled alarm |
| F6 | enable F1 again | band alarm enabled | band alarm back |
| F7 | delete F1 | band alarm removed | band alarm removed or moved to next |
| F8 | create 4 alarms (weekday, weekend, two one-time) | all 4 on band, ordered by next ring | next one only |
| F9 | one-time alarm in 3 minutes (`-Case ring`) | **band rings natively** (pass rule); after dismissing it on the phone, the band alarm is removed and does **not** ring again the next day | same |
| F10 | one-time alarm 3 days ahead | band: weekly alarm on that weekday; after it rings or is deleted, removed | same, if it is the next alarm |
| F11 | one-time alarm 10 days ahead | not on band yet; app shows "more than 7 days away"; appears 6 days before | same |
| F12 | more alarms than band slots (band reports max) | soonest N on band, rest "no free slot" | — |
| F13 | create alarm in another clock app (e.g. Google Clock) that rings before Samsung's | not synced; Samsung alarms unaffected | band keeps the last known Samsung alarm |
| F14 | snooze a ringing alarm on the phone, then look at the app | mode stays "full list" (no "did not pass the checks" note after 2 min); band list unchanged | — |

## R — recovery

| Id | Steps | Pass |
|---|---|---|
| R1 | Bluetooth off on phone; create/edit/delete alarms; Bluetooth on | app shows "queued until the band connects" while off; within ~1 min of reconnect band matches phone, status `in_sync … verified` |
| R2 | Band out of range for 10+ minutes with changes, back in range | as R1 |
| R3 | Restart phone, then change an alarm | after unlock, change reaches band without opening any app |
| R4 | Restart band (band settings → restart), then check band | Gadgetbridge reconnects; band alarms equal phone alarms; log shows a fresh `in_sync` |
| R5 | Delete an alarm **on the band** directly | restored on next reconnect / sync (phone is the source of truth) |
| R6 | Force-stop Gadgetbridge, change an alarm | app shows "no answer" after 90 s and retries; once Gadgetbridge runs again the band is updated |
| R7 | Airplane mode + Wi-Fi off (no internet), change alarms | sync works (no network used) |
| R8 | Update Alarma Sync APK | sync resumes without opening the app (`MY_PACKAGE_REPLACED`) |
| R9 | Change time zone / set the clock manually | one-time mappings recomputed (`TIME_SET`, `TIMEZONE_CHANGED`) |

## B — battery and background

| Id | Steps | Pass |
|---|---|---|
| B1 | Normal use for 48 h | Android settings → Battery: Alarma Sync well under 1 %; `dumpsys batterystats app.alarma.sync` shows no wakelock time beyond a few seconds per sync |
| B2 | `adb shell dumpsys jobscheduler app.alarma.sync` | at most: 1 periodic (6 h), 1 content trigger, optional 1 re-evaluation, optional 1 retry |
| B3 | Leave phone idle overnight (Doze) with an alarm change at night | change reaches band at the latest at the next maintenance window / when the alarm itself is set (Samsung alarms wake the device) |

## S — security and privacy

| Id | Check | Pass |
|---|---|---|
| S1 | `aapt dump permissions` on both APKs | companion: only `RECEIVE_BOOT_COMPLETED` and `READ_ALARM`; no `INTERNET` |
| S2 | Gadgetbridge mainline build | no `INTERNET` permission (upstream policy) |
| S3 | Another app sends `SYNC_ALARMS` while the switch is off | rejected (unit-tested) |
| S4 | Backups | companion excludes all data from cloud backup and device transfer |
| S5 | On the phone (Android 14+): `adb shell am broadcast -a nodomain.freeyourgadget.gadgetbridge.action.SYNC_ALARMS_STATUS -n app.alarma.sync/.StatusReceiver --es device <MAC> --es request_id x --es status failed` | app log shows "Ignored status"; status unchanged (unit-tested) |
| S6 | Diagnostics → *Battery* section, with Gadgetbridge set to *Optimised* | status screen shows the battery warning; after *Unrestricted* it disappears |
| S7 | Turn "pause app activity if unused" on for Alarma Sync, open the app | status screen shows the warning and button; the button opens that setting; after switching it off the warning disappears |
