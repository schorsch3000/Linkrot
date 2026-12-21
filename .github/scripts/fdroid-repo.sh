#!/usr/bin/env bash
# Builds the F-Droid repository of the app from APKs that are already built and signed (nothing is built again):
#   fdroid-repo.sh APK_DIR OUT_DIR
# OUT_DIR/fdroid/repo is what the F-Droid client reads (docs/ANDROID.md, F-Droid repository). The APKs keep their
# signature; only the index is signed, with the repository key:
#   FDROID_KEYSTORE           path of the keystore of the repository key (not the key of the APKs)
#   FDROID_KEYSTORE_PASSWORD  its store password
#   FDROID_KEY_ALIAS          the alias of the key
#   FDROID_KEY_PASSWORD       its password
#   FDROID_REPO_URL           default https://schorsch3000.github.io/Linkrot/fdroid/repo
# Needs fdroidserver (.github/fdroid/requirements.txt) and the Android SDK (ANDROID_HOME) for apksigner.
set -euo pipefail

apks="$(cd "${1:?usage: fdroid-repo.sh APK_DIR OUT_DIR}" && pwd)"
out="${2:?usage: fdroid-repo.sh APK_DIR OUT_DIR}"
: "${FDROID_KEYSTORE:?}" "${FDROID_KEYSTORE_PASSWORD:?}" "${FDROID_KEY_ALIAS:?}" "${FDROID_KEY_PASSWORD:?}" "${ANDROID_HOME:?}"
url="${FDROID_REPO_URL:-https://schorsch3000.github.io/Linkrot/fdroid/repo}"
root="$(cd "$(dirname "$0")/../.." && pwd)"
app=io.github.schorsch3000.linkrot

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/repo" "$work/metadata/$app"
cp "$apks"/*.apk "$work/repo/"
# the icon of the repository (repo_icon): fdroid update copies it from here into repo/icons/
cp "$root/fastlane/metadata/android/en-US/images/icon.png" "$work/linkrot.png"
# the descriptions, the icon and the screenshots of the store listing, where fdroid update looks for them
cp -r "$root/fastlane/metadata/android/en-US" "$work/metadata/$app/en-US"

cat >"$work/metadata/$app.yml" <<EOF
Categories:
  - File Transfer
License: GPL-3.0-only
AuthorName: Schorsch3000
AuthorEmail: linkrot@shnbk.de
WebSite: https://github.com/schorsch3000/Linkrot
SourceCode: https://github.com/schorsch3000/Linkrot
IssueTracker: https://github.com/schorsch3000/Linkrot/issues
Changelog: https://github.com/schorsch3000/Linkrot/releases
EOF

# config.yml holds the passwords: only the owner may read it, and fdroid refuses it otherwise
(
	umask 077
	cat >"$work/config.yml" <<EOF
sdk_path: $ANDROID_HOME
repo_url: $url
repo_name: linkrot
repo_icon: linkrot.png
repo_description: >-
  The Android app of linkrot (https://github.com/schorsch3000/Linkrot), straight from its GitHub releases: the same
  APKs, signed with the same key.
archive_older: 0
repo_keyalias: $FDROID_KEY_ALIAS
keystore: $FDROID_KEYSTORE
keystorepass: $FDROID_KEYSTORE_PASSWORD
keypass: $FDROID_KEY_PASSWORD
EOF
)

(cd "$work" && fdroid update --pretty --use-date-from-apk)

rm -rf "$out/fdroid"
mkdir -p "$out/fdroid"
cp -r "$work/repo" "$out/fdroid/repo"
# the root of the site leads to the page of the repository (its link and QR code)
cat >"$out/index.html" <<'EOF2'
<!doctype html>
<meta charset="utf-8">
<title>linkrot F-Droid repository</title>
<meta http-equiv="refresh" content="0; url=fdroid/repo/index.html">
<a href="fdroid/repo/index.html">linkrot F-Droid repository</a>
EOF2
