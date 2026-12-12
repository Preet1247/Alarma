# Known limitations

Ordered by impact. "Unverified" means the code is written and unit-tested but has not run on
your hardware.

## 1. Nothing has been tested on real hardware yet

This project was built without access to your phone or band (no adb connection was
available). All results so far are unit tests with simulated devices. The hardware tests in
[TEST_PLAN.md](TEST_PLAN.md) are needed before relying on it for waking up. Keep your phone
alarm as the primary alarm until F9 and R1–R4 pass.

## 2. Band 11 alarm protocol variant is unverified

Gadgetbridge supports Band 11 only experimentally and nobody has published Band 11 alarm
messages. The Alarma build uses the Band 10 variant (from open upstream PR #6910) by default
and can switch to the older variant per device. Test P1 decides which one works. If neither
does, a protocol capture is needed (see [BAND11_PROTOCOL.md](BAND11_PROTOCOL.md)).

## 3. Full alarm list may be unavailable: next-alarm-only mode

Samsung Clock's alarm list is behind `READ_ALARM`, which current One UI apparently restricts to
privileged apps. If so, the companion falls back to **next-alarm mode**: the band holds only the
next Samsung alarm. Consequences:

* the band always rings for the next phone alarm, which covers the main use (waking up);
* the band does not show your other alarms, and changes to an alarm that is not the next one
  are only picked up when it becomes next;
* if another app's alarm (e.g. Google Clock, a calendar app using alarm clocks) is due first,
  Android only reports that one; the companion then keeps the last known Samsung alarm until
  it has passed.

There is no supported, non-root way around this. Accessibility-based scraping of the Samsung
Clock screen was rejected (fragile, very broad permission).

## 4. Labels do not appear on the band

The Xiaomi alarm protocol has no title field. Labels are stored and shown in the companion and
in Gadgetbridge, but not on the band.

## 5. One-time alarms are approximated

The band knows "once" (next occurrence of a time) and weekly days, not dates. One-time phone
alarms within 7 days map to a weekly band alarm on that weekday, which is removed as soon as the
phone alarm rings, changes or is deleted; further away they are held back until 6 days before.
"Once" is not used for enabled alarms because the band switches such an alarm off after ringing,
and Gadgetbridge would switch it on again to match the list, so it would ring the next day too.
If the phone is off or the companion cannot run when such an alarm rings, the weekly band alarm
could ring again a week later; the companion removes it on the next sync after the phone is back.

## 6. The phone owns all band alarm slots

While syncing is on, Gadgetbridge makes the band equal to the phone list. Alarms created on the
band itself or in Gadgetbridge's alarm screen are removed at the next sync. *Stop syncing* in
the companion (or turning off *Allow 3rd party apps to set alarms*) ends this; band alarms are
then left as they are.

## 7. Smart wake-up, snooze settings and alarm sounds are not synced

Band alarms are created as normal (not smart wake-up) alarms. Snooze, volume, vibration pattern
and sounds are band/phone settings and are not transferred. A snoozed phone alarm does not
re-arm the band alarm, except in next-alarm mode: there the snooze becomes Android's next alarm,
so the band alarm moves to the snooze time until the alarm is dismissed. How Samsung Clock stores
a snoozed alarm in its provider was not observed; the companion accepts a next ring up to 3 h after an alarm that has already rung as a
snooze, and otherwise holds the band list and retries (section 11).

## 8. Changes can be delayed

* Changes that do not affect the next alarm are seen through a JobScheduler content trigger,
  which Android batches (typically seconds, longer in Doze).
* While the band is disconnected, changes wait in Gadgetbridge until it reconnects.
* If Gadgetbridge is killed by battery optimisation, nothing reaches the band until it runs
  again; set both apps to *Unrestricted* battery use and keep them out of Samsung's *Sleeping
  apps* and *Deep sleeping apps*. The companion warns when Gadgetbridge is battery optimised or
  its own standby bucket is *rare* or *restricted*; Samsung's sleeping-app lists cannot be read
  by apps, so those are not detected.
* Alarma Sync only runs in the background, which Android and Samsung both treat as "unused":
  Android 11+ can pause (hibernate) an app that has not been opened for a few months, and
  Samsung can put unused apps to sleep. A paused or sleeping app receives no broadcasts, so
  syncing would stop without notice. The app warns when Android may pause it and links to the
  setting; add both apps to *Never sleeping apps* (Samsung's setting cannot be checked by apps).
  Opening Alarma Sync now and then also counts as use.
* If Samsung Clock's provider data does not pass the checks, the companion waits 2 minutes and
  tries again (up to 3 times) before falling back to next-alarm mode, so a change can take a few
  minutes in that case.

## 9. Separate Gadgetbridge build

The patches are not in upstream Gadgetbridge. The Alarma build has its own app id, so it can be
installed next to the official app, but only one of them should be connected to the band.
Moving to it means adding the band again with your auth key, or exporting/importing
Gadgetbridge data. Updating it means rebuilding from the patches; the APKs in `release/` are
signed with throwaway keys, so a later APK signed with a different key needs an uninstall
first (export Gadgetbridge data before that).

## 10. Security notes

* `SYNC_ALARMS` is an exported broadcast like Gadgetbridge's other intent APIs: while *Allow 3rd
  party apps to set alarms* is on, any app on the phone can set the band's alarms. This is the
  same trust model as the existing upstream alarm intents.
* On Android 14 and later Gadgetbridge sends status replies only to the app that sent the
  request (the sender must share its identity), and replies carry no alarm titles. Before
  Android 14 Gadgetbridge cannot tell who sent a request, so it replies to the named
  `reply_package`; a reply contains alarm times, not labels.
* The companion's status receiver must be exported to receive Gadgetbridge's replies. It only
  uses a reply that carries the random ID of the last request and, on Android 14 and later,
  comes from the Gadgetbridge package it sent to. A forged reply could at most change what the
  companion displays and when it retries, never the band.
* Gadgetbridge rejects alarm lists over 32 KiB, nested deeper than 3 levels or with more than 64
  alarms before acting on them.
* Diagnostics shared from the app leave out alarm labels; the adb `dump` includes them but only
  prints to your PC.

## 11. Samsung-specific behaviour assumed from an older version

The provider schema and `repeattype` decoding come from Samsung Clock 12.1.15.12. Newer
versions are only accepted after cross-checking against Android's next alarm; on mismatch the
app falls back to next-alarm mode and reports why in diagnostics.
