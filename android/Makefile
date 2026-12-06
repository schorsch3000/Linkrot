# The Android app. Needs a JDK (17 or newer) and the Android SDK: JAVA_HOME and ANDROID_HOME, or both in ../.tools
# (jdk/ and android-sdk/), which survives a rebuild of the dev container. Gradle itself comes with the wrapper.
TOOLS := $(abspath ../.tools)
export JAVA_HOME ?= $(if $(wildcard $(TOOLS)/jdk/bin/java),$(TOOLS)/jdk)
export ANDROID_HOME ?= $(if $(wildcard $(TOOLS)/android-sdk),$(TOOLS)/android-sdk)
export GRADLE_USER_HOME ?= $(if $(wildcard $(TOOLS)),$(TOOLS)/gradle-home,$(HOME)/.gradle)
GRADLE := ./gradlew --console=plain

.PHONY: build test lint dist clean precommit filekinds install audit repro fmt

build:
	$(GRADLE) assembleDebug

test:
	$(GRADLE) testDebugUnitTest

# the icons of the file kinds come from the download page of the server
FILEKINDS := app/src/main/java/io/github/schorsch3000/linkrot/model/FileKind.kt
filekinds:
	php scripts/filekinds.php > $(FILEKINDS)

lint:
	@php scripts/filekinds.php | cmp -s - $(FILEKINDS) || { echo "$(FILEKINDS) is not current: make filekinds" >&2; exit 1; }
	$(GRADLE) lintDebug

# a release APK, signed if app/keystore.properties exists (see docs/ANDROID.md)
dist:
	$(GRADLE) assembleRelease

clean:
	$(GRADLE) clean

precommit: lint test

# the root Makefile forwards these to every part; the app has nothing to do for them (Dependabot watches its libraries)
install audit repro fmt:
	@echo "android: nothing to do for $@"
