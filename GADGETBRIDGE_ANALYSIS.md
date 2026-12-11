# Gadgetbridge analysis

Upstream: <https://codeberg.org/Freeyourgadget/Gadgetbridge>, commit
`00d8747ac7b42f15ca5a859107ca5071ec0e5c9b` (2026-11-08), version **2026.11.1** (versionCode 257).
Pinned in [gadgetbridge/UPSTREAM_COMMIT](gadgetbridge/UPSTREAM_COMMIT). Every statement below was
checked in that source; open upstream PRs and issues are named where they were used.

## Answers to the Phase 2 questions

| # | Question | Answer (upstream) | After the Alarma patches |
|---|---|---|---|
| 1 | Band 11 support? | **Yes, experimental**: `devices/xiaomi/watches/MiBand11Coordinator` extends `MiBand10Coordinator`, `isExperimental() = true`, added by PR #7054 (tested 3C8D, firmware 4.100.139). Name regex `^Xiaomi Smart Band 11 [0-9A-F]{4}$` misses units that advertise "Xiaomi Smart Band11 XXXX" (issue #6919, firmware 4.100.156) | regex also accepts the no-space form (patch 0005) |
| 2 | Create native alarms? | yes, via the in-app alarm screen (`XiaomiScheduleService`, protobuf command 17) | same, plus `SYNC_ALARMS` |
| 3 | Edit alarms? | yes, in-app | in-app and via `SYNC_ALARMS` |
| 4 | Delete alarms? | yes, in-app (unused slot → delete command) | in-app and via `SYNC_ALARMS` |
| 5 | Repeat days? | yes: once / daily / weekly with day mask | same |
| 6 | Can another app request alarm updates? | partly: `SET_ALARM` / `DISMISS_ALARM` intents (since 0.92.0), see below | `SYNC_ALARMS` (complete list, reply, survives disconnects) |
| 7 | Integration interface? | broadcast intents registered at run time by `DeviceReceiversManager` while the Gadgetbridge service runs; no content provider, bound service or plugin API for alarms | — |
| 8 | Reuse an existing service? | yes: the new code calls the same `deviceService().onSetAlarms()` path and database as the alarm screen; no new Bluetooth code | — |
| 9 | Band 11 firmware accepts the commands? | **unverified**: no upstream report mentions Band 11 alarms; Band 10 alarms are reported broken upstream (#5323) and fixed only in open PR #6910 | patch 0002 brings in PR #6910; protocol variant switchable per device (see [BAND11_PROTOCOL.md](BAND11_PROTOCOL.md)) |

## Existing alarm intent API (upstream)

`externalevents/DeviceAlarmReceiver`:

* actions `nodomain.freeyourgadget.gadgetbridge.command.SET_ALARM` and `.DISMISS_ALARM`;
  extras `device` (MAC), `hour`, `minutes`, `days` (Calendar ints), `title`, `mode`
  (`all` / `time` / `title`);
* gated by the per-device preference `third_party_apps_set_alarms`
  (*Allow 3rd party apps to set alarms*, under the device's Intent API settings, shown when the
  device has alarm slots);
* registered with `RECEIVER_EXPORTED` in `DeviceReceiversManager.registerReceivers()`, so it
  only works while Gadgetbridge's service is running;
* no reply, no way to edit or delete a specific alarm, one alarm per intent.

Problems found for this project:

1. **Alarms never reach Xiaomi bands.** `SET_ALARM` enables a free slot but never calls
   `setUnused(false)`. Xiaomi's `handleAlarms` marks slots the band does not report as unused,
   and `sendAlarms` skips unused slots, so the alarm is stored in the database but never sent.
   (Also reported independently in open PR #6910.) Fixed in patch 0001, with tests.
2. **Commands while disconnected are lost.** `DeviceCommunicationService` drops commands for
   devices that are not connected (`DeviceNotFoundException`), and on connect Xiaomi's
   `initialize()` reads the band's alarms and overwrites the database with them.
3. **No synchronisation semantics**: the caller cannot know slots, cannot remove an alarm it
   created, and gets no confirmation.

These are why the project adds the declarative `SYNC_ALARMS` API (patch 0003) instead of
building on `SET_ALARM`.

## Relevant internals

| Area | Where | Notes |
|---|---|---|
| Alarm entity | `entities/Alarm` (greenDAO), `DBHelper.getAlarms*` | position, enabled, unused, smartWakeup, repetition mask (Mon=1 … Sun=64), hour, minute, title |
| Alarm slots | `XiaomiCoordinator.getAlarmSlotCount()` | from the band (`PREF_ALARM_SLOTS`, `maxAlarms` in the alarm list reply) |
| Save → device | `ACTION_SAVE_ALARMS` local broadcast; `GBApplication.deviceService(device).onSetAlarms()` | same path as the alarm screen |
| Xiaomi alarms | `service/devices/xiaomi/services/XiaomiScheduleService` | command type 17; get 0, create 1, edit 2, delete 4 (toggle 5 on Band 10) |
| Connection | `XiaomiSupport` → `XiaomiSppSupport` | Band 10/11 use Bluetooth Classic SPP (protocol V1/V2 negotiated); authentication with the per-device `authkey` (32 hex chars, obtained from Xiaomi's account, entered once when pairing) |
| Device events | `GBDevice.sendDeviceUpdateIntent` | local broadcasts only: other apps cannot observe connection state, so the companion does not try |
| Device settings intent | `externalevents/DeviceSettingsReceiver` (`SET_DEVICE_SETTING`) | gated by `third_party_apps_set_settings`; used by the scripts to switch the alarm protocol variant |

## Decision

Reuse Gadgetbridge's connection, database and Xiaomi alarm code; add one declarative intent
on top. No second Bluetooth stack, no protocol code in the companion. The patches follow
upstream style (Java, AGPL headers, Robolectric tests) so they can be proposed upstream; only
patch 0006 (build type) is fork-specific.

## Tests added (Robolectric / JUnit, run with `:app:testMainlineDebugUnitTest`)

| Test class | Tests | Covers |
|---|---|---|
| `AlarmMirrorPlannerTest` | 15 | content matching, edit vs create vs delete, duplicates, slot limits, titles, smart-wakeup slots |
| `AlarmMirrorTest` | 23 | intent validation, permission gate, pending while disconnected, apply, in-sync verification (only after a read-back), re-apply after fetch, attempt limit, stop, pause on device problems, input size/depth limits, replies only to the identified sender, no titles in replies; two run on SDK 35 for the Android 14+ identity checks |
| `DeviceAlarmReceiverTest` | 25 (2 new) | the unused-slot fix |
| `XiaomiScheduleServiceTest` | 11 (from PR #6910, 4 new) | Band 10 protocol with captured messages; legacy behaviour unchanged; read-back while mirrored; out-of-range IDs pause the mirror; lost list request retried once; no comparison while queued changes await acks |
| `BluetoothNameTest` | 1 (2 new names) | Band 11 name variants |

Result: 75 / 75 pass (see [TEST_RESULTS.md](TEST_RESULTS.md)). These simulate the band; they do
not prove the band accepts the commands.
