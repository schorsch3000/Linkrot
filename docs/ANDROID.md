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
make -C android dist       # the release APK, minified; signed if app/keystore.properties exists
```

It needs a JDK (17 or newer) and the Android SDK, through `JAVA_HOME` and `ANDROID_HOME`, or in `.tools/jdk` and
`.tools/android-sdk` of the repository (which the dev container keeps). Gradle comes with the wrapper; its cache goes to
`.tools/gradle-home` when `.tools/` exists. The root Makefile includes the app only where the SDK is found.

`app/keystore.properties` (not in git) names the release key:

```
storeFile=/path/to/release.jks
storePassword=...
keyAlias=linkrot
keyPassword=...
```

The screenshot tests (Robolectric and Roborazzi) render the screens on the JVM in light and dark into
`app/build/outputs/roborazzi/`, to compare them with the web pages. The icons of the file kinds are generated from
`server/app/src/Web/FileKind.php` (`make -C android filekinds`), so the app draws what the download page draws.

Kotlin, Jetpack Compose, OkHttp, WorkManager, kotlinx.serialization, ZXing (no Google Play services, so it can go to
F-Droid).
