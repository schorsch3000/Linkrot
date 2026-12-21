#!/bin/sh
# Writes the changelog of a release for F-Droid, fastlane/metadata/android/en-US/changelogs/<versionCode>.txt, from the
# commits since the previous tag that change the app: scripts/changelog.sh PREVIOUS_TAG. git release runs it as a bump
# step after scripts/version.sh, whose version code it takes. A changelog written by hand before the release is kept.
set -eu
previous="${1:-}"
cd "$(dirname "$0")/../.."
code=$(sed -n 's/^versionCode=//p' android/version.properties)
file="fastlane/metadata/android/en-US/changelogs/$code.txt"
[ -e "$file" ] && exit 0
mkdir -p "$(dirname "$file")"

# what goes into the APK: the code and resources of the app, its build and its libraries
range=${previous:+$previous..}HEAD
subjects=$(git log --no-merges --format=%s "$range" -- android/app/src/main android/app/build.gradle.kts \
	android/app/proguard-rules.pro android/gradle/libs.versions.toml android/build.gradle.kts android/settings.gradle.kts |
	grep -v '^release: ' || true)
{
	printf '%s\n' "$subjects" | grep -v '^build(deps)' | grep . |
		sed -E 's/^[Aa]ndroid: //; s/ \(git-bug [0-9a-f]+\)$//; s/^/• /' || true
	if printf '%s\n' "$subjects" | grep -q '^build(deps)'; then echo "• Updated libraries"; fi
} > "$file.tmp"
[ -s "$file.tmp" ] || echo "• Maintenance release" > "$file.tmp"
# F-Droid shows up to 500 characters: whole lines, and … if some are left out
awk '{ n += length($0) + 1; if (n > 497) { print "…"; exit } print }' "$file.tmp" > "$file"
rm -f "$file.tmp"
git add "$file"
