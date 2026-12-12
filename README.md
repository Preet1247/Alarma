# Alarma: Samsung Clock → Xiaomi Smart Band 11 alarm sync via Gadgetbridge

When you create, edit, enable, disable or delete an alarm in **Samsung Clock**, the native
alarms on your **Xiaomi Smart Band 11** are updated through **Gadgetbridge**. You don't need to
open any app, and Mi Fitness, cloud services and root are not involved.

> **Status: built and unit-tested, not yet tested on real hardware.** See
> [PROJECT_STATUS.md](PROJECT_STATUS.md) and [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md). Keep
> your phone alarm as the primary alarm until the hardware tests in
> [TEST_PLAN.md](TEST_PLAN.md) pass on your devices.

It has two parts:

* **Gadgetbridge (Alarma)**: upstream Gadgetbridge 2026.11.1 plus 6 small patches. The patches
  add a `SYNC_ALARMS` intent, fix alarm sending for Xiaomi bands, add the Smart Band 10/11
  alarm protocol, and recognise more Band 11 names. Gadgetbridge stays the only app that talks
  to the band.
* **Alarma Sync**: a 55 KB companion app. It reads Samsung Clock's alarms and sends the list
  the band should hold to Gadgetbridge. It uses no internet, Bluetooth, location, notification
  or accessibility permission.

How it works: [SYNC_ARCHITECTURE.md](SYNC_ARCHITECTURE.md).

## Repository layout

| Path | Contents |
|---|---|
| `release/` | installable APKs and their SHA-256 checksums |
| `companion/` | Alarma Sync source (Android, Java, no third-party libraries) |
| `gadgetbridge/patches/` | patch series against upstream Gadgetbridge |
| `gadgetbridge/UPSTREAM_COMMIT` | the upstream commit the patches apply to |
| `gadgetbridge/build.ps1`, `build.sh` | fetch upstream, apply patches, build the APK |
| `scripts/` | adb scripts for Windows (`*.ps1`) and Linux/macOS (`alarma-adb.sh`) |
| `*.md` | analysis, architecture, test plan/results, limitations |

The original Gadgetbridge source is not copied into this repository. The build script fetches
it fresh at the pinned commit and applies the patches on top.

## Installation

### 1. Get the APKs

Either use `release/`, or build them yourself (see [Building](#building)).

The APKs in `release/` are signed with throwaway keys that no longer exist. You can install
them, but a later APK built with a different key needs an uninstall first. (Alarma Sync 1.1.0
has a different key from 1.0.0: if you installed 1.0.0, uninstall it first; only its settings
are lost.) If you plan to
update often, build with your own key.

### 2. Install Gadgetbridge (Alarma) and connect the band

The Alarma build uses its own app ID (`nodomain.freeyourgadget.gadgetbridge.alarma`), so it
installs next to an official Gadgetbridge. **Only one app may be connected to the band at a
time.**

1. If you already use Gadgetbridge with the band: open its band card, choose
   *Disconnect*, and turn off auto-reconnect, or remove the device. If you want to keep your
   activity history, export it first under *Data management*.
2. Install: `scripts\install.ps1` (with the phone connected over USB debugging), or open the
   APK on the phone.
3. Open **Gadgetbridge (Alarma)**, grant the permissions it asks for (nearby devices,
   notifications), and add the band: *+* → find "Xiaomi Smart Band 11 …" → enter your
   **auth key** (the same 32-character key you used before). If you don't have one yet, see
   Gadgetbridge's pairing documentation for Xiaomi devices; the Band 11 is not a Zepp device,
   so Zepp-based key extraction does not work for it.
4. Android settings → Apps → Gadgetbridge (Alarma) → Battery → **Unrestricted**. Also check
   Settings → Battery → Background usage limits: Gadgetbridge must not be in *Sleeping apps* or
   *Deep sleeping apps* (add it to *Never sleeping apps*).
5. In Gadgetbridge (Alarma): band settings (gear icon) → **Developer settings** → **Intent
   API** → enable **Allow 3rd party apps to set alarms**.
6. Note the band's **MAC address**. It is in the band's device info in Gadgetbridge, or in
   `scripts\collect-baseline.ps1` output.

Make sure Mi Fitness is not connected to the band.

**While sync is on, the band's alarm list is made to match Samsung Clock.** Alarms that exist
only on the band or in Gadgetbridge's alarm screen are removed at the first sync.

### 3. Install and set up Alarma Sync

1. Install `AlarmaSync-*.apk`.
2. Open it, enter the band's MAC address, tap *Save MAC address*, and switch on **Automatic
   sync**.
3. Android settings → Apps → Alarma Sync → Battery → **Unrestricted**, and add Alarma Sync to
   *Never sleeping apps* too (Settings → Battery → Background usage limits). It only runs in the
   background, so Samsung would otherwise count it as unused and put it to sleep. If the status
   screen shows a warning, the button below it opens the right settings page: the battery
   optimisation list, or Alarma Sync's page where you switch off pausing it when unused.
4. After a few seconds, the status should show *Gadgetbridge: in sync* and *Last confirmed on
   band* with a time. The *Alarms* table shows each phone alarm and its band slot.

You can do steps 2–4 from the PC instead:
`scripts\configure.ps1 -Mac AA:BB:CC:DD:EE:FF`, then `scripts\dump.ps1`.

### 4. Check that it really works

Before you rely on it, run tests **P1** and **F9** from [TEST_PLAN.md](TEST_PLAN.md).

* **P1** decides which protocol variant your Band 11 needs.
* **F9** checks that the band's own alarm screen appears at the alarm time, and not just a
  forwarded notification.

## Settings (Alarma Sync)

| Setting | Effect |
|---|---|
| Automatic sync | master switch |
| Keep disabled phone alarms as disabled band alarms | on (default): disabled alarms stay on the band, switched off; off: they are removed |
| Only sync the next alarm | never read Samsung Clock's alarm list; the band holds just the next alarm |
| Choose Gadgetbridge app | automatic (prefers the Alarma build) or a specific package |
| Stop syncing… | Gadgetbridge forgets the list and stops changing band alarms |
| Share diagnostics | text report without alarm labels, for troubleshooting |

### Status messages

| Message | Meaning / action |
|---|---|
| in sync | the band matches; "Last confirmed on band" tells when it was last read back |
| sent to band | changes were sent; confirmation follows when Gadgetbridge reads them back |
| queued until the band connects | band not connected; applied automatically on reconnect |
| rejected – Allow 3rd party apps to set alarms is disabled | enable it (step 2.5) |
| no answer | Gadgetbridge (Alarma) not running or not installed; the app retries automatically |
| band did not accept the changes | after 3 attempts the band still differs: run test P1 and see BAND11_PROTOCOL.md |
| Detection: next Samsung Clock alarm only | the full alarm list is not readable on your phone, or did not pass the checks 3 times in a row (see KNOWN_LIMITATIONS §3; *Share diagnostics* shows the reason) |
| (last read did not pass the checks; retrying) | Samsung Clock's data was inconsistent once; the band keeps its list and the app tries again in 2 minutes |
| Battery: … | Gadgetbridge is battery optimised or Android restricts Alarma Sync; follow the text |

## Building

Requirements: Git, JDK 21 (Android Studio's bundled JBR works), Android SDK with platform 36
and 37 and build-tools. On Windows, run in PowerShell:

```powershell
# Gadgetbridge (Alarma) → gadgetbridge\build\apk\
powershell -ExecutionPolicy Bypass -File gadgetbridge\build.ps1

# Alarma Sync → companion\app\build\outputs\apk\release\
cd companion
.\gradlew.bat test assembleRelease
```

On Linux/macOS, use `gadgetbridge/build.sh` and `./gradlew`.

Signing with your own key:

| Variable | Gadgetbridge (`build.ps1`/`build.sh`) | Alarma Sync (Gradle) |
|---|---|---|
| keystore file | `ALARMA_STORE_FILE` | `ALARMA_KEYSTORE` |
| keystore password | `ALARMA_STORE_PASSWORD` | `ALARMA_KEYSTORE_PASSWORD` |
| key alias | `ALARMA_KEY_ALIAS` | `ALARMA_KEY_ALIAS` |
| key password | `ALARMA_KEY_PASSWORD` | `ALARMA_KEY_PASSWORD` |

Without these, both builds use your local debug key.

Unit tests:

* companion: `cd companion; .\gradlew.bat test`
* Gadgetbridge: in the build work directory, run `gradlew :app:testMainlineDebugUnitTest --tests "*AlarmMirror*" --tests "*DeviceAlarmReceiverTest" --tests "*XiaomiScheduleServiceTest" --tests "*BluetoothNameTest"`

## ADB scripts (`scripts/`)

| Script | Purpose |
|---|---|
| `collect-baseline.ps1` | read-only device facts for DEVICE_INFORMATION.md |
| `install.ps1` | install the APKs from `release/` |
| `configure.ps1 -Mac …` | set up the companion and sync |
| `dump.ps1` | companion diagnostics (with labels, local only) and Android's next alarm |
| `logcat.ps1` | live log of the companion and Gadgetbridge alarm code |
| `samsung-clock-test.ps1 -Case weekday/weekend/ring` | create test alarms in Samsung Clock |
| `gb-sync-test.ps1 -Mac … -List weekday/ring/empty` / `-Stop` | test Gadgetbridge + band without the companion |
| `gb-alarm-protocol.ps1 -Mac … -Protocol band10/legacy/auto` | switch the Band 11 alarm protocol variant |

`alarma-adb.sh` offers the same functions on Linux/macOS/WSL.

## Privacy

* Alarma Sync has no `INTERNET` permission, no analytics, no ads and no telemetry. Its data
  (alarm list, log) is excluded from cloud backup and device transfer.
* Gadgetbridge mainline has no internet permission either.
* Alarm data goes only from Samsung Clock to the companion, then to Gadgetbridge (an
  explicit, package-targeted broadcast), then to the band.

## Licence

The Gadgetbridge patches are licensed AGPL-3.0-or-later, like Gadgetbridge. The upstream commit
and the patches in this repository are its complete corresponding source. No licence has been
chosen yet for the companion app; add one before you publish it.
