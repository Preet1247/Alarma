# Project status

Last updated: 2026-12-11.

## Summary

| Phase | Status |
|---|---|
| 1. Baseline | source-level baseline done; **device baseline pending** (needs `collect-baseline.ps1` on your phone) |
| 2. Gadgetbridge alarm functionality | done: Band 11 support (experimental) and native alarm commands confirmed in source; third-party alarm API found insufficient and fixed/extended (6 patches) |
| 3. Samsung Clock detection | implemented: next-alarm detection (guaranteed) + provider full list (if readable and consistent) |
| 4. Integration architecture | implemented: Samsung Clock → Alarma Sync → `SYNC_ALARMS` → Gadgetbridge → band |
| 5. Sync engine | implemented: local database, content matching, duplicate prevention, retries, verification |
| 6. Background sync | implemented: system broadcasts + JobScheduler; Gadgetbridge re-applies on reconnect |
| 7. Privacy | done: no internet, no telemetry, no root, minimal permissions, backups excluded |
| 8. Testing | **automated tests pass (Gadgetbridge 75, companion 71); code review done and findings fixed; hardware tests not run** |

## Acceptance criteria

| Criterion | Status | Evidence |
|---|---|---|
| Band 11 support verified in Gadgetbridge | ✅ in source / ⏳ on device | `MiBand11Coordinator` (experimental); name fix in patch 0005 |
| Native alarm functionality verified | ✅ in source / ⏳ on device | Xiaomi command 17; test P1 decides the Band 11 variant |
| Samsung Clock alarm detection implemented | ✅ | `SamsungClock`, `EventReceiver`, `SyncJobService`; Robolectric tests |
| New alarms automatically synchronise | ✅ code + tests / ⏳ device | `SyncEngineTest`, `AlarmMirrorTest`; TEST_PLAN F1 |
| Edited alarms automatically synchronise | ✅ code + tests / ⏳ device | `changedAlarmIsSent`, planner edit tests; F2–F4 |
| Deleted alarms automatically synchronise | ✅ code + tests / ⏳ device | `deletedAlarmDisappearsFromTheList`, planner delete tests; F7 |
| Disabled alarms synchronise | ✅ code + tests / ⏳ device | disabled alarms sent with `enabled:false`; F5–F6 |
| Repeat schedules synchronise | ✅ code + tests / ⏳ device | `SamsungRepeatTest`, `DesiredStateTest`; F3 |
| Multiple alarms supported | ✅ code + tests / ⏳ device | up to the band's slot count; F8, F12 |
| No duplicate alarms | ✅ code + tests / ⏳ device | content matching; planner duplicate tests; one-time alarms never sent as band "once" alarms (no repeat ring); P3, F9 |
| Bluetooth reconnection recovery works | ✅ code + tests / ⏳ device | re-apply after every alarm-list read; R1–R2 |
| Restart recovery works | ✅ code / ⏳ device | boot receiver, persisted jobs; R3–R4 |
| Offline operation works | ✅ by design / ⏳ device | no network code or permission; R7 |
| Real Band 11 alarm tested | ❌ **not done** | needs your hardware: P2, F9 |
| Battery impact evaluated | ⏳ estimated only | event-driven; one 6-hourly job; warnings in the app for battery optimisation and unused-app pausing; B1–B3 |
| All limitations documented | ✅ | [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md) |

✅ done ⏳ waiting for hardware testing ❌ not done

## What is blocked and why

* **Hardware testing** (device baseline, P/F/R/B tests): this work was done in a cloud
  environment with no connection to your phone. Run the scripts on your Windows PC with the
  phone connected over USB; [TEST_PLAN.md](TEST_PLAN.md) lists each step and its pass rule.
* **Band 11 protocol variant**: decided by test P1. As of 2026-12-11 no upstream report mentions
  alarms on a Band 11 (see [BAND11_PROTOCOL.md](BAND11_PROTOCOL.md#upstream-reports-checked-2026-12-11)).
* **End-to-end run on an emulator**: not possible here (no hardware virtualisation).
* **Full alarm list on One UI**: decided by whether `READ_ALARM` is grantable on your phone
  (`collect-baseline.ps1`).

## Next steps

1. Run `scripts\collect-baseline.ps1`; fill in DEVICE_INFORMATION.md.
2. Install the APKs; follow README setup.
3. Run P1 → P4, then F9 (native ring), then the rest of TEST_PLAN.md; record in the hardware
   section of [TEST_RESULTS.md](TEST_RESULTS.md).
4. If P1 needs `legacy`, consider making it the default for Band 11 in patch 0002.
5. Optionally propose patches 0001, 0003–0005 upstream (your decision; 0002 belongs to PR #6910).
