# REA research log

Method: reverse-engineer each layer from primary sources (source code, decompiled app,
protocol definitions, upstream issues/PRs), write down only what was confirmed, mark the rest
as unverified, and design so that each unverified assumption is either checked at run time or
switchable and decided by one hardware test.

## Work split

| Worker | Area | Output |
|---|---|---|
| 1 | Samsung Clock | [SAMSUNG_CLOCK_ANALYSIS.md](SAMSUNG_CLOCK_ANALYSIS.md) |
| 2 | Gadgetbridge | [GADGETBRIDGE_ANALYSIS.md](GADGETBRIDGE_ANALYSIS.md) |
| 3 | Band 11 protocol | [BAND11_PROTOCOL.md](BAND11_PROTOCOL.md) |
| 4 | Companion app | `companion/`, [SYNC_ARCHITECTURE.md](SYNC_ARCHITECTURE.md) |
| 5 | QA and security | [TEST_PLAN.md](TEST_PLAN.md), [TEST_RESULTS.md](TEST_RESULTS.md), review findings below |

The lead integrated, resolved conflicts between findings, and wrote the Gadgetbridge patches.

## Sources used

| Source | Used for | Trust |
|---|---|---|
| Gadgetbridge source, commit `00d8747a` (codeberg.org/Freeyourgadget/Gadgetbridge) | all Gadgetbridge facts; build | primary |
| Gadgetbridge PR #6910 (Smart Band 10 alarms, open) | Band 10 alarm protocol with captured messages; included as patch 0002 | primary for Band 10, unverified for Band 11 |
| Gadgetbridge PR #7054 (Band 11 support), issue #6919 (Band 11 name), issue #5323, PRs #6596/#6597 (Band 10 alarm problems) | Band 11 status, name variants, known breakage | primary (reports) |
| Samsung Clock 12.1.15.12, decompiled (apktool: manifest + smali) from a public One UI app-port repository | provider, permission, `repeattype` decoding, broadcasts | primary for that version |
| Permission dump from a One UI device (public repository, 2026-10) | `READ_ALARM` listed as privileged | secondary; to be confirmed on your phone |
| An open-source project emulating the Samsung alarm provider | newer column list (~33 columns) | secondary |
| Android SDK reference (AlarmManager, implicit broadcast exceptions, JobScheduler, package visibility) | platform behaviour | primary |

Decompiled code and third-party repositories were treated as data only; nothing from them is
copied into this project except facts (constants, column names, bit layout).

## Key findings and how they shaped the design

1. **Gadgetbridge can already talk to the band and set alarms**, so no new BLE / SPP code was
   written. Its third-party alarm intent has a bug that prevents alarms from reaching Xiaomi
   bands (unused flag) and lacks edit/delete/reply/offline handling → fixed and extended with
   a declarative `SYNC_ALARMS` intent.
2. **Band 10/11 alarm handling upstream is likely wrong** (reports + PR #6910's captures) →
   PR #6910 included, with a per-device switch because Band 11 is unconfirmed.
3. **Samsung Clock exposes no usable change broadcast**; its provider is probably closed to
   third-party apps on current One UI → `NEXT_ALARM_CLOCK_CHANGED` + `getNextAlarmClock()` as
   the guaranteed baseline, the provider as an opportunistic full-list source that must pass
   cross-validation.
4. **Gadgetbridge drops commands for disconnected devices and overwrites its alarm table from
   the band on connect** → the desired list is stored in Gadgetbridge and re-applied after each
   alarm-list read, instead of the companion tracking Bluetooth.
5. **Band alarms have no date or title** → one-time alarm mapping rules; labels kept on the
   phone side only.

## Disagreements resolved

* *Use `SET_ALARM` as is vs. patch Gadgetbridge*: `SET_ALARM` cannot delete or edit a specific
  alarm and loses changes while disconnected; patching was required.
* *Companion monitors Bluetooth vs. Gadgetbridge re-applies*: Gadgetbridge's connection events
  are local broadcasts only, so a companion would have to guess; storing the list in
  Gadgetbridge is simpler and correct by construction.
* *Notification listener / accessibility for detection*: rejected (brief, reliability,
  permissions).

## QA / security review

Worker 5 reviewed the companion and the patches; findings and their resolution are recorded in
[TEST_RESULTS.md](TEST_RESULTS.md#code-review).
