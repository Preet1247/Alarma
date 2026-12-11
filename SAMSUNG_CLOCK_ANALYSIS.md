# Samsung Clock analysis

Sources: a decompiled Samsung Clock **12.1.15.12** (`versionCode 1211512000`, apktool output of a
One UI app port, `AndroidManifest.xml` and smali), a 2026 permission dump from a One UI device,
another open project that emulates the provider, and the Android SDK documentation. **Nothing
here was checked on your S24 Ultra yet**; the baseline script collects exactly the facts that
are still open (marked *verify on device*).

## Package

| Item | Value |
|---|---|
| Package | `com.sec.android.app.clockpackage` |
| Alarm provider | `com.sec.android.app.clockpackage.alarm.model.AlarmProvider` |
| Authority / URI | `com.samsung.sec.android.clockpackage`, `content://com.samsung.sec.android.clockpackage/alarm` |
| Exported | yes |
| Read permission | `com.sec.android.app.clockpackage.permission.READ_ALARM` |
| Write permission | `com.sec.android.app.clockpackage.permission.WRITE_ALARM` |
| Change notification | the provider calls `setNotificationUri`, so content observers / JobScheduler content triggers fire on changes |

### The permission question (decides detection mode)

* In 12.1.15.12's manifest `READ_ALARM` is declared `protectionLevel="normal"`: any app that
  requests it gets it.
* A permission dump from a current One UI device (2026) lists
  `com.sec.android.app.clockpackage.permission.READ_ALARM` and `WRITE_ALARM` among permissions
  whose protection level includes **privileged**. Third-party apps cannot get those.
* So on your phone the full alarm list is **probably not readable** by a normal app. The
  companion requests the permission anyway (harmless if not granted) and checks at run time.
  *Verify on device:* `collect-baseline` prints the permission's protection level and whether
  the companion was granted it.

## Alarm table (12.1.15.12)

Database `alarm.db`, table `alarm`. Columns the companion uses (it requires these and ignores
the rest; newer versions have about 33 columns):

| Column | Meaning |
|---|---|
| `_id` | row id, stable while the alarm exists → phone key `samsung:<_id>` |
| `active` | 0 = off, otherwise on |
| `alarmtime` | `hour * 100 + minute` |
| `repeattype` | days + type, see below |
| `alerttime` | next ring, epoch ms |
| `name` | label |
| `createtime` | creation time (not used) |

### `repeattype`

From smali `com/sec/android/app/clockpackage/m/s/g.smali` (`AlarmItemUtil.getNextOrPrevAlertDayOffset`):
day `d` (`Calendar.DAY_OF_WEEK`, Sunday = 1) is active when

```
((repeattype >> 4) & (0x10000000 >> (4 * d))) > 0
```

so each day has a nibble, Sunday at bit 28 down to Saturday at bit 4. The low nibble is the
type: `1` = once, `5` = weekly. Example: Monday–Friday weekly = `0x01111105`.
Implemented in `core/SamsungRepeat.java`, unit-tested in `SamsungRepeatTest`. Other type values
are treated as unknown and make the provider read fail over to next-alarm mode.

Because this layout was derived from an older version, every provider read is cross-checked
with Android's own next-alarm data (`core/ProviderValidator.java`) before it is trusted. How a
snoozed alarm appears in the provider (whether `alerttime` moves to the snooze time, and whether
a snoozed one-time alarm stays `active`) was not visible in the decompiled code paths reviewed,
so the validator accepts either: a next ring up to 3 h after an occurrence that has already
passed counts as a snooze.

## Broadcasts and intents

| Mechanism | Usable by a third-party app? |
|---|---|
| `com.samsung.sec.android.clockpackage.alarm.NOTIFY_ALARM_CHANGE` | no: `AlarmProvider` sends it through a bundled copy of `LocalBroadcastManager` (`common/util/l.smali`), so it never leaves the app |
| `com.sec.android.widgetapp.alarmclock.NOTIFY_ALARM_CHANGE_WIDGET` | implicit broadcast; manifest receivers of other apps do not get implicit broadcasts on Android 8+; not used |
| `ALARM_ALERT` / alarm ringing broadcasts | only when an alarm rings; not useful for edits |
| `android.app.action.NEXT_ALARM_CLOCK_CHANGED` (Android) | **yes**: Samsung Clock schedules its alarms with `AlarmManager.setAlarmClock()`, so Android sends this whenever the *next* alarm changes. It is on the implicit-broadcast exemption list. Used as the main trigger |
| `AlarmManager.getNextAlarmClock()` | yes: trigger time, and `getShowIntent().getCreatorPackage()` identifies Samsung Clock reliably (cannot be spoofed) |
| `android.intent.action.SET_ALARM` / `SHOW_ALARMS` / `DISMISS_ALARM` | Samsung Clock handles them; used by the test scripts to create alarms. They cannot list, edit or delete existing alarms without the UI |

### What each detection path sees

| Change in Samsung Clock | `NEXT_ALARM_CLOCK_CHANGED` | provider content trigger |
|---|---|---|
| create / edit / enable / disable / delete the alarm that is (or becomes) next | yes | yes |
| change an alarm that is not the next one | no | yes |
| change only a label | no | yes |

So in next-alarm mode every change that affects *the next ring* is seen at once, and in
full-list mode every change is seen (the content trigger has a small built-in delay).

## Approaches rejected

* **Notification access**: alarm notifications appear only shortly before ringing; they do not
  describe the alarm list. Rejected, as the brief requires.
* **Accessibility service** reading Samsung Clock's screen: fragile, breaks with UI updates,
  very broad permission, and Google Play/Android increasingly restrict it. Not needed, since
  the next-alarm path covers the important case. Not implemented.
* **Root / reading `alarm.db` directly**: excluded by the brief.
* **Samsung Clock's backup/restore (`BACKUP_RESTORE_ALARM`)**: privileged.
