# Permission declarations (location)

Two Play Console forms cover location. Both need a demo video (see
[demo-video-shot-list.md](demo-video-shot-list.md)): upload it to YouTube as **Unlisted** and
paste the link.

The texts below are drafts in Play's format; keep each answer within the form's character
limit (Console shows the counter).

## 1. Location permissions: ACCESS_BACKGROUND_LOCATION

Play Console > App content > **Sensitive app permissions > Location permissions**.

**Does your app access location in the background?** Yes.

**Core purpose of the app (short):**
> Vectura Garage is a vehicle logbook: maintenance, fuel and charging, costs, documents and a trip
> and mileage log for business and personal driving.

**Describe the feature that uses location in the background:**
> "Start trips automatically" (Trips tab of a vehicle, off by default). The user picks their
> car's paired Bluetooth device. When the phone connects to that car, the app starts recording a
> trip with GPS in a foreground service (a notification is shown the whole time) and stops and
> saves it a few minutes after the car disconnects. The saved trip (date, distance, odometer) goes
> into the user's mileage log for tax and reimbursement reports.

**Why foreground-only location isn't enough:**
> The trip has to start when the car connects, which is when the driver is getting in and the app
> is closed and the phone is usually in a pocket or mount. Android only lets a location foreground
> service started from the background (here, the Bluetooth connection broadcast) receive location
> if the app holds background location; with "while using the app" the service gets no GPS fixes.
> Asking the driver to open the app or tap a notification while starting to drive is what the
> feature exists to avoid. Users who don't grant it keep a working fallback: a notification asks
> them to tap "Start trip", and the rest of the app (including manual GPS trips) works with
> foreground location only.

**How location data is used, stored and shared:**
> Location is used only while a trip is recording, only to measure its distance. GPS positions are
> processed on the device; the app keeps the last position during a recording so it can resume
> after a restart and deletes it when the trip ends. Saved trips contain no coordinates. Location
> is never sent to the developer or any third party, never used for ads, and the app contains no
> analytics or third-party SDKs.

**Prominent disclosure (in-app, shown before the runtime prompt).** Shown as a dialog right after
the user turns on "Start trips automatically" and picks the car, and again from the
"Allow all the time" button on the Automatic trips card. Android's permission prompt opens only
when the user taps the dialog's "Allow all the time" button; "Ask me each time" closes it without
asking. English text (title, body):

> **Use location while the app is closed?**
>
> Vectura Garage uses your location to record trips that start by themselves when your phone
> connects to <car name>, even when the app is closed or not in use. For that, Android needs
> location access set to "Allow all the time".
>
> Location is used only while a trip is recording, the trip notification is always shown then,
> and GPS positions never leave your phone: only the trip's distance and times are saved. Without
> this permission, a notification asks you to tap Start trip when the car connects.

How it meets Play's prominent disclosure rules: it is inside the app, in the normal flow of the
feature (not in settings or the listing); it names the data (location), the background use
("even when the app is closed or not in use"), the feature and what happens to the data; it
contains nothing unrelated; and it appears immediately before, and is required to reach, the
runtime request. The precise-location prompt (if not granted yet) also comes only after this
dialog. Translated into all 13 app languages.

**Video link:** <unlisted YouTube link: shots 1-8 of the shot list>

If Play rejects the declaration: the fallback is a Play build without background location. The
app already handles the permission being absent (the "Start trip?" notification), but the
Automatic trips card would need to hide its "Allow all the time" button in that build. That's a
small follow-up change; ask for it if needed.

## 2. Foreground service permissions: FOREGROUND_SERVICE_LOCATION

Play Console > App content > **Foreground service permissions**.

* Foreground service type: **Location**.
* Task type: **User-initiated location tracking** (pick the closest of Console's options, e.g.
  "Navigation" is wrong here; "Other" with the text below if nothing fits).

**Describe the feature and why it needs a foreground service:**
> GPS trip recording (TripTrackingService). The user starts a trip from the Trips tab, the trip
> widget, the "Start trip" app shortcut, or the car's Bluetooth connection when "Start trips
> automatically" is on. The service measures the distance from GPS fixes until the user stops the
> trip (or the car disconnects), with an ongoing notification showing the trip with Pause and Stop
> actions. It must keep running while the screen is off and the user drives with other apps
> (navigation, music) on screen; WorkManager or a deferred job can't receive continuous location
> updates.

**Impact if the task is deferred or interrupted:**
> The distance of the trip in progress would be missing or too short, so the mileage log and the
> tax/reimbursement report built from it would be wrong. The user can't redo a drive.

**Video link:** <same unlisted video, shots 2-6 show the notification and service>
