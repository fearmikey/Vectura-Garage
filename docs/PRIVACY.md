# Vectura Garage Privacy Policy

**Last updated: December 25, 2026**

This policy covers the Vectura Garage Android app (package `com.fearmikey.garage`) in every
edition I publish: Google Play, F-Droid and the APK on GitHub. Vectura Garage is free, open-source
software made by one developer, Mike ("fearmikey"). There are no ads, no purchases, no accounts and
no analytics.

## The short version

* I don't collect any of your data. The app has no telemetry, crash reporting, analytics or
  advertising, and it contains no third-party SDKs (no Google Play Services, Firebase or
  similar). I never receive anything you enter.
* Everything you enter stays on your phone, in the app's private storage.
* The app connects to the internet only for the features listed below. The servers you add
  yourself (LubeLogger, Vectura Garage Server, WebDAV) are yours; nothing goes to a server I run,
  because I don't run one.
* Location is used only to measure trips while one is recording. GPS positions never leave your
  phone.

## What the app stores on your phone

Vehicles, service and fuel/charging records, costs, schedules, trips, documents, photos you
attach, notes and settings are stored in the app's private storage on your device. Android's
cloud backup and device-to-device transfer are switched off for the app, so this data is not
copied to your Google account. Uninstalling the app, or clearing its storage in Android's
settings, deletes it. You can make your own backup file (Settings > Data, Backup & Sync) and keep
it wherever you choose.

## When the app uses the network

None of these run unless you use the feature. The app never sends data in the background on its
own except for the sync and backup features you set up.

| Feature | When | What is sent | To |
|---|---|---|---|
| VIN decoding | You type or scan a 17-character VIN in a vehicle's details | The VIN | NHTSA vPIC (`vpic.nhtsa.dot.gov`), the US government's public vehicle database |
| Safety recall lookup | You open a vehicle's Recalls screen or the service history report | The vehicle's year, make and model (not the VIN) | NHTSA (`api.nhtsa.gov`) |
| "Check on NHTSA.gov" | You tap that link on the Recalls screen | The VIN, in a web address opened in your browser | nhtsa.gov (in your browser) |
| LubeLogger sync | You enter a LubeLogger server and API key and turn sync on | Your vehicles and their odometer, service, repair, upgrade, supply, tax and fuel records, notes and attached files | The LubeLogger server you entered |
| Vectura Garage Server sync | You connect to a Vectura Garage Server with its address, user name and app password | Your Vectura Garage data (vehicles, records, trips, documents, photos and shared settings) | The server you entered |
| WebDAV backup | You enter a WebDAV server and turn cloud backup on | Backup files of all your app data, including photos and attachments | The WebDAV server you entered (Nextcloud, ownCloud and others) |
| Wi-Fi OBD2 adapter | You connect to a Wi-Fi OBD2 adapter | Standard OBD2 diagnostic commands | The adapter, on its own Wi-Fi network (no internet) |

Links such as "Report a bug", "Help" and release notes open GitHub in your browser; the app itself
sends nothing there.

The servers in the LubeLogger, Vectura Garage Server and WebDAV rows are run by you (or by
someone you choose). Your user names, passwords and API keys for them are stored encrypted on your
phone and sent only to that server. Backup files are not encrypted by the app, and the app allows
plain `http://` addresses for servers on your home network, so use `https://` for anything
reachable from the internet. NHTSA's handling of the requests it receives is covered by NHTSA's
own privacy policy (https://www.nhtsa.gov/about-nhtsa/privacy-policy).

## Permissions and why the app asks for them

* **Location (precise and approximate, "while using the app")**: records the distance of a trip
  you start (GPS trip tracking). Used only while a trip is recording, with the trip notification
  shown the whole time. The app keeps the last position on your phone during a recording, so a
  trip can continue after Android restarts the app, and deletes it when the trip ends. Saved trips
  hold the dates, odometer readings and distance, never a route or coordinates. On Android 10 and
  11, Android also requires location to scan for Bluetooth LE OBD2 adapters.
* **Background location ("Allow all the time")**: optional, asked for only when you turn on
  "Start trips automatically" for a vehicle, after a screen explaining it. It lets a trip start by
  itself when your phone connects to your car's Bluetooth while the app is closed. It is used only
  while such a trip is recording. Without it, the app shows a notification asking you to tap
  Start trip instead.
* **Foreground service (location)**: keeps trip recording running with a visible notification
  while your screen is off or you use other apps.
* **Camera**: scans a VIN barcode or the QR code that connects the app to Vectura Garage Server.
  The image is decoded on your phone and is not saved or sent. (Photos you attach are picked with
  Android's photo picker, which needs no permission.)
* **Nearby devices / Bluetooth**: connects to Bluetooth OBD2 adapters, lists your paired devices
  so you can pick your car for automatic trips, and notices when that car connects or
  disconnects. The app does not use Bluetooth to find your location.
* **Notifications**: maintenance, registration and insurance reminders, the trip notification,
  the "Start trip?" question for automatic trips, and "report saved" after a PDF export.
* **Internet and network state**: the features in the network table above, and keeping a Wi-Fi
  OBD2 connection on the adapter's own Wi-Fi network.
* **Run at startup and keep the device awake** (added by Android's WorkManager library): lets
  reminders, sync and backup jobs run on schedule and come back after the phone restarts.
* **Quick Settings tiles and home-screen widgets**: shortcuts for logging fuel, updating the
  odometer and starting trips. They need no data access of their own.

## Children

Vectura Garage is a vehicle record-keeping tool meant for adults and is not directed at children.

## Sharing and selling

I don't sell, rent or share any data, because I never have any. Data reaches a third party only
when you use one of the features above, and only the data listed for it.

## Your choices

You can use the app fully offline. Every network feature above is optional and can be turned
off. You can deny or revoke any permission in Android's settings; the features that need it then
stop working, and the rest of the app keeps working.

## Changes

If this policy changes, I'll update this page and the "Last updated" date. The full history is in
the repository (https://github.com/fearmikey/Vectura-Garage/commits/master/docs/PRIVACY.md).

## Contact

Questions or concerns: open an issue at https://github.com/fearmikey/Vectura-Garage/issues.
