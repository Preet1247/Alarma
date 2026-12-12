# Test results

Last updated: 2026-12-11.

| Level | Result |
|---|---|
| Automated: Gadgetbridge patches | **75 / 75 pass** |
| Automated: Alarma Sync | **71 / 71 pass**, lint 0 errors |
| Builds | both release APKs built from source and inspected |
| Code review | 13 findings, all fixed (see [Code review](#code-review)) |
| **Hardware** | **not run.** No phone, band or adb connection was available to this work |

The automated tests simulate Samsung Clock, Android and the band. **They do not show that the
Band 11 accepts the alarm commands or that its alarms ring.** Only the hardware tests in
[TEST_PLAN.md](TEST_PLAN.md) can show that.

## Environment

Linux container, OpenJDK 21, Gradle 9.9.3, Android Gradle Plugin 9.5.3, Robolectric 4.18.1.
Gadgetbridge tests run on Robolectric SDK 24 (upstream's setting), except two that run on
SDK 35 to cover the Android 14+ code; companion Android tests run on SDK 35. No device, and no
emulator: this machine has no hardware virtualisation, which Android 14+ emulator images need.

## Gadgetbridge (Alarma patches)

Upstream commit `00d8747ac7b42f15ca5a859107ca5071ec0e5c9b` plus `gadgetbridge/patches/0001–0006`.
Command, in the build work directory:

```
./gradlew :app:testMainlineDebugUnitTest --tests "*AlarmMirrorPlannerTest" --tests "*AlarmMirrorTest" \
  --tests "*DeviceAlarmReceiverTest" --tests "*XiaomiScheduleServiceTest" --tests "*BluetoothNameTest"
```

| Test class | Tests | Result | What it covers |
|---|---|---|---|
| `AlarmMirrorPlannerTest` | 15 | pass | matching by content, edit in place, create in lowest free slot, delete leftovers, duplicate removal, idempotence, truncation to the slot count, smart-wake-up slots rewritten |
| `AlarmMirrorTest` | 23 | pass | permission gate, invalid input, stored while disconnected and applied after reconnect, waits for the alarm list, read-back verification, reverts changes made on the band, attempt limit, stop, pause on device problems, size/depth limits, replies only to the identified sender, no titles in replies; on SDK 35: a request without sender identity is applied but gets no replies, and replies share Gadgetbridge's identity |
| `DeviceAlarmReceiverTest` | 25 | pass | existing `SET_ALARM` / `DISMISS_ALARM` behaviour plus the unused-slot fix (patch 0001) |
| `XiaomiScheduleServiceTest` | 11 | pass | Smart Band 10 protocol with captured messages (PR #6910), legacy protocol unchanged for other bands, read-back while mirrored, out-of-range alarm IDs pause the mirror, lost alarm-list request retried once, no comparison while queued changes await acks |
| `BluetoothNameTest` | 1 | pass | Band 11 name variants (patch 0005) |
| **Total** | **75** | **75 pass** | |

Tests added by the patches: `AlarmMirrorPlannerTest` (all), `AlarmMirrorTest` (all),
2 in `DeviceAlarmReceiverTest`, 4 in `XiaomiScheduleServiceTest` (the other 7 come from PR
#6910), and 2 name cases in `BluetoothNameTest`.

### Android 14+ sender identity

Robolectric records the options a broadcast is sent with, but does not hand a sender identity to
receivers. So the tests check each side separately: both apps send with
`setShareIdentityEnabled(true)` (`onAndroid14RepliesShareGadgetbridgesIdentity`,
`requestsShareThisAppsIdentityWithGadgetbridge`), and each receiver's decision given a sender
(`repliesGoOnlyToTheIdentifiedSender`, the `StatusReceiverTest` sender cases). That Android then
delivers the sender's package was checked in the Android 14 source (`android14-release`):
`BroadcastRecord` sets `shareIdentity` from the options, and both broadcast queues
(`BroadcastQueueModernImpl`, `BroadcastQueueImpl`) pass the caller's package to dynamically
registered receivers (Gadgetbridge's) and to manifest receivers (the companion's), and grant the
receiver visibility of the sender. Not observed on a device.

## Alarma Sync (companion)

Command: `cd companion && ./gradlew testDebugUnitTest lintDebug assembleRelease`

| Test class | Tests | Result | What it covers |
|---|---|---|---|
| `SamsungRepeatTest` | 5 | pass | Samsung `repeattype` decoding (per-day formula from the decompiled app), round trip, unknown types rejected |
| `DesiredStateTest` | 14 | pass | repeating alarms, one-time alarms → that weekday (never an enabled "once"), held back beyond 7 days, past alarms skipped, disabled alarms, ordering, 64-alarm cap, daylight-saving change, labels |
| `ProviderValidatorTest` | 15 | pass | consistent data accepted; wrong time, wrong day, missing next alarm rejected; snooze accepted only after the alarm rang and up to 3 h; snoozed one-time alarm shown as off; midnight wrap |
| `JsonAndNextAlarmTest` | 7 | pass | JSON format sent to Gadgetbridge, escaping, next-alarm conversion |
| `SyncEngineTest` (Robolectric) | 16 | pass | full list from a fake Samsung Clock provider, change/delete detection, unchanged lists not re-sent, fallback to next alarm (no permission, inconsistent data, unknown schema), brief provider failure holds the band list and retries, lasting failure falls back, other apps' alarms never sent, random request IDs, one-time alarm tomorrow sent as that weekday, requests share this app's identity |
| `BatteryTest` (Robolectric) | 4 | pass | no warning when nothing is restricted; battery-optimised Gadgetbridge, restricted standby bucket, and "may be paused when unused" are reported |
| `StatusReceiverTest` (Robolectric) | 10 | pass | reply handling (verified, queued, no free slot, failed and re-sent); replies for another band, another or missing request ID, another sender, or without sender identity on Android 14+ are ignored |
| **Total** | **71** | **71 pass** | |

Lint (`lintDebug`): 0 errors, 12 warnings (target SDK not the newest, compileSdk 37 available,
an unnecessary `-v26` folder qualifier, and 9 untranslated UI strings).

### Mutation checks

To confirm that the tests detect the bugs they are meant to catch, the code was broken on
purpose and the tests re-run; the code was then restored and all tests passed again.

| Change made on purpose | Tests that failed |
|---|---|
| companion: never hold the list after a provider failure | `aBriefProviderFailureKeepsTheBandListAndRetries`, `aLastingProviderFailureFallsBackToTheNextAlarm` |
| companion: skip the sender check on replies | `replyFromAnotherAppIsIgnored`, `replyWhoseSenderIsUnknownIsIgnoredWhereAndroidCanTell` |
| companion: drop the last-known Samsung alarm when another app's alarm comes first | `anotherAppsEarlierAlarmKeepsTheLastKnownSamsungAlarm` |
| Gadgetbridge: remove each of the three schedule-service fixes (ID range, list retry, queued deferral) | the matching new `XiaomiScheduleServiceTest` test, one each |
| Gadgetbridge: read back legacy edits for every band | `otherBandsRetainTheUnverifiedLegacyAlarmMapping` (found a real bug, now gated on an active mirror) |

## Builds

Built in this environment from the sources in this repository.

| APK | Facts checked |
|---|---|
| `release/AlarmaSync-1.1.0.apk` | package `app.alarma.sync` 1.1.0 (2), minSdk 26, targetSdk 35; permissions: only `RECEIVE_BOOT_COMPLETED` and Samsung Clock's `READ_ALARM`; no `INTERNET`; exported components: launcher activity, status receiver, debug receiver (requires `DUMP`), job service (requires `BIND_JOB_SERVICE`) |
| `release/Gadgetbridge-Alarma-2026.11.1.apk` | built by `gadgetbridge/build.sh` from a clean checkout of the pinned upstream commit with the 6 patches applied (`git am`, no conflicts); package `nodomain.freeyourgadget.gadgetbridge.alarma`, version `2026.11.1-alarma`, label "Gadgetbridge (Alarma)"; no `android.permission.INTERNET` |

Both APKs are signed (APK signature schemes v2 and v3) with throwaway keys created for the
release and then deleted: Gadgetbridge with the first key (unchanged APK), Alarma Sync 1.1.0 with
a second one. SHA-256 checksums are in `release/SHA256SUMS.txt`.

## Scripts

* All PowerShell scripts parse without errors in PowerShell 7.7.1.
* A dry run of each script against a fake `adb` produced the expected adb commands and quoting
  (including the JSON passed to `gb-sync-test.ps1` and the `--eial` day list passed to
  Samsung Clock in `samsung-clock-test.ps1`). The dry run was repeated with a fake `adb` that
  prints adb's "daemon not running; starting now" message to stderr, as the real one does on
  its first call; all scripts still work.
* `gadgetbridge/build.ps1` was run under PowerShell 7 with git set to check out CRLF line
  endings (Git for Windows' default), twice in the same work directory: the patches applied and
  the result matched the tested tree exactly. The Gradle step needs Windows (`gradlew.bat`).
* Windows PowerShell 5.1 itself was not available. The scripts avoid its known pitfall
  (redirected native stderr becoming a fatal error under `$ErrorActionPreference = "Stop"`).
* Not run against a real phone.

## Code review

Worker 5 (QA and security) reviewed the companion and the Gadgetbridge patches. Every finding
was fixed and covered by a test where one is possible.

| # | Finding | Severity | Resolution |
|---|---|---|---|
| 1 | Enabled one-time alarms were sent as band "once" alarms. The band switches those off after ringing, the mirror then re-enabled them, so they would ring again the next day. Also, `in_sync` was reported as verified without a fresh read of the band. | high | One-time alarms within 7 days are always sent as weekly alarms on that weekday and removed after they ring. `verified` is only set when the comparison follows a read of the band's alarm list. |
| 2 | A single failed provider read or validation (e.g. while Samsung Clock rewrites a row, or while an alarm is snoozed) shrank the band list to the next alarm. | high | Provider mode now holds the band's list and retries after 2 minutes; it falls back only after 3 consecutive failures. Validation accepts a snooze up to 3 h after an alarm that has already rung. |
| 3 | If the band reported alarm IDs outside its slots (wrong protocol variant), the mirror would keep creating alarms. | medium | The mirror pauses and replies `failed` with the reason until a clean read. |
| 4 | With the Smart Band 10 protocol, an alarm list read while queued changes awaited acks could be compared, causing needless re-sends. | medium | The comparison waits until queued changes have been read back. |
| 5 | A lost alarm-list request left the mirror waiting until the next reconnect. | medium | The request is repeated once after 30 s. |
| 6 | The companion could build a list longer than Gadgetbridge accepts (64), which Gadgetbridge would reject as a whole. | low | The companion sends the first 64 by next ring; the rest are shown as not synced. |
| 7 | The request ID was stored after sending, so a fast reply could be taken for an older request. | low | Stored before sending. |
| 8 | Users were not told that alarms set only on the band are removed. | low | Warned in the app's setup text and in the README. |
| 9 | Any app could ask Gadgetbridge to send status replies (which describe the band's alarms) to itself, and replies contained alarm titles. | medium | On Android 14+ Gadgetbridge only replies to the identified sender and shares its own identity; the companion sends with its identity, and only accepts replies from the Gadgetbridge package it sent to. Titles were removed from replies. |
| 10 | No limit on the size or nesting of the JSON alarm list. | low | Rejected above 32 KiB or 3 levels before parsing. |
| 11 | The companion accepted replies without a request ID; request IDs were based on the clock and guessable. | low | Exact match required; IDs are random 64-bit values. |
| 12 | Battery restrictions (very common on Samsung) silently stop syncing. | medium | The status screen and diagnostics warn when Gadgetbridge is battery optimised or the companion's standby bucket is restricted, with a button to the battery settings; README covers Samsung's sleeping-app lists, which apps cannot read. |
| 13 | Found later: the companion only runs in the background, so Android's unused-app hibernation (Android 11+) and Samsung's "put unused apps to sleep" could stop it receiving broadcasts after weeks or months. | medium | The app warns when Android may pause it (`isAutoRevokeWhitelisted`) with a button to the setting; setup text, README and test plan ask for both apps in *Never sleeping apps*. Covered by `BatteryTest`. |

## Hardware tests

**None run.** Record results here when you run [TEST_PLAN.md](TEST_PLAN.md) on your devices.

Devices: Galaxy S24 Ultra (One UI ____, Android ____, Samsung Clock ____), Xiaomi Smart Band 11
(firmware ____), Gadgetbridge (Alarma) 2026.11.1-alarma, Alarma Sync 1.1.0.
Protocol variant that works (P1): ____.

| Id | Result | Notes |
|---|---|---|
| P1–P4 | not run | |
| F1–F14 | not run | |
| R1–R9 | not run | |
| B1–B3 | not run | |
| S1–S7 | S1, S2 checked on the built APKs (see Builds); S3 unit-tested; S5 unit-tested; on-device: not run | |
