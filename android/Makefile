# The Android app. Needs a JDK (17 or newer) and the Android SDK: JAVA_HOME and ANDROID_HOME, or both in ../.tools
# (jdk/ and android-sdk/), which survives a rebuild of the dev container. Gradle itself comes with the wrapper.
TOOLS := $(abspath ../.tools)
export JAVA_HOME ?= $(if $(wildcard $(TOOLS)/jdk/bin/java),$(TOOLS)/jdk)
export ANDROID_HOME ?= $(if $(wildcard $(TOOLS)/android-sdk),$(TOOLS)/android-sdk)
export GRADLE_USER_HOME ?= $(if $(wildcard $(TOOLS)),$(TOOLS)/gradle-home,$(HOME)/.gradle)
# apksigner runs the java of the PATH
export PATH := $(if $(JAVA_HOME),$(JAVA_HOME)/bin:)$(PATH)
GRADLE := ./gradlew --console=plain
VERSION ?= dev
APKSIGNER = $(lastword $(sort $(wildcard $(ANDROID_HOME)/build-tools/*/apksigner)))
RELEASE_APK := app/build/outputs/apk/release

.PHONY: build test lint dist clean precommit filekinds fastlane install audit repro fmt

build:
	$(GRADLE) assembleDebug

test:
	$(GRADLE) testDebugUnitTest

# the icons of the file kinds come from the download page of the server
FILEKINDS := app/src/main/java/io/github/schorsch3000/linkrot/model/FileKind.kt
filekinds:
	php scripts/filekinds.php > $(FILEKINDS)

lint:
	shellcheck scripts/version.sh scripts/changelog.sh
	@php scripts/filekinds.php | cmp -s - $(FILEKINDS) || { echo "$(FILEKINDS) is not current: make filekinds" >&2; exit 1; }
	$(GRADLE) lintDebug

# The release APK in dist/: linkrot-<version>.apk, signed with the key of app/keystore.properties and verified, or
# linkrot-<version>-unsigned.apk without one (docs/ANDROID.md, Releases).
dist:
	rm -rf $(RELEASE_APK) dist
	$(GRADLE) assembleRelease -PlinkrotVersion=$(VERSION)
	mkdir -p dist
	@if [ -f $(RELEASE_APK)/app-release.apk ]; then \
		cp $(RELEASE_APK)/app-release.apk dist/linkrot-$(VERSION).apk && \
		$(APKSIGNER) verify --print-certs dist/linkrot-$(VERSION).apk; \
	else \
		cp $(RELEASE_APK)/app-release-unsigned.apk dist/linkrot-$(VERSION)-unsigned.apk; \
		echo "android: no app/keystore.properties, dist/linkrot-$(VERSION)-unsigned.apk cannot be installed" >&2; \
	fi

# The icon and the screenshots of the store listing (F-Droid reads ../fastlane/metadata/android), rendered by the tests.
FASTLANE := ../fastlane/metadata/android/en-US/images
SHOTS := $(foreach s,files file upload connect,$(s)-light) files-dark upload-dark
fastlane:
	$(GRADLE) testDebugUnitTest --tests '*.ScreenshotTest' --tests '*.StoreIconTest'
	cp app/build/outputs/roborazzi/icon.png $(FASTLANE)/icon.png
	rm -f $(FASTLANE)/phoneScreenshots/*.png
	n=1; for s in $(SHOTS); do cp app/build/outputs/roborazzi/$$s.png $(FASTLANE)/phoneScreenshots/$$n-$$s.png; n=$$((n + 1)); done

clean:
	$(GRADLE) clean
	rm -rf dist

precommit: lint test

# the root Makefile forwards these to every part; the app has nothing to do for them (Dependabot watches its libraries)
install audit repro fmt:
	@echo "android: nothing to do for $@"
