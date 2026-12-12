# Sync architecture

```
Samsung Clock ──(provider read / Android next-alarm)──► Alarma Sync (companion app)
                                                            │  explicit broadcast SYNC_ALARMS
                                                            │  (complete desired list, JSON)
                                                            ▼
                                              Gadgetbridge (Alarma build)
                                              AlarmMirror: store list, plan, apply
                                                            │  existing Xiaomi protobuf alarm commands
                                                            ▼     over Gadgetbridge's own connection
                                                   Xiaomi Smart Band 11
```

Gadgetbridge stays the only app talking to the band. The companion app has no Bluetooth,
location, internet, notification or accessibility permission.

## Why this shape

* **Gadgetbridge already had alarm support for the band**, but its third-party intent API
  (`SET_ALARM` / `DISMISS_ALARM`) could not do the job: no edit or delete, one alarm per intent,
  no reply, commands dropped while the band is disconnected, and a bug that stores the alarm but
  never sends it to Xiaomi bands (see [GADGETBRIDGE_ANALYSIS.md](GADGETBRIDGE_ANALYSIS.md)).
* So Gadgetbridge got a small **declarative** API instead of an imperative one: the companion
  always sends the *complete* list of alarms the band should hold. Gadgetbridge keeps that list
  and makes the band match it, now and every time it reads the band's alarms (on every
  connect). Lost messages, reconnects, band restarts and duplicate sends all converge to the
  same state without the companion tracking anything about the connection.
* Samsung Clock has no public change broadcast that third-party apps can rely on (see
  [SAMSUNG_CLOCK_ANALYSIS.md](SAMSUNG_CLOCK_ANALYSIS.md)), so the companion reacts to Android's
  `NEXT_ALARM_CLOCK_CHANGED` plus a content observer job, and reconciles on a slow timer.

## Companion app (`companion/`)

| Part | Role |
|---|---|
| `core/` (pure Java, unit-tested) | `SamsungRepeat` decodes Samsung's `repeattype`; `ProviderValidator` cross-checks the provider data against Android's next alarm; `DesiredState` builds the ordered band list; `Json` serializes it |
| `SamsungClock` | probes and reads Samsung Clock's alarm provider; reads `AlarmManager.getNextAlarmClock()` and its creator package |
| `SyncEngine` | read → build → store → send (only if changed, or every 6 h as a cheap safety net) |
| `AlarmStore` | SQLite: one row per phone alarm with band slot, mapping, sync state, timestamps; activity log (300 rows) |
| `EventReceiver` | `NEXT_ALARM_CLOCK_CHANGED`, boot, app update, time and time-zone changes |
| `SyncJobService` | JobScheduler: provider content trigger (re-armed after each run), 6-hourly reconcile, re-evaluation of far one-time alarms, reply check after 90 s with retry back-off 5/15/60/360 min, 2-minute retry after a provider read that did not pass the checks |
| `StatusReceiver` | Gadgetbridge's replies: used only if they match the band MAC and the random ID of the last request, and on Android 14+ come from the Gadgetbridge package the request went to |
| `Battery` | warns on the status screen when Gadgetbridge is battery optimised, this app is in a restricted standby bucket, or Android may pause this app when unused |
| `DebugReceiver` | adb hooks (configure / sync / dump), protected by `android.permission.DUMP` |
| `MainActivity` | setup, status, per-alarm mapping table, log, share diagnostics |

### Detection modes

1. **Full list** (`samsung_provider`): used only if `READ_ALARM` is granted *and* the decoded
   alarms agree with Android's next alarm: each enabled alarm's next ring is at its own time of
   day (±15 min) and on one of its days, and Android's next Samsung alarm is among them. A ring
   up to 3 h late is accepted only as a snooze, i.e. when the occurrence it is late for has
   already passed. If a check fails while this mode is in use, the app keeps the list the band
   already has and retries after 2 minutes (Samsung Clock may be mid-way through rewriting a
   row); after 3 consecutive failures it falls back to mode 2. The reason is shown in
   diagnostics.
2. **Next alarm only** (`next_alarm`): Android's next alarm clock, if its creator package is
   Samsung Clock. The band then holds one alarm: the next one. This needs no permission at all
   and is the guaranteed baseline.

### Mapping phone alarms to band alarms

| Phone alarm | Band alarm |
|---|---|
| repeating on some weekdays | same time, same weekdays |
| one-time, rings within 7 days | weekly on that weekday only; removed as soon as the phone alarm rings, changes or is deleted |
| one-time, more than 7 days away | not sent yet; a job re-evaluates 6 days before |
| disabled | disabled band alarm (default) or left out (setting) |
| more than 64 alarms | the first 64 by next ring time are sent (Gadgetbridge's limit); the rest are shown as not synced |
| label | sent as title; the Xiaomi alarm protocol has no title field, so the band does not show it |

An enabled one-time alarm is never sent as a band "once" alarm: the band switches such an alarm
off after it rings, the band would then differ from the list, and Gadgetbridge would switch it on
again, so it would ring again the next day.

The list is ordered by next ring time, disabled alarms last, so if the band has fewer slots than
there are phone alarms, the soonest ones win and the rest are reported as "no free slot".

## Gadgetbridge changes (`gadgetbridge/patches/`)

| Patch | Change | Upstream-able |
|---|---|---|
| 0001 | `SET_ALARM` intent: mark the chosen slot as used (fixes alarms never reaching Xiaomi bands) | yes |
| 0002 | Smart Band 10 alarm protocol from open upstream PR #6910, plus a per-device override `xiaomi_alarm_protocol` = `band10` / `legacy` | the PR is upstream's; the override is new |
| 0003 | `SYNC_ALARMS` intent + `AlarmMirror` / `AlarmMirrorPlanner` | intended as upstream-style |
| 0004 | Xiaomi schedule service notifies the mirror when alarms are read; read-back after edits while mirrored | yes |
| 0005 | Band 11 name regex also matches "Xiaomi Smart Band11 XXXX" | yes |
| 0006 | `alarma` build type (own app id and Pebble provider authority) | no, fork only |

### `SYNC_ALARMS` contract

Request: broadcast `nodomain.freeyourgadget.gadgetbridge.command.SYNC_ALARMS` to the
Gadgetbridge package, extras:

| Extra | Type | Meaning |
|---|---|---|
| `device` | String | band MAC, upper case |
| `alarms` | String | JSON array of `{"hour","minute","days":[Calendar days, SUNDAY=1],"enabled","title"}`, at most 64 |
| `request_id` | String | echoed in replies; the companion uses a random 64-bit hex value |
| `reply_package` | String | package that receives the status broadcast (optional) |
| `stop` | boolean | forget the list; band alarms stay as they are |

Reply: broadcast `nodomain.freeyourgadget.gadgetbridge.action.SYNC_ALARMS_STATUS` to
`reply_package`, extras `device`, `request_id`, `status` (`pending`, `applied`, `in_sync`,
`failed`, `rejected`, `stopped`), `message`, `slots`, `assigned` (slot per requested alarm),
`dropped`, `verified` (true only when the comparison follows a read of the band's alarm list),
`device_alarms` (times, days and enabled state; no titles).

Request checks: the `alarms` string may be at most 32 KiB and nested at most 3 levels deep;
`reply_package` must be a valid package name. On Android 14 and later the requesting app must
share its identity (`BroadcastOptions.setShareIdentityEnabled`), and replies only go to the
package that sent the request; replies in turn share Gadgetbridge's identity, so the receiver
can check where they come from (the companion does). Before Android 14 the companion relies on
the unguessable request ID.

Gated by the existing per-device switch *Allow 3rd party apps to set alarms*. Turning it off
also stops re-applying.

### Planning (`AlarmMirrorPlanner`)

Slots are matched by **content, never by position**, which is what prevents duplicates:

1. desired alarms identical to a band alarm keep that slot (nothing sent);
2. remaining desired alarms with the same hour:minute as a remaining band alarm edit it;
3. other remaining desired alarms reuse any remaining used slot (edit), else take the lowest
   free slot (create);
4. remaining used band slots are deleted.

Re-sending the same list is a no-op. Alarms the user added on the band directly are treated as
"not in the list" and removed: while syncing is on, the phone owns all band alarm slots.

### Apply / verify loop (`AlarmMirror`)

* Not connected, or the alarm list is still being read → reply `pending`; applied after the
  next read (Gadgetbridge reads alarms on every connect).
* Otherwise plan; if nothing differs → `in_sync` (verified when the band list was read in this
  connection); else store the changes in Gadgetbridge's database, send them through the normal
  device-support path, reply `applied`.
* After the band's alarm list is read again (after creates; after edits/deletes while
  mirrored; on reconnect) the list is compared again; at most 3 attempts per connection, then
  `failed`.
* Smart Band 10 protocol: a list that arrives while queued changes still await their acks is
  not compared (it would be stale); a lost list request is repeated once after 30 s.
* If the band reports alarm IDs outside its slots, the mirror pauses and replies `failed`
  instead of creating alarms again (the protocol variant may not match the band); a later clean
  read resumes it.

## Failure handling summary

| Situation | What happens |
|---|---|
| Band disconnected | Gadgetbridge keeps the list; applies it on reconnect; companion shows "queued" |
| Gadgetbridge not running / no reply | companion marks "no answer" after 90 s and retries 5, 15, 60, 360 min later |
| Samsung Clock provider briefly inconsistent | companion keeps the band list, retries after 2 min; falls back to next-alarm mode after 3 failures |
| Phone restart | `BOOT_COMPLETED` → sync; jobs are persisted |
| Band restart / factory reset | Gadgetbridge reconnects, reads alarms, re-applies the list |
| Companion uninstalled | Gadgetbridge keeps applying the last list; use *Stop syncing* first, or turn off the Gadgetbridge switch |
| Two apps use the API | last list wins; status goes to the last `reply_package` |
