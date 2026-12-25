# Google Play listing kit

Everything Play Console asks for, ready to paste. How to build, sign and upload the app is in
[docs/PLAY_RELEASE.md](../PLAY_RELEASE.md); the privacy policy is
[docs/PRIVACY.md](../PRIVACY.md).

This folder is separate from `fastlane/metadata/android/` on purpose: F-Droid reads that folder
(title, descriptions, screenshots), and its texts mention Buy Me a Coffee, which the Play listing
must not.

| File | Where it goes in Play Console |
|---|---|
| [listing/en-US/title.txt](listing/en-US/title.txt) (23/30 characters) | Grow users > Store presence > Main store listing > App name |
| [listing/en-US/short_description.txt](listing/en-US/short_description.txt) (78/80) | Main store listing > Short description |
| [listing/en-US/full_description.txt](listing/en-US/full_description.txt) (2,875/4,000) | Main store listing > Full description |
| `fastlane/metadata/android/en-US/images/icon.png` (512x512) | Main store listing > App icon |
| [feature-graphic.png](feature-graphic.png) (1024x500) | Main store listing > Feature graphic (redraw with `python3 scripts/play_feature_graphic.py`; `feature-graphic.svg` is the editable copy) |
| [screenshots/phone/](screenshots/phone/) (8 PNGs, 1080x1920) | Main store listing > Phone screenshots, in file-name order |
| [data-safety.md](data-safety.md) | App content > Data safety, plus Ads, App access and the other App content questions |
| [content-rating.md](content-rating.md) | App content > Content rating, Target audience and content; store settings (category, contact) |
| [permissions-declarations.md](permissions-declarations.md) | App content > Sensitive app permissions (location) and Foreground service permissions |
| [demo-video-shot-list.md](demo-video-shot-list.md) | The video both declarations ask for |

## Screenshots

Taken from the Play build (`-Pdistribution=play`, debug) on the Android 14 emulator at
1080x1920 (9:16, inside Play's 2:1 limit and above the 1080 px Play recommends for promotion),
clean status bar, with made-up data: three vehicles, a year of fill-ups, service history, a
schedule, trips and documents. The vehicle pictures are flat placeholder drawings; swap in real
photos of your own cars if you like (the maker emblems on the cards come from the app itself).

| # | File | Shows | Theme |
|---|---|---|---|
| 1 | `01-dashboard.png` | Dashboard: fleet overview and vehicle cards | Light |
| 2 | `02-schedule.png` | Maintenance schedule with intervals and "Log now" | Light |
| 3 | `03-fuel.png` | Fuel economy summary and trend chart | Light |
| 4 | `04-costs.png` | Total cost of ownership and category breakdown | Light |
| 5 | `05-documents-dark.png` | Registration with expiry and document photo | Dark |
| 6 | `06-trips.png` | Business trip summary, GPS trip, automatic trips | Light |
| 7 | `07-mileage-report-dark.png` | Mileage report with deductions | Dark |
| 8 | `08-backup-sync-dark.png` | Backups, import, WebDAV, Vectura Garage Server and LubeLogger sync | Dark |

Optional captions (Play shows none by default; use them if you make framed images later):
"Every vehicle at a glance", "Never miss a service", "Know your real mpg", "See what your car
really costs", "Documents with expiry reminders", "Log trips by hand, GPS or automatically",
"Mileage reports for taxes and reimbursement", "Your data, your servers".

## Checklist for the first submission (Michael)

1. Developer account (personal or organization: still your call; see docs/PLAY_RELEASE.md).
2. Create the app (free) and set up Play App Signing with the existing key **before** the first
   upload (docs/PLAY_RELEASE.md, "Play App Signing with the existing release key").
3. Paste the listing texts and upload the icon, feature graphic and screenshots.
4. Fill in App content from data-safety.md, content-rating.md and permissions-declarations.md.
5. Record and upload the demo video (demo-video-shot-list.md) and paste its link into both
   location declarations.
6. Build and sign the bundle with `scripts/build-play-bundle.sh vX.Y.Z` on Tower and upload it to
   a closed test (personal accounts: 12 testers for 14 days) or production.
