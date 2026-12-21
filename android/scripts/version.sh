#!/bin/sh
# Writes the version of a release into version.properties, where F-Droid reads it at the tag (its update check):
# scripts/version.sh 1.2.3. git release runs it as a bump step (.git-release.toml). The version code is the one
# app/build.gradle.kts computes, which checks the file: 1.2.3 is 1020399, its pre-release 1.2.3-rc.2 is 1020302.
set -eu
version="${1:?usage: version.sh MAJOR.MINOR.PATCH[-suffix]}"
part() { printf '%s\n' "$version" | sed -nE "s/^([0-9]+)\.([0-9]+)\.([0-9]+)(-[^0-9]*([0-9]*).*)?\$/\\$1/p"; }
major=$(part 1) minor=$(part 2) patch=$(part 3) suffix=$(part 4) number=$(part 5)
if [ -z "$major" ]; then
	echo "version $version is not MAJOR.MINOR.PATCH[-suffix]" >&2
	exit 1
fi
if [ "$major" -ge 2000 ] || [ "$minor" -ge 100 ] || [ "$patch" -ge 100 ]; then
	echo "version $version is out of the range of a version code" >&2
	exit 1
fi
if [ -z "$suffix" ]; then pre=99; elif [ -z "$number" ]; then pre=0; elif [ "$number" -gt 98 ]; then pre=98; else pre=$number; fi
cat > "$(dirname "$0")/../version.properties" <<END
# The version of the latest release, written by scripts/version.sh (git release); F-Droid reads it at the tag.
versionName=$version
versionCode=$((major * 1000000 + minor * 10000 + patch * 100 + pre))
END
