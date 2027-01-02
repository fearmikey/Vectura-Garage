# Decisions

Design decisions that aren't obvious from the code, numbered so later changes can refer to them.

## D4. Automatic trips: how a trip starts from the background on Android 14-17 (#113 phase 3)

**Problem.** "Start trips automatically" has to start `TripTrackingService` (a `location` foreground
service) when the phone connects to the car's Bluetooth, usually with the app closed. Two separate
Android rules apply:

1. **Background FGS start (Android 12+).** `startForegroundService()` from the background throws
   `ForegroundServiceStartNotAllowedException` unless one of the listed exemptions applies.
2. **While-in-use location (Android 11+, enforced as a `SecurityException` at `startForeground()` on
   Android 14+ for apps targeting 34+).** A `location` FGS created while the app isn't visible only
   gets location if the app holds `ACCESS_BACKGROUND_LOCATION`, or the start falls under the short
   while-in-use exemption list (notification/widget tap, system component, visible app's
   PendingIntent, device owner, ...). In AOSP this is `ForegroundServiceTypePolicy`: the location
   app-op must be `MODE_ALLOWED` ("all the time"); `MODE_FOREGROUND` ("while using the app") only
   passes when `ActiveServices.shouldAllowFgsWhileInUsePermissionLocked` allows while-in-use.

**Options compared.**

| | A: CompanionDeviceManager | B: ACL broadcast receiver (chosen) |
|---|---|---|
| Wake-up | `startObservingDevicePresence()` + `CompanionDeviceService` bound on presence (classic BT connect events only reliable on Android 13+; `EVENT_BT_CONNECTED` is API 36) | Manifest receiver for `ACTION_ACL_CONNECTED/DISCONNECTED` (on the implicit-broadcast exception list, works on every supported version) |
| Rule 1 (BG start) | Exempt with `REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND` (new manifest permission) | Exempt: the Bluetooth stack sends ACL broadcasts with a 20 s FGS temp allowlist (`Utils.getTempBroadcastOptions()`, `PowerExemptionManager.REASON_BLUETOOTH_BROADCAST`, AOSP android14-release through main) |
| Rule 2 (location) | **Not exempt.** CDM is not on the while-in-use list (`shouldAllowFgsWhileInUsePermissionLocked` has no companion case), so it still needs `ACCESS_BACKGROUND_LOCATION` | Not exempt either: needs `ACCESS_BACKGROUND_LOCATION` |
| User flow | System association dialog per car + the location prompt | Pick a paired device in the app + the location prompt |
| Permissions | `BLUETOOTH_CONNECT` (already declared for OBD2), `REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND`, `ACCESS_BACKGROUND_LOCATION`, `uses-feature companion_device_setup` | `BLUETOOTH_CONNECT` (already declared), `ACCESS_BACKGROUND_LOCATION` |

Neither option avoids "Allow all the time": no Play-Services-free path gives a background-started
GPS service location access without it (activity recognition/geofence exemptions need Play
Services). CDM would add one more permission, a system dialog and a bound service for no gain, so
**B** is the least-permission option.

**Fallback without "Allow all the time".** The one new permission stays optional. Without it, a car
connection posts a "Connected to <car>: Start trip?" notification; tapping **Start trip**
(`PendingIntent.getForegroundService`) counts as a notification interaction, which exempts both
rules, so the trip records normally. Stopping never needs an exemption (the service is already in
the foreground), so the automatic stop works in both modes. If Android refuses a background start
anyway (`ForegroundServiceStartNotAllowedException`, or the `SecurityException` at
`startForeground()`), the coordinator falls back to the same notification. When the app itself is
on screen at connect time, it starts directly (while-in-use applies).

**Other details.** The receiver is `android:enabled="false"` in the manifest and only enabled
while at least one vehicle has a car device, so nobody's headphones wake the app when the feature
is unused. `BLUETOOTH_CONNECT` is a runtime permission on Android 12+ (needed to receive ACL
broadcasts and list paired devices); Android 10/11 use the install-time `BLUETOOTH` permission.
The trip notification is the existing ongoing `location` FGS notification (always shown while
recording) and says the trip was started automatically.

## D5. Automatic trips: which vehicle, and the disconnect grace period (#113 phase 3)

* **One car device per vehicle, one vehicle per device.** Picking a device that another vehicle uses
  moves it (the picker says so). The state machine ignores a device that still maps to two vehicles.
* **Hand-started trips are never touched.** A car connecting while a trip runs that the user started
  doesn't take it over, and its disconnect doesn't stop it.
* **Grace period: 5 minutes** (`AutoTripMachine.DEFAULT_GRACE_MILLIS`). When the car disconnects the
  trip keeps going; reconnecting within the grace period continues the same trip. The issue
  suggested about 2 minutes, but a fuel stop with the engine off usually takes longer than that, and
  a longer grace costs nothing in the data: while the timer runs no distance is counted (the
  anchor fix is kept, so if the car drives on after reconnecting the gap is counted from where it
  stopped), and when the timer runs out the trip is saved with its end time **backdated to the
  disconnect**. The only cost is the notification and GPS staying on a few minutes longer at home.
  "Keep recording" on the notification cancels the automatic stop for that trip.
* **Switching cars within the grace period** (park one, drive off in another): the first trip is
  saved, ending at its disconnect, and the service keeps recording for the second vehicle.
* **Dual-mode head units:** Bluetooth LE links come and go independently of the car's classic link,
  so LE ACL events of dual-mode devices are ignored; LE-only devices count by their LE link.
* The grace timer is a coroutine in the running service plus an inexact `setAndAllowWhileIdle`
  alarm as a doze backstop (no exact-alarm permission). A late timer only delays the notification;
  the saved end time is still the disconnect.
* All of this lives in `AutoTripMachine` (pure Kotlin, JVM-tested); its state is persisted, so a
  process death between Bluetooth events doesn't lose it, and a stale "recording" state is dropped
  when no trip is actually running.

## D6. Automatic trips: storage and the notification Stop (#113 phase 3)

* The chosen car device (Bluetooth address + name) is stored per vehicle **uuid** in its own
  DataStore file (`auto_trip`), not in the database or the shared settings: a pairing belongs to
  this phone, so it never syncs to Vectura Garage Server or other phones, isn't in backups, and is
  excluded from phone-to-phone transfer (`data_extraction_rules.xml`). No schema change.
* The trip notification's **Stop & Save** now opens a "Stop and save this trip?" confirmation for
  every GPS trip, not only automatic ones (owner's rule: destructive actions outside the main
  screen ask first). Stop on the Trips tab itself still stops at once. Exception: the "Stop trip" shortcut (D27).

## D7. Trip distances are stored in canonical miles; older rows are read once in the unit active at upgrade

**Problem.** Trips stored `calculatedDistance` as the number typed (or measured by GPS) in the unit
active at save time, and the Trip Logger showed it with whatever unit was current: a 46 mi trip read
"46.0 km" after switching to metric, and the GPS-distance-on-fill-ups figures (#113) were off by
1.609 after a switch. Every other distance in the database (fuel/maintenance/charging odometers) is
canonical miles converted only for display, and Vectura Garage Server already reads trip
`calculatedDistance` as miles (it computes it as `endOdometer - startOdometer` from its miles
odometer fields) and `reimbursementRate` as "Rate per mile".

**Decision: no schema change.** Trips follow the same convention (`data/trip/TripUnits.kt`):

* `calculatedDistance` is miles and `reimbursementRate` is money per mile. The Trip dialog shows
  and parses both in the current unit (km and per km for metric; UK mixed counts miles), keeping
  the stored value exactly when a field is saved untouched; an untouched edit isn't saved at all.
  TripTrackingService (hand-started and automatic trips) stores meters / 1609.344 and converts the
  Settings rate (which is per displayed unit, see `mileageRateAfterUnitChange`) to per mile.
  The reimbursement amount is miles x rate per mile, the same number in every unit.
  GpsDistanceCalculator.tripSpans reads the same miles.
* **Marker.** A canonical row has `endOdometer - startOdometer == calculatedDistance` (tolerance
  1e-6 mi): the app writes `endOdometer = startOdometer + miles` (start stays 0 for app trips, a
  server-entered start odometer is kept), and server-created trips already satisfy it. Rows from
  older app versions have both odometers 0 and a distance > 0, so they don't. The marker travels in
  existing synced columns, so it reaches every phone, the server and backups without a server change.
* **Older rows (unknown unit).** Until rewritten, a non-canonical row is read in the phone's current
  unit (what older versions showed). `TripUnitNormalizer` rewrites every non-canonical row into
  canonical form, reading it in the unit active at that moment: distance and rate are converted
  together, so the amount the old version showed is kept. It runs at app start (so: once at upgrade,
  and after restoring an older backup, since a restore restarts the app), at the start of each
  Garage Server sync cycle, and before a unit switch in Settings. Each rewrite is an ordinary edit
  (the sync triggers stamp and queue it), and a rewritten row is canonical, so no phone ever
  converts it again: running the pass any number of times, on any phone, converts nothing twice.
* **Mixed units across synced phones.** The first updated phone that sees an older row decides its
  unit for everyone; the others receive the canonical row and leave it alone. With settings sync on
  (the default) both phones share the unit, so that is the unit the trips were typed in. With
  settings sync off and different units, an older row logged on the other phone gets this phone's
  unit; those rows were already shown wrong on one of the two phones before this change, and nothing
  in the data says which phone typed them. A row edited later on a phone still running an older
  version is non-canonical again and is read once more, in the unit of the updated phone that pulls it.
* **Why not a unit column (DB v50).** A per-row unit column needs a server change and still can't
  label the rows older phones keep writing (they don't know the column), so it doesn't remove the
  mixed-version case; the odometer-span marker gets the same idempotency with no migration.
* LubeLogger has no trip records (nothing mapped). CSV imports don't create trips. Backups carry the
  rows as stored; an older backup is converted by the pass after the restore restarts the app.

## D11. Unknown mileage, never-logged schedule tasks and the odometer order check (persona round 2)

**Blank mileage = unknown, with no schema change.** `MaintenanceRecord.mileage` is `REAL NOT NULL`. A
nullable column (DB v50) would need a migration, a server schema bump and sync changes for every
older phone. The app already stored a blank Mileage as `0.0` and already read `<= 0` as unknown in
several places (the edit form shows it blank, `findConflict` and `knownMileage` skip it), so the
fix makes every remaining consumer read it the same way: the schedule engine uses such a record for
the date-based due point only (`lastServiceMileageUnknown`; a newer unknown-mileage record beats an
older known one, because it is the real last service), the timeline and PDF leave the mileage out,
and trip-distance and GPS bases skip it. Existing 0-mileage records are fixed the moment the app
reads them, with no migration. Rejected: requiring the field (people who don't know it would type 0
or guess) and defaulting to the latest reading (an older receipt would silently get a too-high
mileage and a wrong due point). Cost: a real reading of 0 (a new car at delivery) also reads as
unknown, which changes nothing useful.

**Never-logged tasks get no due point.** Projecting "due at the next round multiple of the interval"
for a task with no history said "On track" for a 150,000-mile car that never logged a timing belt.
The engine now returns `neverLogged = true` with no due mileage or date. Its status stays `OK` so
reminders, badges, widgets and the dashboard count ignore it without each needing a new case; the
Schedule card shows the interval, "Never logged. When was it last done?" and a neutral "No record
yet" chip, with Log now. These cards sort after the tracked ones.

**One order check everywhere.** The maintenance, fuel and charging forms and both odometer dialogs
use `OdometerReadings.findConflict`: compare only with readings from earlier days (must not be
higher) and later days (must not be lower). Same-day readings carry no reliable time (a record's
time is when it was typed), so they never conflict, except for an entry that stands for the
odometer right now (`currentReading`: the Update odometer dialog and a GPS-estimated fill-up). The
initial mileage has no date, so it is only checked for entries dated today or later. Hint text is
neutral ("119,402 mi was logged earlier, on Dec 23, 2026", not an error color) and the confirm
dialog is the same everywhere ("Check the odometer", Save / Cancel).
## D10. Trips: surviving a killed process, which trips are deductible, trip dates (persona round 2)

**Recording survives Android killing the app (E3).** TripTrackingService keeps the running trip in
PreferencesManager (`active_trip_*`: start, vehicle, distance, last counted fix, paused, automatic
trip's car, and `active_trip_updated_at`), rewritten after every counted GPS segment and every 30 s
(heartbeat). The service is START_STICKY while a trip runs, so after a low-memory kill or `kill -9`
Android restarts it with a null intent. `TripRecovery.plan` (pure, `TripRecoveryTest`) decides:

* **Resume** when the restart comes within 10 min of the last heartbeat and precise location is
  granted, and only if `startForeground(type=location)` and the GPS request succeed. Android 12+
  refuses a foreground-service start from the background unless an exemption applies, and Android 14+
  refuses a location FGS without while-in-use access; no new permission is requested for this, so on
  phones where the restart isn't exempt the next case applies. A resumed trip counts the gap from the
  last saved fix in a straight line (an underestimate, never phantom distance).
* **Save** otherwise: the distance so far becomes its own trip ending at the last heartbeat, and a
  notification says "Trip interrupted - saved X mi" (the Trip Logger shows the same as a snackbar with
  Edit). Force-stop doesn't restart services, so the next Start (or opening the Trip Logger) saves the
  leftover trip first. Older versions added a leftover distance to the next trip started; that merge is
  gone.
* **Drop** only a trip with no distance (or no vehicle): nothing to lose.

All paths run under `TripRecoveryManager.mutex`, and Stop & Save marks the trip stopped only after it
is saved, so a trip is resumed or saved exactly once. No schema change; the keys are device-local like
the rest of the active-trip state.

**Deductible categories (E6).** Business, Medical and Charity show "Deduction" and count toward any
total (`TripDeduction`); Personal, Commute and Other never do, whatever rate the row stores (the rate
is kept so switching back restores the amount, and the dialog hides the rate field for them). These
are the categories US standard mileage rates cover; Other is excluded because it's a catch-all.
Vectura Garage Server applies the same rule on its trip pages (server PR #67).

**Tolls and parking count (owner decision, Dec 24 2026: "make the app match the server").** A
deductible trip's amount is distance x rate + `tollExpense` + `parkingExpense`, exactly the server's
`TripDeduction.amount`: no rate means no mileage part (tolls and parking still count), and an amount
of 0 shows no "Deduction" line. Non-deductible trips show nothing even with tolls stored. Log Trip
and Edit Trip (including the one after Stop & Save) have optional Tolls and Parking money fields for
every category (blank = 0, decimals in the app language, `tripExpenseInputText` /
`tripExpenseFromInput`); an untouched field keeps its stored value exactly, so an unchanged edit
still saves nothing. The columns already existed and synced, so there is no schema or wire change.
`TripTollsParkingTest` repeats the server's `TripsMileageParityTest` cases with the same numbers.

**Default category (E15).** A new trip (typed, or recorded by GPS / automatically) takes the category
of the vehicle's most recent trip, Business for the first. A rideshare driver keeps getting Business
with no extra tap, and someone who logs personal trips isn't handed a deduction they have to undo.

**Trip dates (E14).** Log Trip has a date and an optional time. A start at exactly local midnight is
day-only, the fuel-record convention GpsDistanceCalculator already uses (counted at the end of that
day). A new trip starts "now"; picking another day clears the prefilled time. Editing the date/time
of a GPS trip moves its end too, keeping the duration; an untouched date/time keeps both stored values
exactly. The list adds the time to trips that share a day with another timed trip.

**Delete (E16).** Trip > Delete hides the trip with an Undo snackbar; the row is deleted only when the
snackbar goes away without Undo (or the screen closes), so Undo never re-creates a row that sync has
already tombstoned. "Discard trip" in the dialog after Stop & Save asks first, then goes through the
same Undo path; its dismiss button reads Keep instead of Cancel, since the trip is already saved.

## D12. Inspection records, "Inspection done" and the inspection history (Garage Server #53)

Owner-approved design: Vectura Garage Server `docs/INSPECTION-DESIGN.md`, option C, all recommended answers
accepted (Dec 23, 2026). The server PR ships the same feature on the web.

**An inspection is a timeline record.** Category Inspection, the fixed English task name "Vehicle Inspection"
(translated only for display, like "Odometer Check-in"), the result as the description, the fee as the cost,
the odometer reading, notes, and the certificate as attachments. No schema change, so no DB bump and no lockstep
release: older apps and the server already sync, show and keep these records with their files, and LubeLogger
gets a service record with Garage Category/Task and the documents. The registration's inspection date,
expiration and result stay the current state and the one renewal reminder (`DocumentExpirationEngine`), so
reminders don't change and records never remind.

**Inspection done** writes the record and, for a passed inspection, only those three registration fields, in
one Room transaction. The next due date is computed from the inspection date (inspecting early moves it
earlier) by the interval from the gap between the two newest inspection records, else expiration year minus
last inspection year, else 2 years; a month-end due date stays at the month end. It is always on screen with
1-4 year chips and a date picker before Save. The odometer is required, prefilled from every log (with the
#118 order check), and "Read from OBD" from #141 is offered when an adapter is saved.

**Failed inspections** are an explicit Passed / Failed choice next to the free-text result (text can't be
matched across languages). Failed writes only the record; the registration keeps describing the inspection
that is still valid. The interval rule only counts records up to the last inspection date (a later one is
a failed inspection), and a gap that rounds to 0 years (a re-test weeks after a failure) is skipped.

**Current certificate** = the record dated on the registration's last inspection day (the newest when none
is saved); the history lists the others, newest first. A missing certificate is attached by editing that
record, or by "Add past inspection" for a saved date with no record (back-fill); that sheet never changes the
registration. The timeline editor keeps category and task read-only on inspection records, so they can't drop
out of the history by accident.

## D15. Service history report: name, actions and recall wording (persona round 2)

D-number taken at PR time (D14 is #155); renumber at merge if taken. Owner-approved in chat (Dec 25, 2026, feature 6).

**Name.** The vehicle's PDF button opened "Seller Report Generator", which told people who wanted a
record for a mechanic, an insurer or themselves that the screen wasn't for them. It is "Service
history" now, and the resale extras (the total care investment card and the "Resale & continuous
care" subtitle) moved behind **Include resale summary**, off by default, so a seller still gets the
old report with one switch. Recommended default: off; turning it on by default would bring back a
sales pitch for everyone else.

**Actions.** The PDF is written to `cache/reports/` (only the newest report is kept) and exposed
through the existing `${applicationId}.fileprovider` with a new `cache-path` entry limited to that
directory. Share = `ACTION_SEND` + `ClipData` + read grant; Print = `PrintManager` with an adapter
that copies the finished file (no new dependency or permission; the system print service gives
preview, printers and Save as PDF); Open = `ACTION_VIEW`; Save to Downloads = MediaStore
`Downloads` insert with `IS_PENDING` (no storage permission on Android 10+), replacing the SAF
picker, and the existing "PDF exported" notification still fires. Each action confirms with a
snackbar. The report is Letter-sized as before; printing on A4 scales it.

**Recalls.** NHTSA's `recallsByVehicle` is keyed by year/make/model, so a campaign there says the
model was recalled, not that this car still needs the repair. The report therefore never counts a
campaign as open on its own: with nothing confirmed it says "N recall campaigns found for this
model/year - check with a dealer or by VIN whether they apply". What the owner confirmed is the
existing per-campaign state (`recall_campaign_states`, shared with the Recalls tab and synced):
no row = not checked, Open = confirmed to apply, Serviced = repaired, Does not affect = a VIN or
dealer check said no. The export screen edits that state instead of its old throwaway checklist
(and "Not checked" clears the row), and the "All serviced / All open" shortcuts are gone because
one tap could mark every campaign repaired. A failed lookup is shown as "couldn't check", never as
"Clear (0 Open)" (round 2 saw that on a slow connection).

**The Forester-on-a-WRX report.** NHTSA's answer for a 2006 WRX was correct: 20V001000 is a
multi-model Takata campaign whose summary starts with "2009-2013 Forester" but also lists
"2004-2014 WRX". What was wrong: the list also held 06E060000, an *equipment* campaign for
aftermarket replacement lamps, and nothing checked the rows against the vehicle. `RecallMatching`
now keeps only vehicle campaigns (the third character of the campaign number: `E` equipment, `T`
tires and `C` child seats are dropped) whose `Make`/`Model`/`ModelYear` equal the vehicle's
(letters and digits only, so F-150 = F150; rows without those fields are kept).
`RecallRepositoryTest` replays the real 2006 WRX answer plus rows for another model and year. This
also changes the Recalls tab (same repository). Recommended: keep the equipment filter; someone
who fitted those lamps learns nothing about the car from it.

**Mileage.** 0 means not recorded (D11): the logged-range card prints "Not recorded" and fuel rows
a dash. No schema change, no new permission or dependency.
## D16. Trip widget and the "Start trip" shortcut (persona round 2)

D-number taken at PR time; renumber at merge if taken (D14 is #155, D15 the Service history PR #156). Owner-approved
in chat (Dec 25, 2026, feature 5). Glance, like the other four widgets; no new permission or dependency.

**Start goes through an invisible activity.** The widget's Start opens `TripStartActivity`
(translucent, no history, own task affinity), which checks precise location and the vehicle and
calls `startForegroundService` itself. A start from a visible activity is allowed to start a
`location` foreground service on Android 12+ and gets while-in-use location on Android 14+ (D4's
rule 2); the logcat on the Android 14 emulator shows `Background started FGS: Allowed ... uidState:
TOP`. A service started from Glance's action broadcast would depend on the launcher's
PendingIntent options instead. Anything the activity can't do on its own (no permission, the
vehicle was deleted, a trip already running) hands over to `MainActivity.ACTION_START_TRIP`.

**`ACTION_START_TRIP` (shortcut and hand-over).** `StartTripFlow` decides with the pure
`TripLaunch.decide` (`TripLaunchTest`): a running trip is shown, never restarted; no vehicle says
so; several vehicles and none requested asks which (the default vehicle preselected); missing
precise location shows "Allow location for trips" with Allow / Not now, and when Android no longer
shows its dialog, "Location is off" with Open App info. Otherwise it starts and opens the
vehicle's Trips tab (shown even when the tab is hidden, like other deep links). Notifications are
asked in the same request, as the Trips tab already does.

**Stop asks first.** The widget's Stop opens the existing `TripStopConfirmActivity` (D6), so one
tap on the home screen never ends a trip. Pause/resume stay on the notification and the Trips tab.

**Live state.** The widget collects `TripTrackingService.tripState` while its Glance session runs,
and the service wakes it (`TripWidgetUpdater.updateAll`) on start, pause, resume and stop, and at
most every 10 s for distance. While recording, the widget shows the trip's vehicle, not the one
picked on the widget, and hides the vehicle switch.

**Quick Actions.** The odometer action's icon (also the Update odometer shortcut, tile and widget)
is a gauge instead of a dial with a dot that read as "record"; the trip notification gets its own
navigation-arrow icon. A 3x1 Quick Actions widget (a new 180 x 70 dp size bucket) shows icon-over-
label buttons; shorter rows keep icons only.

**Not done.** The widget doesn't re-read the permission when it is granted in system settings; it
says "Location needed: tap Start" until the next widget update, and Start works anyway.
## D14. One-off expenses are maintenance records (owner-approved feature 4)

Approved by the owner in chat (feature batch from persona testing, "All"). D-number taken at PR time; renumber at
merge if taken (the mileage report PR uses D13).

**Checked first: which table.** Expenses (`CostOfOwnershipViewModel`) adds maintenance, fuel, charging, mods
(optional), recurring cost payments and the purchase price. Candidates already in the schema:

* `custom_documents` (DB v48: category, date, cost, attachments; LubeLogger tax records): not counted in the app's
  Expenses, and every car wash would become a "document" on the Documents tab with renewal fields around it.
* `recurring_costs`: no attachments, not synced with LubeLogger, built around an interval.
* `maintenance_records` with category Other: already counted in Expenses on the phone and as "Service" on Vectura
  Garage Server, already has date, cost, notes and receipt attachments, syncs with the server and LubeLogger (service
  record with the "Garage Category"/"Garage Task" extra fields and the receipt as a document), and is in backups.

**Decision: maintenance records, no schema change.** An expense is a record with category Other, a fixed English task
name per type ("Car Wash", "Tolls", "Parking", "Track or Event Fee", "Registration & Fees", "Other Expense"; translated
only for display, like "Odometer Check-in" and "Vehicle Inspection" in D12), the type as description, the amount as cost,
the note as notes, receipts as attachments and mileage 0 (unknown, D11; the odometer reading logic already skips it).
`OneOffExpenses` recognizes them by category + task name. No DB bump, no server change and no lockstep release: older
apps and the server show them as plain "Other" records with that title.

* **Where they show.** The Expenses tab counts them in the total but not in "Maintenance & Repairs", and lists them as a
  "One-off expenses" group (a sub-stat when there are any); tapping a row opens the expense sheet (edit, delete with a
  confirmation). The Timeline and the service book leave them out: they aren't service work, and a weekly car wash or
  daily tolls would bury the history a buyer reads. The schedule engine is unaffected (a record with a task name only
  matches a rule of the same name, so a custom "Car Wash" task would be satisfied, which is right).
* **Cost.** A record a user saved earlier as Other with one of these exact task names (e.g. a custom task "Car Wash")
  now shows as an expense instead of on the Timeline. Older app versions show expenses on their Timeline, and the
  server lists them with its service records; a server follow-up can label or filter them.
* **Trip tolls and parking** (D10) stay on the trip and in the mileage deduction, not in Expenses; a Tolls expense is a
  separate cost, so nothing is counted twice in the app. (Vectura Garage Server's Expenses tab already adds trip tolls
  and parking, custom document costs and supplies, which the app's Expenses doesn't: an existing parity gap, not
  changed here.)
* Rejected: a new `expenses` table or an expense-type column (DB v50 + a server schema PR + sync for older phones) for
  what the existing table already carries.

## D13. Mileage report: periods, totals, CSV and sharing (owner-approved feature 1)

Approved by the owner in chat (feature batch from persona testing, "All"). D-number taken at PR time; renumber at
merge if taken.

**Totals reuse the trip rules, no schema change.** The report reads `trip_records` only. Deductible = Business,
Medical, Charity with `TripDeduction.amount` (distance x rate + tolls + parking, D10), so every number matches the
trip cards and Vectura Garage Server's trip pages. Personal, Commute and Other show distance only (with a note that
they never count). Distances go through `TripUnits.miles` (canonical miles, D7; a legacy row is read in the current
unit like everywhere else) and are converted for display; UK mixed shows miles.

**Periods are local calendar days.** A trip belongs to the local day of its start (a day-only trip, stored at local
midnight, to that day), the same rule as the trip list. This week/month/year run to their last day (a trip logged
ahead for Friday still counts on Wednesday); weeks start on the locale's first day of the week (`WeekFields`), so US
weeks start Sunday and most of Europe Monday. Custom ranges include both end days. Boundaries are local midnights,
so DST days are 23/25 hours long and nothing is lost or double counted. `MileageReport` is pure and JVM-tested.

**CSV for spreadsheets and accountants.** One row per trip, oldest first: date (ISO), time (24 h, blank for day-only
trips), vehicle, category, purpose/notes, start and end odometer, distance, rate, tolls, parking, amount, reimbursed.
Headers are in the app language with the unit and currency code in them ("Distance (km)", "Amount (USD)"); numbers
are plain with a dot so any spreadsheet reads them as numbers. Odometers are filled only when the trip has a real
start reading (entered on the server): app trips store start 0 and end = distance as the D7 marker, which is not a
reading. Rate and amount are blank for non-deductible trips (the trip dialog hides the rate for them too); tolls and
parking are listed for every trip. RFC 4180 quoting, CRLF, UTF-8 with a BOM (Excel otherwise garbles non-ASCII
notes), and a leading apostrophe on text cells starting with = + - @ so a note can't run as a spreadsheet formula.

**PDF and sharing.** The PDF is drawn with `PdfDocument` on Letter pages in the service book's style (banner, summary,
trip table with page x of y); fixed row heights give the page count up front. Files go to `filesDir/shared_reports/`
(already covered by the FileProvider's `files-path`, outside the backup's `images/`), emptied before each export, and
are shared with ACTION_SEND + a read grant (ClipData) or sent to Android's print service (Print, or Save as PDF there).
No new permission or dependency. If the Service history Print/Share PR lands first, both keep their own small helper;
merging them into one is a follow-up, not a blocker.

**Entry points.** A "Business trips" card at the top of each vehicle's Trips tab (this week / this month, this vehicle,
shown once the vehicle has a trip) opens the report for that vehicle; Settings > Data, Backup & Sync > Reports opens it
for all vehicles. The period, vehicle and custom dates are kept in the screen's saved state, so coming back from the
share sheet keeps them.

**Server follow-up (not in this PR).** A matching download on Vectura Garage Server's trip pages (same columns and
rules) so the report can be pulled from a browser.

## D17. Currency symbol after the amount for PLN, CZK, HUF, SEK, NOK and DKK (#150)

Approved by the owner in chat (Dec 25, 2026).

**Rule.** `formatMoney` puts the symbol after the number, with a no-break space, for these six currencies in every app
language. Decimal and thousands separators still follow the language: "138.00 zł" in English, "138,00 zł" in Polish.
Every other currency keeps the placement of the app language ("€12.50" in English, "12,50 €" in German).
Unit prices ("6.500 zł/L"), the service history PDF and the mileage report go through the same functions.

**Matched by symbol, not code.** Callers pass only the symbol, and zł, Kč and Ft are unique in `AppCurrency`. "kr" is
shared by SEK, NOK and DKK, but all three follow the rule, so telling them apart doesn't matter.
`MoneyFormattingTest` fails if a new currency reuses one of these symbols. An ISO code outside the list (ISK, for
example) keeps the language's placement.

**Input fields** use `moneyPrefix`/`moneySuffix` (`ui/components/MoneyFieldAffixes.kt`), so the symbol sits on the same
side as in the formatted amount. CSV, sync and stored values are plain numbers and don't change.

Rejected: a setting for the symbol position (one more option for something the currency already decides), and fixing
only the service history card (an English app with PLN would still show "zł138.00" everywhere).

## D18. Shop / garage on service records and "Save and add another" (discussion #131)

Approved by the owner in chat (Dec 25, 2026), option A of discussion #131. Renumber at merge if D18 is taken.

**One category per record stays.** A visit where the shop changed the oil and fixed the parking assist becomes two
records with the same date, odometer and shop, not one record with two categories. The schedule engine, the
classifier, the cost stats, LubeLogger (one service/repair record per job) and Vectura Garage Server all assume one
category and task per record; splitting the visit keeps each job's reminder reset and each cost in its own category.
"Save and add another" on the add sheet (Timeline, and Log now on the Schedule tab) makes that one tap: it saves, then
opens a fresh form with the date, odometer and shop carried over (`VisitPrefill`) and category, task, description,
cost, notes and files empty. An unknown odometer stays blank for the next job instead of jumping to the latest
reading. Not offered when editing a record.

**Shop is plain text** (`maintenance_records.shop`, `TEXT NOT NULL DEFAULT ''`, MIGRATION_49_50), not a table of
shops: no new synced entity, nothing to merge or rename across phones, and old backups and payloads simply leave it
blank. Suggestions come from the names already saved on any vehicle (`MaintenanceDao.getShopNames`, most recent
first, one spelling per name); a typed name that matches an earlier one ignoring case and extra spaces is saved with
the earlier spelling (`ShopNames.canonical`), so one shop doesn't split into several. An edit that leaves the field
alone keeps the stored text byte for byte.

**Sync.** Garage Server gets the column as an ordinary field (server feature `maintenanceShop`, its SYNC-DESIGN
rules): an older app's push without `shop` never wipes it, and an older server stores it without showing it. Nothing
is gated on the feature flag. LubeLogger has no vendor/shop field on service or repair records, so it rides in a
"Garage Shop" extra field like the other Garage-only values: sent only when set, removed when cleared, a never-synced
record keeps its own shop when the server has none, a conflict push keeps a shop typed in LubeLogger when Garage has
none, and the sync fingerprint appends it only when set (stored hashes stay valid, no mass re-upload).

**Where it shows.** A line with a store icon under the date on the Timeline row (searchable), and "Shop: <name>" after
the attachment count in the Service history report. One-off expenses (D14) keep their own sheet without the field;
an expense edited there keeps any shop it already has.

Rejected: true multi-category records (option B: every rule, stat and both sync partners would need a primary plus
extra categories), and a free-text field without suggestions (the same shop typed three ways).
## D19. Android 17 local network permission (Vectura-Garage-Server#69)

Approved by the owner in chat (Dec 25, 2026), option A. (D18 is taken by the open shop-field PR #161; renumber at merge if D19 is taken too.)

**Problem.** The app targets API 37. On Android 17 that turns on local network protection: without
`ACCESS_LOCAL_NETWORK`, every TCP connection to a server on the user's own network is dropped and shows up as a timeout
("The server took too long to respond."). That broke Garage Server sync (QR and manual setup), WebDAV backup, LubeLogger
sync and Wi-Fi OBD2 adapters at local addresses. Android 16 and lower are unaffected and see no change.

**When the app asks.** The manifest declares the permission. Android 17+ users see a "Local network" card on the setup
guide's permissions page (the card isn't shown on older versions, where the permission doesn't exist). Everyone else,
including people who finished setup before this release, is asked at the point of use: Test connection, Save, Sync now
and turning sync on for Garage Server (scan-to-connect included), Test/Save/Back up now for WebDAV, Save/Sync now for
LubeLogger, connecting a Wi-Fi OBD2 adapter and "Read from OBD". The action runs again by itself once the permission is
granted. If it is refused, a dialog names the host and the "Nearby devices" permission with an "Open settings" button
(coming back with the permission on carries on). Android groups it with the Bluetooth permissions, so someone who
already allowed Bluetooth for OBD2 gets it without a prompt.

**What counts as local** (`data/localnet/LocalNetworkAddress`, pure, `LocalNetworkAddressTest`): 10/8, 172.16/12,
192.168/16, 100.64/10 (CGNAT, Tailscale), 169.254/16, IPv4 multicast and broadcast, IPv6 fc00::/7, fe80::/10 and
multicast, any address inside a prefix of a network the phone is on (a LAN's public IPv6 /64), and the names `.local`,
`.lan`, `.home.arpa`, `.internal`, `.localdomain`, `.home` and single labels (`nas`). Any other name is looked up (DNS on
port 53 is allowed without the permission) and counts when an answer is local, which covers a public FQDN pointing at a
LAN IP like the reporter's. Loopback is never local (Android doesn't block it). Erring towards "local" costs one prompt;
erring the other way costs the old timeout.

**Checked before connecting.** `LocalNetworkAccess.blockedHost` runs before each request, so the failure is immediate and
names the permission instead of waiting 30 s. As a fallback, a timeout or EPERM while the permission is missing is
mapped to the same message for a local host, or gets a "if this server is on your home network" hint otherwise
(`LocalNetworkErrors`, `LocalNetworkErrorsTest`); refused connections, DNS, TLS and HTTP errors keep their message.

**Background runs can't prompt.** Garage Server sync, WebDAV backup and LubeLogger workers fail the run without retrying
(the status line in settings shows the message) and post one notification per feature ("Local network access is off",
channel "Sync and backup problems", tap opens the app's Android settings). It isn't repeated every 15 minutes: it is posted
again only after a successful run of that feature, and granting the permission in the app clears the notices.

**Nearby devices already allowed, permission still missing.** Someone who allowed Bluetooth before the update that added
`ACCESS_LOCAL_NETWORK` has the group allowed but not this permission: Android doesn't add it on update, only when the app
requests it (then without a prompt). Settings shows Nearby devices as allowed, so there is nothing to switch on.
`LocalNetworkAccess.missingFromAllowedGroup` detects it, `LocalNetworkGroupRepair` (MainActivity, after setup) requests the
permission when the app comes to the front, once per activity, then clears the notices and syncs. A worker can't request
permissions, so until the app is opened the notification says to open it instead of leading to settings.

Rejected: going back to targetSdk 36 (option C, temporary per Google), asking only at the point of use (option B, no
setup guide card), and the NsdManager system picker (it only covers mDNS discovery; users type addresses or scan QR codes).

## D20. Receipts in the Service history report (#169)

Approved by the owner in chat (Dec 27, 2026), option A; extends D15. D-number taken at PR time; renumber at merge if taken.

**What.** An "Include receipts" switch with the other included sections, off by default: receipts can show names,
addresses or card digits, and the report is made to be shared. The attachments of the service records in the report go at
the end, one per page, and every page of a PDF is included. Attachments are numbered in the order of the service table,
which prints "Receipt 3" or "Receipts 3-5" where it otherwise prints the attachment count. One-off expenses (D14) and
modification photos stay out. The switch is disabled when no attached photo or PDF exists on the phone.

**Files that can't be printed** (other types synced from LubeLogger, missing, damaged or password-protected) never fail the
report. They keep their number and are listed by name with the reason on a last "Files not included" page. A PDF with one
unreadable page counts as damaged as a whole, so the report never shows part of an invoice as if it were complete.

**How.** `ReceiptPages` renders one page at a time to a JPEG in the cache (200 dpi at most, deleted afterwards) with
ImageDecoder (applies EXIF orientation) or PdfRenderer; re-encoding also drops photo metadata such as GPS. PdfDocument
keeps every drawn bitmap in memory until the file is written and stores it losslessly, so the report draws a tiny
placeholder per page and `PdfImageEmbedder` swaps in the JPEGs through the file's xref table: 20 photos made a 6 MB
report on the emulator with no visible rise in memory. If a future Android writes a PDF the embedder can't read, it refuses and
the report is drawn again with the images at half resolution (logged as a warning). `ReceiptReportTest` (androidTest)
fails if that fallback is ever used, so run it on each new Android version. No new dependency, permission or schema change.

Rejected: several receipts per page (small print gets unreadable) and a checkbox per receipt (more UI than the request needs).

## D21. Spec groups, subgroups and row order (#168)

Approved by the owner in chat (Dec 27, 2026), option B: issue items 1-4. Extends the groups of #134. D-number taken at PR
time; renumber at merge if taken.

**Contract** (the same text is in Vectura Garage Server's docs/SYNC-DESIGN.md, "Spec groups"). Everything stays in the
`customSpecs` JSON, a list of `{"label", "value", "group"?, "subgroup"?}`: no Room schema change.

* `group` is a fixed, untranslated key (`engine`, `wheels`, `battery`, `electrical`, `weights`, `body`, `manufacturing`, `other`) or
  `custom:<name>` for a group the user made, so a group named "engine" is `custom:engine` and never the fixed one. Missing or
  unknown: the group of the preset with that label, else "Other specs". An unknown key is kept, not rewritten.
* `subgroup` is the user's text, left out when empty. The same label may appear in several subgroups.
* The list order is the row order. Fixed groups come in the order above, then user-made groups by first
  appearance, then Other. In a group, rows without a subgroup come first, then subgroups
  by first appearance.

**A group exists only through its rows.** An empty group isn't stored, so "Add group" starts it with an empty spec, and the
dialog says that empty groups aren't saved. Rejected: a stored list of groups, which would need a new column and a server schema.

**Editing.** `SpecLayout` decides the order for the tab and the editor; `SpecRows` has the edits as pure functions. A row's group is
worked out once when the editor opens, so typing a preset's name doesn't move the row away mid-word. Saving without a change
keeps the stored list as it was; saving a change gives rows without a group the one they are shown in, because the server doesn't
know the presets. Deleting a group moves its rows to Other, with their subgroups; deleting a subgroup leaves its
rows in the group. Dragging stays within a group or subgroup; "Move to group" does the rest. The editor asks before discarding
changes, because a swipe that misses a drag handle would otherwise throw the sorting away.

**Groups open and close in the editor (#176).** Approved by the owner in chat (Dec 28, 2026), option A. Every group starts closed
each time the editor opens and shows how many specs have a value. Which groups are open isn't stored. Adding a group or
subgroup, or moving a spec, opens the target group. Rejected: starting open and remembering the closed ones, and closing
groups on the read-only Specs tab too.

**Older versions** don't fail on the new values and show such rows under Other. An older app (up to 1.8.0) keeps `group` but drops
`subgroup` from all of a vehicle's rows when its specs are saved there. An older server (up to 1.4.2) keeps both on the rows it
doesn't touch and drops `subgroup` from a row whose value is changed there.

**Manufacturing takes custom specs too (#198).** It first had standard fields only, which made it the one group without "Add spec". Its key
`manufacturing` is newer than the others: app 1.9.0 and server 1.7.0 and older show its custom specs under Other and keep the key.

**In the Service history report** a "Specifications" switch prints the Specs tab as it is (`SpecSheet`, the same groups and order), on by
default like the other vehicle data sections and disabled without specs. `SpecReportRow` measures each line once for both the page
count and the drawing. Values wrap (20 lines at most), a title is never left alone at the bottom of a page, and a group that goes on
after a page break gets its title again.

Not part of this: battery percentage from voltage (item 5), added later in D22.

## D22. Battery % from voltage (#168)

Approved by the owner in chat (Dec 27, 2026), option A: item 5 of the issue. D-number taken at PR time; renumber at merge if taken.

**What.** Some EVs, such as the reporter's scooter, show a voltage and a few unevenly spaced bars but no %. "From voltage" beside the
start and end % of the charging form estimates it from a table the user fills in once per vehicle: the battery % at each voltage. One
reading, or the lowest and highest of a display that jumps, which are averaged. Linear between rows, the first or last row's %
outside them, rounded to a whole %. The result goes into the normal field, marked "Estimated" until it's edited by
hand. `VoltageTable` is the pure calculation and row check, `VoltageDialogs.kt` the two dialogs. Without a table the button opens the
editor on top of the form, which keeps what was typed.

**Contract** (the same text is in Vectura Garage Server's docs/SYNC-DESIGN.md, "Battery % by voltage").
`vehicles.batteryVoltageTable`, `TEXT NOT NULL DEFAULT '[]'` (MIGRATION_50_51): a JSON list of `{"volts": number, "percent": whole
number}`, lowest voltage first. Saved tables have at least two rows, volts above 0 and unique, percent from 0 to 100 rising with the
voltage. A stored table that breaks these rules counts as not set up. It's on `vehicles` and not in `vehicle_specs`, because not
every vehicle has a specs row and decoding a VIN can replace it; and not in DataStore, which isn't in the backup ZIP.

**Sync.** An ordinary field, so older servers store it too and a v50 phone's edits never drop it. MIGRATION_50_51 also sets a synced
phone's cursor to 0: while on v50 it may have pulled a vehicle and ignored its table, and would otherwise never get it and
overwrite it with an empty one at its next edit. The next sync then reads every record once. The table is written with its own UPDATE,
and the vehicle form carries over the stored one when it saves. LubeLogger has no matching field, so it isn't sent there.

**Only the % is saved.** The voltage isn't stored with the charge or shown in its history. The app doesn't guess the table from the number
of bars either, since they aren't evenly spaced.

Rejected: saving the voltages as well (option B), and declining (option C).

## D23. A second fuel tank (discussion #185)

**What.** A vehicle can have a second fuel tank, off by default. The tank is per fill-up, the fuels name the tanks. The reporter's
car runs on gasoline and LPG, and one chain of fill-ups gave a mixed figure that is right for neither.

**Contract** (the same text is in Vectura Garage Server's docs/SYNC-DESIGN.md, "Second fuel tank"). MIGRATION_51_52 adds
`vehicles.hasSecondTank` (`INTEGER NOT NULL DEFAULT 0`), `vehicles.tank1Fuel` and `tank2Fuel` (`TEXT NOT NULL DEFAULT ''`, a `TankFuel`
name or empty) and `fuel_records.tank` (`INTEGER NOT NULL DEFAULT 0`: 1 main, 2 second, 0 not recorded = main). While the switch is
off, stored tanks and fuels are ignored but kept, and every result is the same as before.

**Economy.** `FuelEconomyCalculator.entriesFor(records, hasSecondTank)` runs one full-to-full chain per tank. An odometer gap is judged on
the fill-ups of both tanks (`TankEconomy.odometerGaps`), because thousands of miles between two gasoline fill-ups are normal while
driving on LPG. The two economy figures are never averaged: `averageMpg` is null for such a vehicle, it's left out of the
fleet average, and the vehicle card, chart and widget name the tank. The chart has no cost per distance for one tank, since that leaves out the other fuel;
`TankEconomy.costPerMile` is the cost of both together. The "fill-up missing?" hint is off, because a high figure usually
means driving on the other fuel.

**Accuracy.** Nothing records which fuel was burned, so a tank's miles include those driven on the other one. The Fuel tab says so. The
app doesn't guess.

**Import.** Fuelio's log has `TankNumber` on every row and the vehicle has `TankCount`, `Tank1Type` and `Tank2Type` (100 gasoline, 200
diesel, 300 ethanol, 400 LPG, 500 CNG). `TankNumber` is 1 for one-tank vehicles too, so tanks are only read when the file has two.
A row that matches an existing fill-up fills in its tank only when that is 0. So 0 stays distinct from 1: a tank picked in the app or read from a
file is never overwritten.

**Sync.** Ordinary fields, as in D22, with the same cursor reset. LubeLogger gets the tank as the extra field "Garage Tank", only when it's
recorded; a record that comes back without it keeps the local one. The switch and fuels aren't sent there.

Rejected: splitting economy by fuel grade (option B), since grades of one fuel would split too, and declining (option C).

## D24. Tire pressure check with measured pressures (discussion #188)

**What.** A built-in task "Tire Pressure Check" under Tires, for every vehicle, every month and without a mileage interval, since tires lose
air standing still. A record of it can hold the front and rear pressure. The reporter asked for a category of its own; it's a task in the
existing one, because a new category would be unknown to older apps and servers.

**Contract** (the same text is in Vectura Garage Server's docs/SYNC-DESIGN.md, "Measured tire pressure"). MIGRATION_52_53 adds
`maintenance_records.tirePressureFront` and `tirePressureRear` (`TEXT NOT NULL DEFAULT ''`), as text with its unit like the Parts tab
("35 PSI", "2.4 bar"). Ordinary synced fields, as in D22, with the same cursor reset.

**Schedule rules** (`TirePressureCheck`, the same in the server's `TirePressure.kt`). Never logged means no due date and no reminder. A record
without a task counts only when its description says "pressure", and a description that is only about pressure no longer counts as Tire
Replacement. A custom rule about tire pressure under another name (the presets have two) hides the built-in one.

**Form.** The fields show only for this task. Readings are kept when the task is changed, and a field that still shows what it opened with
keeps its stored text, so saving in other units never rounds it.

Not included: a reading per wheel, charts, low-pressure alerts, TPMS or OBD, and writing readings back to the Parts tab.

## D25. Receipts on fill-ups (discussion #191)

**What.** Photos and PDFs on a fill-up, with the list format, editor and chips of service records. The fuel form also has "Take photo".

**Contract** (the same text is in Vectura Garage Server's docs/SYNC-DESIGN.md, "Receipts on fill-ups"). MIGRATION_53_54 adds
`fuel_records.attachments` and `fuel_records.lubeLoggerFileLocations` (`TEXT NOT NULL DEFAULT '[]'`), with the meaning they have in
`maintenance_records`. Ordinary synced fields, as in D22, with the same cursor reset; the files travel like every other attachment.

**LubeLogger.** Files go both ways with the gas record's `files`, by the rules of service records: nothing is deleted or overwritten on
either side, and a receipt removed in the app isn't downloaded again. Receipts are left out of the sync fingerprint.

**Camera.** The phone's own camera app takes the photo (ACTION_IMAGE_CAPTURE), so there is no camera screen to maintain. Android refuses that intent to
an app that declares CAMERA, as this one does for scanning, without holding it, so the permission is asked for on the first use. Without a camera
app the button isn't shown. The photo waits in `cache/captured` until the form is saved or closed.

**Form state.** Coming back from the camera can recreate the screen (landscape, low memory). The fuel form therefore keeps everything typed
in `rememberSaveable`, and `VehicleDetailScreen` composes its tabs from one place for both orientations.

Not included: charging sessions, reading amounts from a photo, and fuel receipts in the Service history report.

## D26. Household garages next to the phone's own (Vectura-Garage-Server#105)

**What.** One phone syncs its own garage and the household garages its account is in. Server side and contract: Vectura Garage Server's
docs/MULTI-USER-DESIGN.md, section 15.

**Which garage a row is in.** MIGRATION_54_55 adds `vehicles.garageId` (0 = the phone's own garage, else the household's id on the server) and
the device-local table `sync_garages` (name, role, currency, switch, cursor per household). A record belongs to its vehicle's garage. The own
garage's cursor stays in `sync_state`, so a phone with one garage syncs exactly as before and nothing is read again. `garageId` never travels.
A deleted row's household is kept in `sync_household_deletes`, because its vehicle may be gone by the time the delete is sent.

**Keeping them apart.** `GarageSyncEngine` works on one garage per call. The own garage always syncs first and without `X-Garage-Id`; each household
then syncs on its own, so one that fails never holds up the rest. "Replace this phone's data" and switching a household off touch only that garage.
A record the phone already has in another garage is skipped, and read again once the other garage leaves the phone. An edit can't move a vehicle
to another garage (trigger). `/info` names the phone's own garage: when it changes (another account, or an app password for another garage),
the next sync is a first sync, which asks before combining anything, also when the new garage is empty.

**View only.** Triggers make every write to a household this person may only view do nothing, so no screen can leave a change behind that the
server would refuse. Changes made before a demotion are dropped and the server's version is loaded again.

**Leaving.** When the server's list no longer has a household, its vehicles and the files only they used leave the phone, and the app says so once.
The list counts only when the phone's own garage is in it. An older server without the feature changes nothing: the household stays as it was.

**Left out of** backups (export, folder, WebDAV) and LubeLogger sync: they aren't this phone's own data. A restored phone loads them again.

**The next migration that adds a synced column** runs `SyncSchema.REREAD_EVERYTHING` instead of resetting only the own cursor.

Not included: a household's custom task names and settings, currency conversion, adding a vehicle to a household on the phone, and moving a
vehicle between garages (all on the server's web pages).

## D27. Starting and stopping trips from a routine (#178)

Owner-approved (Jan 1, 2027, option B). Route history, maps and movement detection stay out.

**Start works behind the lock screen.** The "Start trip" shortcut opens `TripStartActivity` (D16) instead of `MainActivity`: a Compose screen
isn't composed until the phone is unlocked, so nothing recorded until then. The invisible activity starts the service from `onCreate`. Unlocked,
the shortcut still shows the vehicle's Trips tab afterwards.

**Which vehicle when it can't ask.** Unlocked, several vehicles still means a question. Locked, the trip goes to the default vehicle from
Settings, else to the vehicle of the latest trip. With neither, the app asks after unlocking and records nothing until then, rather than
putting the trip on a vehicle it guessed.

**"Stop trip" saves without asking.** An exception to the rule in D6 that stopping outside the main screen asks first, because a routine can't
answer. Nothing is deleted: the trip is saved. The notification and the widget keep asking. With no trip running it only says so.
Both activities stay unexported: launchers and routines run shortcuts through Android's shortcut API, and other apps can't start or stop trips.

**Notifications are asked for after the start**, in `TripNotificationPermissionActivity`, so the answer never decides whether the trip records.
It is an activity of its own because a question waiting behind the lock screen would otherwise keep the next start from running.

**Live update (Android 16+).** The trip notification asks to be promoted and gives the distance as the status bar chip's text. This needs
`POST_PROMOTED_NOTIFICATIONS`, granted at install. Older versions get the same notification as before.
