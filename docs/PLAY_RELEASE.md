# Google Play release

Vectura Garage is free on Google Play (no ads, no purchases), next to F-Droid and the GitHub
APK. The Play edition is the same app with the same package (`com.fearmikey.garage`), version and
signing key; it only leaves out the donation prompt, the Buy Me a Coffee links and the affiliate
store, because Play doesn't allow links to outside payments.

Store listing texts, the Data safety answers, the permission declarations, screenshots and the
feature graphic are in [docs/play/](play/README.md). The privacy policy for the listing is
[docs/PRIVACY.md](PRIVACY.md).

## How the Play build differs (and why F-Droid is unaffected)

The Play build is selected with a Gradle property, not a product flavor:

| | F-Droid / GitHub | Google Play |
|---|---|---|
| Command | `./gradlew assembleRelease` (unchanged) | `./gradlew -Pdistribution=play bundleRelease` |
| Output | `app/build/outputs/apk/release/app-release-unsigned.apk` | `app/build/outputs/bundle/release/app-release.aab` |
| `BuildConfig.PLAY_BUILD` | `false` | `true` |
| Donation prompt, Buy Me a Coffee, affiliate store | shown | compiled out (`FlavorConfig.donationsEnabled`) |
| applicationId, versionCode, versionName, dependencies | same | same |

A product flavor would rename every task (`assembleRelease` would become `assembleFdroidRelease`)
and break the merged fdroiddata recipe (`gradle: yes`) and `scripts/build-release.sh`. With the
property left out, the build is the F-Droid build exactly as before, so nothing changes for
F-Droid's reproducible-build check. `-Pdistribution` accepts only `play`; any other value fails
the build. The bundle keeps every language in the base module (`bundle.language.enableSplit =
false`) so the in-app language picker keeps working on Play installs.

## One-time setup in Play Console (Michael)

1. **Developer account.** Personal or organization (still open). A personal account created now
   has to run a closed test with at least 12 testers for 14 days before it can publish to
   production; an organization account (D-U-N-S number) skips that.
2. **Create the app**: name "Vectura Garage", default language English (United States), App,
   Free. "Free" can't be changed to paid later.
3. **App content**: privacy policy URL
   `https://github.com/fearmikey/Vectura-Garage/blob/master/docs/PRIVACY.md`; Ads: No; then
   Data safety, content rating, target audience and the permission declarations from
   [docs/play/](play/README.md).
4. **Play App Signing with the existing key** (next section). Do this before the first upload:
   the first bundle uploaded without it makes Google generate a new key, and that choice is
   permanent.

## Play App Signing with the existing release key

Play signs the APKs it delivers with an *app signing key* it stores. Give it the key the GitHub
and F-Droid builds already use (certificate SHA-256
`4171af965565fe07585f8fd7d2f936f5724d8d9fabe70f1d9a6c7cee8a8a327b`). Then Play installs and
F-Droid/GitHub installs have the same signature, and people can move between stores without
uninstalling (Android only refuses an update whose versionCode is lower than the installed one).
If Google generated its own key instead, switching stores would mean uninstalling and losing the
app's data.

Everything below runs on Tower, where the keystore is. No password goes on a command line or
into a file other than `release.env`.

1. In Play Console: the app > **Test and release > App integrity > App signing** (on a new app
   it is also offered during the first release) > **Choose signing key** > **Use existing app
   signing key from Java keystore**.
2. Download the two files the page offers, `pepk.jar` and `encryption_public_key.pem`, into
   `~/Downloads`. The public key is specific to this app; download it from this app's page.
3. Find the key alias (asks for the keystore password, prints only aliases):
   ```bash
   keytool -list -keystore ~/Documents/Keystores/Garage-Release.jks | grep PrivateKeyEntry
   ```
   The alias is the first word of the line.
4. Export the key encrypted for Google (asks for the keystore and key passwords):
   ```bash
   cd ~/Downloads
   java -jar pepk.jar \
     --keystore="$HOME/Documents/Keystores/Garage-Release.jks" \
     --alias=<ALIAS> \
     --output=garage-app-signing-key.zip \
     --include-cert \
     --rsa-aes-encryption \
     --encryption-key-path=encryption_public_key.pem
   ```
   Use `~/android-studio/jbr/bin/java` if `java` isn't on PATH. The zip is encrypted to Google's
   key, but it is still your private key: upload it and delete it. If pepk stops with "Cannot
   find any provider supporting RSA/NONE/OAEPWithSHA1AndMGF1Padding", download `pepk.jar` again
   from the same page (older copies have that bug) and rerun.
5. Upload `garage-app-signing-key.zip` on the same page and save. Then delete it:
   `rm ~/Downloads/garage-app-signing-key.zip`.
6. **Upload key.** The simplest setup uses the same key as the upload key too: don't register a
   separate one, and `scripts/build-play-bundle.sh` signs bundles with it. (Google suggests a
   separate upload key, which can be reset through Play support if it's ever lost or leaked. If
   you want that later: create a new key in a new keystore, export its certificate with
   `keytool -export -rfc -keystore <upload.jks> -alias <alias> -file upload_certificate.pem`,
   register it under App integrity > Upload key certificate, and set `KEYSTORE`/`KEY_ALIAS` for
   the Play script to it. The app signing key itself never changes.)
7. Check: App integrity > App signing > **App signing key certificate**, SHA-256 must read
   `41:71:AF:96:...:32:7B`, the same as above.

## Each release

Order: cut the release exactly as before (AGENTS.md RELEASE WORKFLOW: tag, `build-release.sh`,
GitHub release). Then, for the same tag:

```bash
scripts/build-play-bundle.sh vX.Y.Z
```

It clones the pushed tag, builds `-Pdistribution=play bundleRelease`, refuses a bundle that still
contains the donation link or lacks the tag's versionName, signs it with `jarsigner` using the
same `~/.config/garage-release/release.env` as the APK script, and refuses a certificate other than
`4171af96...`. It writes `dist/vX.Y.Z/vectura-garage-X.Y.Z-play.aab`; it never touches
`app-release.apk`.

Then in Play Console: **Test and release > Production** (or the closed test track while that
runs) > **Create new release** > upload the `.aab` > release name `X.Y.Z` > release notes: paste
`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (500 characters max, same as
F-Droid) > **Next** > **Save and publish**. Review usually takes from a few hours to a few days.

The versionCode is the same as the F-Droid/GitHub release. That's fine: each store has its own
track, and a user moving between stores only needs the new store's version to be the same or
newer.

## Yearly upkeep

* Google raises the required target API level every year (new apps and updates need the latest
  level within about a year of its release). The app already targets API 37.
* Re-confirm the Data safety form and the background-location declaration when a release adds a
  network feature or a permission, and update [docs/PRIVACY.md](PRIVACY.md) first.
