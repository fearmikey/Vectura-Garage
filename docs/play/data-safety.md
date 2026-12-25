# Data safety form: answer sheet

Play Console > the app > **Policy and programs > App content > Data safety**. Each answer below
says what to tick and why, checked against the code (see [docs/PRIVACY.md](../PRIVACY.md) for
the full list of network features).

## Recommended answers

### Data collection and security

| Question | Answer | Why |
|---|---|---|
| Does your app collect or share any of the required user data types? | **No** | Nothing goes to me or to any party I work with: no analytics, crash reporting, ads or third-party SDKs. See the reasoning below for each feature that sends data. |

Answering **No** skips the encryption, deletion and per-data-type questions. The listing then
shows "No data collected" and "No data shared with third parties".

### Why "No" holds for each feature that touches data

Google counts data as **collected** when the app sends it off the device, and lists what doesn't
count: data processed only on the device, end-to-end encrypted data, and (in its FAQ) data the
user uploads to their *own* storage or cloud account when the app's developer never accesses it.

| Feature | What leaves the phone | Collected? |
|---|---|---|
| Location (trip tracking, automatic trips) | Nothing. GPS positions are used on the phone to measure distance; saved trips keep dates, odometer and distance, never coordinates. | No: on-device processing only. |
| Photos, documents, records | Nothing, unless the user turns on one of the three features below. | No |
| LubeLogger sync, Vectura Garage Server sync, WebDAV backup | The user's records, photos and attachments, to a server **the user** runs and enters into the app. | No: the user's own storage. I have no access to these servers and run none; Google's FAQ answer for user-chosen Drive/Dropbox uploads ("your app does not need to declare the collection of this data") covers this. |
| VIN decoding (NHTSA vPIC) | The VIN the user typed or scanned, when they enter it. | No. A VIN identifies a vehicle, not a person, and isn't one of Play's user data types. NHTSA answers the lookup; the app keeps nothing on any server. |
| Recall lookup (NHTSA) | Year, make and model. | No: not user data. |
| Wi-Fi OBD2 adapter | OBD2 commands to the adapter on its own Wi-Fi network. | No: a local device, not a server. |
| Camera (VIN barcode, server QR code) | Nothing. Decoded on the phone, never saved. | No |

### If you'd rather declare the VIN (belt and braces)

Only if a reviewer asks, or if you prefer to over-declare. Tick **Yes, collects** and then:

* Data type: **Personal info > Other info** (describe it as "Vehicle identification number
  (VIN), only when the user decodes it").
* Collected: Yes. Shared: No.
* Processed ephemerally: **Yes** (the app sends it, shows the answer, and nothing is stored on any
  server of mine).
* Required or optional: **Optional** (users can skip VIN decoding).
* Purpose: **App functionality**.
* Encrypted in transit: **Yes** (the app only talks to NHTSA over HTTPS; the network security
  config forbids plain HTTP for nhtsa.gov).
* Deletion request: **No** (no account, nothing stored by me). Note that this question asks for a
  deletion URL in some cases; with "processed ephemerally" it shouldn't.

Don't declare the self-hosted sync data even then: answering "Yes, encrypted in transit" for it
would be false (the app allows plain `http://` for home-network servers), and it isn't collection
under Google's FAQ.

## Other App content questions

| Section | Answer |
|---|---|
| Privacy policy | `https://github.com/fearmikey/Vectura-Garage/blob/master/docs/PRIVACY.md` |
| Ads | **No, my app does not contain ads.** (The Play build has no affiliate store; the F-Droid/GitHub builds do, behind an opt-in switch.) |
| App access | **All functionality is available without special access** (no login). |
| Content rating | See [content-rating.md](content-rating.md). |
| Target audience and content | See [content-rating.md](content-rating.md#target-audience-and-content). |
| News app | No |
| COVID-19 contact tracing and status apps | No (not this kind of app) |
| Data safety | As above |
| Government apps | No |
| Financial features | **My app doesn't provide any financial features** (cost tracking and mileage reimbursement are personal records, not financial services). |
| Health apps | No health features |
| Advertising ID | No (the app doesn't use the advertising ID, and the manifest has no `AD_ID` permission) |
| Sensitive permissions: location | Fill in [permissions-declarations.md](permissions-declarations.md). |
