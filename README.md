# Artifacts

An Android app that installs and updates the apps a GitHub account has released, on the phone and on a watch with
Wear OS. Signed in, it also shows what the account's Actions have built. Material You (dynamic color), edge-to-edge,
and a side-by-side list/detail layout when a foldable such as the Pixel Fold is open.

## Get the app

Download `artifacts-(version).apk` from the [latest release](../../releases/latest).

Every push also makes a test build in GitHub Actions. Open the latest **Build APK** run
under the Actions tab, download the `artifacts-app` artifact, unzip it and
install the APK. After that the app can update itself, since it lists this repo too.

## Apps

The first page lists every app with a release under one GitHub name, with a button to install, update or open it. It
needs no account and no token. *Settings → GitHub → Account* changes whose apps are listed.

GitHub answers 60 questions an hour to those who are not signed in, for all devices in one home together. So the app
remembers what it was told, and only asks again about repositories that have changed. If the limit is reached, it says
until when.

Tap an app to read what is new in its latest release. *Share* there shows a QR code for another phone to download the
app, which works without Artifacts, and sends the link to one that is further away.

With *Settings → Updates and installing → Tell me about updates* the app looks once a day and shows a notification, once
for each new version.

*Update while charging*, in the same place, lets updates go in by themselves while the phone charges on Wi-Fi and nobody
uses it. It is off unless you turn it on, and covers only apps that Artifacts has installed or updated before, because
Android asks about all others. It never adds an app and never deletes one.

### On a watch

Apps made for Wear OS are listed under *Watch*. The phone installs them over Wi-Fi with Android's wireless debugging,
without a computer:

1. On the watch, open *Settings → System → About → Versions* and tap *Build number* seven times. Some watches have
   *About* right in *Settings*.
2. In *Developer options*, turn on *ADB debugging* and *Wireless debugging*, then tap *Pair new device* there.
3. On the phone, tap *Set up watch* and type the code.

That is needed once. Later, turn on Wireless debugging and tap *Connect*; *Update all* then covers the watch as well.
Turn it off again afterwards to save the battery of the watch. The key that the watch trusts stays in the app's private
storage.

## Signing in

Only for private repositories, and for the test builds under *Builds*. Open *Settings → GitHub → Sign in with a token*.

1. Create a token at <https://github.com/settings/personal-access-tokens/new>:
   - Fine-grained: *Repository access → All repositories*, permissions *Actions: Read*, *Contents: Read* and
     *Metadata: Read*. (A fine-grained token covers one owner; pick the organisation as owner to see its repos.)
   - Or a classic token with the `repo` scope, which covers every repo you can reach.
2. Paste it into the app.

## Installing test builds

Settings (gear icon) → *Updates and installing* → *Install with*:

- **App Manager** (default): hands the APK to
  [App Manager](https://github.com/MuntashirAkon/AppManager). Split bundles
  (`.apks`, `.apkm`, `.xapk`) always go to App Manager.
- **System installer**: Android's own installer. Allow *Install unknown apps*
  for Artifacts when Android asks.
- **Ask every time**: Android's app picker.

## Updating every app at once

The card above the apps compares the apps on the phone with the latest GitHub release of each repository.
**Update all** downloads the newer ones and installs them one after another. This always goes through Android's own
installer, whatever *Install with* says. Android asks once for each app, and later updates of it can go through
without a question.

- Only releases count, not Actions artifacts, since those are usually signed with another key.
- Every download is compared with the SHA-256 fingerprint that GitHub keeps of the file, and is not installed if they
  differ.
- A copy with another signature, such as a test build, is left out of *Update all*. The card offers **Uninstall and
  install release** for it, which deletes that app's data after a warning.

## Look

Settings can be searched, and change how the app looks:

- **Look:** light, dark or pure black; colors from the wallpaper (Android 12 and later), or eleven accents and any
  hue of your own; four palettes, three levels of contrast and four corner sizes.
- **Motion:** springs that bounce or glide, their speed, and **Reduce motion**.

## Stable signing of test builds (so they install over each other)

Releases do not use these secrets, only `RELEASE_KEY` (see [Releasing](#releasing)).

Without these secrets each CI build is signed with a throwaway key, and Android
refuses to install a new build over an old one. One-time setup on a computer
with a JDK:

```sh
keytool -genkeypair -keystore release.jks -alias artifacts \
  -keyalg RSA -keysize 2048 -validity 20000 -dname "CN=Artifacts"
base64 -w0 release.jks > release.jks.b64     # macOS: base64 -i release.jks
```

Then in the repo: *Settings → Secrets and variables → Actions → New repository secret*:

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | contents of `release.jks.b64` |
| `SIGNING_STORE_PASSWORD` | the keystore password you chose |
| `SIGNING_KEY_ALIAS` | `artifacts` |
| `SIGNING_KEY_PASSWORD` | the key password (same as above unless you set another) |

Keep `release.jks` somewhere safe and out of git.

What comes next is in [ROADMAP.md](ROADMAP.md).

## Releasing

Raise `versionCode` and `versionName` in `app/build.gradle.kts` and write what is new to
`fastlane/metadata/android/en-US/changelogs/(versionCode).txt`. Once that is merged into `main`, the workflow Release
tests, builds, signs and publishes it. Changes that leave the version alone release nothing. The secret `RELEASE_KEY`
holds the signing key in Base64. Without it, or with another key than the latest release has, nothing is published.


## Notes

- The token is kept in app-private storage; Android backup is turned off.
- `versionCode` and `versionName` are set by hand in `app/build.gradle.kts`; raise both for each release.

## Build locally

Needs JDK 17 and the Android SDK (API 37): `./gradlew assembleRelease`. `./gradlew testDebugUnitTest` runs the unit and screen tests.
The workflow *Watch test* pairs with an emulated watch and installs an app on it.
