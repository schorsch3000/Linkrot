# Android app

The app is the phone's side of linkrot, not the whole CLI: it uploads what other apps share, lists the files of the
host, changes their lifetime and their downloads, deletes them, and opens a link in the browser to download. It does
not touch the settings, the pages or the tokens of the host.

## Connecting a phone

On a computer that has `lr` set up:

```
lr token new phone --qr
```

It mails the code of the host as every `token` command does, then prints a QR code and below it the link it holds,
`linkrot://add?name=phone&server=https://files.example.com&token=lr_...`. Scan it with the app (Scan QR code), or open
the link on the phone. The app checks the token with the server (`GET /api/v1/limits`) before it keeps it.

The token of `--qr` has the scope `files` (see [SERVER.md](SERVER.md#scopes)): whoever finds the phone can handle your
files until you revoke the token, but cannot change the look of the host. If the app is given a token of the scope
`full`, it says so and asks. Server and token can also be typed in (Enter by hand).

**The QR code is the token.** Do not show it to a camera other than the phone's. Revoke a lost phone with
`lr token rm phone`; Disconnect in the app only forgets the token, it keeps working on the server until it is revoked.

## Installing

Every release has `linkrot-<version>.apk`. Download it on the phone and open it; Android asks once to allow installing
from the browser (or the file manager). Updates are installed the same way, over the old version: they are signed with
the same key. Check a download with `SHA256SUMS` and `gh attestation verify linkrot-<version>.apk --repo
schorsch3000/Linkrot`, like the other files ([DEPLOYMENT.md](DEPLOYMENT.md#verifying-a-release)).

### From the F-Droid repository

The project's own F-Droid repository serves the same signed APKs as the releases, so the F-Droid app installs and updates
linkrot: open
[https://schorsch3000.github.io/Linkrot/fdroid/repo?fingerprint=2348EE9DFF99BACBA757BE478027D1DE75E70E5B3AAA7A6A2A4415C6D1B72FEC](https://schorsch3000.github.io/Linkrot/fdroid/repo?fingerprint=2348EE9DFF99BACBA757BE478027D1DE75E70E5B3AAA7A6A2A4415C6D1B72FEC)
on the phone (F-Droid takes it over), or in F-Droid, Settings, Repositories, add `https://schorsch3000.github.io/Linkrot/fdroid/repo`.
The index of the repository is signed with the key of this fingerprint (SHA-256), which F-Droid shows when it adds it:

```
23 48 EE 9D FF 99 BA CB A7 57 BE 47 80 27 D1 DE 75 E7 0E 5B 3A AA 7A 6A 2A 44 15 C6 D1 B7 2F EC
```

The app has the same signature as the APK of a release, so both ways update each other.

## Using it

- **Share** a file, several files, a photo or a text to linkrot from any app. A dialog over that app takes the name (of one
  file), the lifetime (the presets the host allows, up to its maximum) and the number of downloads. The choice is
  remembered for the next time. A shared text becomes a `.txt` file.
- The file is first copied into the cache of the app (and hashed on the way); then the upload runs in the background with
  a notification, in chunks as the CLI does it. A lost connection costs one chunk; without network it waits, and if the
  app is killed it starts again and resumes by the hash. The copy is removed when the upload is done or has failed for
  good.
- When it is done, the link is copied and can be shared (or shown as a QR code); the notification has Copy link and Share
  link too. A file the server has already gives its existing link, with its own expiry.
- The **list** shows the files of the host, newest first, with size, the time until they rot and the downloads left, and
  the running uploads above them. Tap a file for its link (Open, QR code, Copy, Share), to change its lifetime (counted
  from now) and its downloads left, or to delete it.

## Limits and caveats

- Android 8 (API 26) or newer.
- The token is encrypted with a key of the Android Keystore and kept out of backups and device transfers: a new phone
  needs a new token.
- Plain http is refused, except to the phone itself (`localhost`, `127.0.0.1`); the same rule as the CLI.
- A big file needs its size in free space in the cache of the app while it is uploaded.
- With a server from before `/limits` the app offers 1 hour to 1 year and lets the server refuse what is over its cap; a
  server from before scopes does not know the scope of a token at all (`lr token new --qr` refuses to work with it).
- No download into the app: Open hands the link to the browser, which shows the download page.

## Building

```
make -C android build      # app/build/outputs/apk/debug/app-debug.apk
make -C android test       # unit tests, the uploader against the real server (php), screenshots
make -C android lint       # Android lint, and that the file kinds are current
make -C android dist       # dist/linkrot-<VERSION>.apk, minified and signed (see Releases)
```

It needs a JDK (17 or newer) and the Android SDK, through `JAVA_HOME` and `ANDROID_HOME`, or in `.tools/jdk` and
`.tools/android-sdk` of the repository (which the dev container keeps). Gradle comes with the wrapper; its cache goes to
`.tools/gradle-home` when `.tools/` exists. The root Makefile includes the app only where the SDK is found.

## Releases

The release workflow builds `linkrot-<version>.apk` from the tag (`v1.2.3` gives the version name `1.2.3` and the
version code `1020399`; a pre-release `v1.2.3-rc2` gets `1020302`, so the release replaces it on the phone), signs it,
checks the signature with `apksigner` and attaches it to the release.

Tag a release with [git release](https://github.com/schorsch3000/git-release) (`git release minor`): its bump step
(`.git-release.toml`) runs `android/scripts/version.sh`, which writes the version and its version code into
`android/version.properties`, committed as `release: <tag>` below the tag. F-Droid reads the file at the tag, and a Gradle
build without `-PlinkrotVersion` takes its version from there. The release workflow refuses a tag whose
`version.properties` has another version, and the build one whose version code is not the computed one.

Android installs an update only if it is signed with the same key as the installed app. So there is **one key for all
releases, for good**: losing it means that every phone has to uninstall the app (and connect again) to get the next
version. Make it once and keep the `.jks` and its passwords somewhere safe, outside the repository:

```
keytool -genkeypair -keystore linkrot-release.jks -alias linkrot -keyalg RSA -keysize 4096 -validity 36500 \
  -dname "CN=linkrot"
```

Then give the workflow four repository secrets (Settings, Secrets and variables, Actions), for example with `gh`:

```
base64 -w0 linkrot-release.jks | gh secret set ANDROID_KEYSTORE
gh secret set ANDROID_KEYSTORE_PASSWORD     # the store password
gh secret set ANDROID_KEY_ALIAS --body linkrot
gh secret set ANDROID_KEY_PASSWORD          # the key password (keytool asks for none: the store password)
```

Without them the release fails before anything is published, instead of attaching an APK that cannot be installed. The
passwords go into a properties file on the runner: avoid backslashes in them.

Locally, `app/keystore.properties` (not in git) names the key, and `make -C android dist VERSION=1.2.3` signs with it;
without it the APK is `dist/linkrot-<version>-unsigned.apk`, good for nothing but a look at its size:

```
storeFile=/path/to/linkrot-release.jks
storePassword=...
keyAlias=linkrot
keyPassword=...
```

CI builds the release APK unsigned on every push, so a broken release build shows up before a tag.

## F-Droid

The app has no proprietary dependency (no Google Play services, no Firebase, no tracking), so it fits F-Droid. What F-Droid
needs from the repository:

- `fastlane/metadata/android/en-US/` at the root: title, short and full description, the icon and the screenshots.
  `make -C android fastlane` renders the icon (`StoreIconTest`) and the screenshots (`ScreenshotTest`) again and copies
  them there; run it when the screens change, and commit the result.
- A changelog per release, `changelogs/<versionCode>.txt` there (`1020399.txt` for 1.2.3), at most 500 characters.
  git release writes it with `android/scripts/changelog.sh`: one line per commit since the previous tag that changes
  what goes into the APK (the app, its build, its libraries; Dependabot's bumps become "Updated libraries"). To say it
  better, write and commit the file before `git release`: an existing changelog is kept.
- No dependency metadata in the APK signing block (`dependenciesInfo` in `app/build.gradle.kts`): it is encrypted for
  Google and F-Droid's scanner refuses it.
- A reproducible release build. The same commit and version give the same unsigned APK, byte for byte, in another
  directory and without the Gradle build cache. So F-Droid can build the app, compare it with `linkrot-<version>.apk` of
  the GitHub release (`Binaries` in the recipe) and ship that one, signed with the key of the project: the app then
  updates over an install from GitHub and the other way round. Keep it so: nothing in the build may depend on the time,
  the path or the machine.

The recipe for [fdroiddata](https://gitlab.com/fdroid/fdroiddata) is `android/fdroid/io.github.schorsch3000.linkrot.yml`.
`AllowedAPKSigningKeys` is the SHA-256 of the certificate of the release key (`apksigner verify --print-certs
linkrot-<version>.apk`). Before a merge request there: put the full commit hash of the tag into `commit`, and check it
with `fdroid lint`, `fdroid rewritemeta` and `fdroid build -v io.github.schorsch3000.linkrot:<versionCode>` in a checkout
of fdroiddata ([Quick Start](https://f-droid.org/docs/Submitting_to_F-Droid_Quick_Start_Guide/)); the build downloads
the APK of the GitHub release and compares it. Releases up to 0.16.1 have the dependency metadata in their signing block,
which `fdroid scanner` refuses: the first version for F-Droid is the first release after it was turned off.

F-Droid finds a new release by itself: its update check (`UpdateCheckMode: Tags`, `UpdateCheckData`) reads
`android/version.properties` at the latest tags, and `AutoUpdateMode: Version` adds the build entry for it. Tags from
before the file (up to `v0.17.0`) have no version for it; the first version in the recipe is the first release after.

## F-Droid repository

`.github/workflows/fdroid-repo.yml` publishes the repository on GitHub Pages after every successful release (and by hand,
Run workflow): `.github/scripts/fdroid-repo.sh` puts the APKs of the three latest releases (no pre-releases), exactly as
they are attached to them, into a repository with the descriptions, icon and screenshots of `fastlane/`, and
`fdroid update` signs its index. Nothing is built again, and the APKs keep the signature of the release key.

The index is signed with a key of its own, not the release key. Make it once and keep it like the release key: a new
one makes every phone remove and add the repository again.

```
keytool -genkeypair -keystore linkrot-fdroid.p12 -storetype PKCS12 -alias linkrot-fdroid -keyalg RSA -keysize 4096 \
  -validity 36500 -dname "CN=linkrot F-Droid repository"
base64 -w0 linkrot-fdroid.p12 | gh secret set FDROID_KEYSTORE
gh secret set FDROID_KEYSTORE_PASSWORD     # the store password
gh secret set FDROID_KEY_ALIAS --body linkrot-fdroid
gh secret set FDROID_KEY_PASSWORD          # with PKCS12 the same as the store password
```

GitHub Pages must be on (Settings, Pages, Source: GitHub Actions). The workflow runs on the default branch, which the
`github-pages` environment allows to deploy. To build the repository locally, with fdroidserver
(`.github/fdroid/requirements.txt`) installed and the APKs in a folder: `FDROID_KEYSTORE=... FDROID_KEYSTORE_PASSWORD=...
FDROID_KEY_ALIAS=... FDROID_KEY_PASSWORD=... .github/scripts/fdroid-repo.sh APK_DIR OUT_DIR`.

## Development notes

The screenshot tests (Robolectric and Roborazzi) render the screens on the JVM in light and dark into
`app/build/outputs/roborazzi/`, to compare them with the web pages. The icons of the file kinds are generated from
`server/app/src/Web/FileKind.php` (`make -C android filekinds`), so the app draws what the download page draws.

Kotlin, Jetpack Compose, OkHttp, WorkManager, kotlinx.serialization, ZXing (no Google Play services, so it can go to
F-Droid).
