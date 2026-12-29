GRADLE ?= gradle
ANDROID_HOME ?= $(HOME)/android-sdk
VERSION := $(shell sed -n 's/^[[:space:]]*versionName = "\([^"]*\)"/\1/p' app/build.gradle.kts)
APK := app/build/outputs/apk/standard/debug/app-standard-debug.apk
DOWNLOAD_DIR ?= /sdcard/Download
VERSIONED_APK := $(DOWNLOAD_DIR)/asl-v$(VERSION)-debug.apk
DEBUG_APK := $(DOWNLOAD_DIR)/asl-debug.apk

.PHONY: help apk test verify open clean

help:
	@echo "Targets:"
	@echo "  make apk     Build standard debug APK and copy it to $(DOWNLOAD_DIR)"
	@echo "  make test    Run JVM unit tests"
	@echo "  make verify  Run unit tests and build/copy the APK"
	@echo "  make open    Open the versioned APK installer (Termux)"
	@echo "  make clean   Clean Gradle build outputs"

apk:
	ANDROID_HOME="$(ANDROID_HOME)" $(GRADLE) :app:assembleStandardDebug --console=plain
	@test -f "$(APK)" || { echo "APK not found: $(APK)"; exit 1; }
	@mkdir -p "$(DOWNLOAD_DIR)"
	cp "$(APK)" "$(VERSIONED_APK)"
	cp "$(APK)" "$(DEBUG_APK)"
	@echo "APK ready: $(VERSIONED_APK)"

test:
	ANDROID_HOME="$(ANDROID_HOME)" $(GRADLE) :app:testStandardDebugUnitTest --console=plain

verify:
	ANDROID_HOME="$(ANDROID_HOME)" $(GRADLE) :app:testStandardDebugUnitTest :app:assembleStandardDebug --console=plain
	@test -f "$(APK)" || { echo "APK not found: $(APK)"; exit 1; }
	@mkdir -p "$(DOWNLOAD_DIR)"
	cp "$(APK)" "$(VERSIONED_APK)"
	cp "$(APK)" "$(DEBUG_APK)"
	@echo "APK ready: $(VERSIONED_APK)"

open:
	@test -f "$(VERSIONED_APK)" || { echo "Run 'make apk' first."; exit 1; }
	termux-open "$(VERSIONED_APK)"

clean:
	ANDROID_HOME="$(ANDROID_HOME)" $(GRADLE) clean --console=plain
