# Demo video shot list (location declarations)

One video covers both declarations (background location and the location foreground service).
Play wants to see the feature, the in-app disclosure, the runtime prompt and the location use
while the app is in the background. Record on a real phone in the car (the emulator can't fake a
car's Bluetooth connection), screen recording on (Quick Settings > Screen record, with "Show
touches" on in Developer options). Aim for 60-90 seconds, no music needed, and upload it to
YouTube as **Unlisted**. Use the Play build (or any build: the trip flow is identical).

Prep: the car is paired in Android's Bluetooth settings; Vectura Garage has location "while using
the app" only (Settings > Apps > Vectura Garage > Permissions > Location > Allow only while using
the app), so the disclosure and the prompt appear on camera; a vehicle exists.

| # | Shot | What must be visible | ~s |
|---|---|---|---|
| 1 | Open Vectura Garage > the vehicle > **Trips** tab | The app's normal UI and the "Start trips automatically" card (off) | 5 |
| 2 | Turn the switch on, pick the car in "Your car's Bluetooth" | The feature being turned on by the user | 8 |
| 3 | The **"Use location while the app is closed?"** dialog | Hold 4-5 s so the whole text is readable: this is the prominent disclosure | 6 |
| 4 | Tap **Allow all the time** in the dialog; Android opens the location permission screen; choose **Allow all the time** | The runtime request comes right after the disclosure, and only after the user's tap | 8 |
| 5 | Back in the app: the card now says it starts when the car connects | Status line "Starts when the car connects and stops ... after it disconnects" | 4 |
| 6 | Close the app (Home, swipe it away from Recents), lock the phone | The app is not on screen | 4 |
| 7 | Start the car (phone connects over Bluetooth); unlock and pull down the notification shade | The trip notification "Started automatically when <car> connected", while the app is closed | 8 |
| 8 | Drive a short way (cut, or speed up the clip) with the notification still showing | Location used in the background while the app isn't open | 10 |
| 9 | Turn the car off; show the "Car disconnected ... stops and saves at <time>" notification | The automatic stop and grace period | 6 |
| 10 | Open the app > Trips: the saved trip with its distance | What the location is used for (a mileage log entry), and that no map/route is stored | 6 |
| 11 | Optional: Settings > Apps > Vectura Garage > Permissions > Location > "Allow only while using the app"; back in the app the card offers "Allow all the time" again, and a car connection shows the "Start trip?" notification instead | The feature still works without background location (fallback) | 10 |

For the foreground service declaration the same video works: shots 7-9 show the ongoing
notification with Pause and Stop. If you want a shorter second video, record a manual trip:
Trips tab > Start trip > Home > notification with the distance > Stop > saved trip.
