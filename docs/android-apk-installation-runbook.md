# Android APK installation runbook

## Current verified installation — 2026-12-04

- Device: Redmi 10C (`b1c59069`).
- Package: `com.psurvival.worker.migrated` (package ID intentionally unchanged for in-place upgrades).
- Installed version: `1.0.13-pns-sentinel`, `versionCode=14`.
- APK staging path on Android: `/data/local/tmp/pns-worker-install/`.
- Installation used `adb install -r`; app data was retained.
- AccessibilityService is enabled and bound; `Crashed services` is empty.
- Server heartbeat reports the same app version on the existing Worker ID.
- A read-only `observe_screen` smoke task succeeded with 3 steps and 0 daily claims.


Status: canonical procedure for installing/updating the PNS Sentinel Worker on the Redmi 10C.

## Required method: stage through Android temporary directory

Do not use the public Downloads folder or open the APK through the graphical package installer when an authorized ADB connection is available. Stage the exact CI APK under `/data/local/tmp/pns-worker-install/`, install it through Android Package Manager as the ADB shell user, verify the installed package/version, then remove the temporary staging directory.

The ADB connection must be explicitly authorized on the phone. Never attempt to bypass Android's authorization prompt, signature checks, or package-manager restrictions. If the phone is not listed as `device` by `adb devices -l`, stop; do not substitute another device or assume an offline device is the Redmi 10C.

## Repeatable commands (Linux / Debian)

Set `APK` to the exact APK extracted from the intended GitHub Actions artifact and `SERIAL` to the Redmi 10C serial returned by `adb devices -l`:

```sh
APK="/absolute/path/to/psurvival-worker.apk"
SERIAL="<authorized-redmi-10c-adb-serial>"
PKG="com.psurvival.worker.migrated"
STAGE="/data/local/tmp/pns-worker-install"

# Preconditions: exact artifact exists and the target is the authorized Redmi 10C.
test -s "$APK"
adb -s "$SERIAL" get-state | grep -qx device

# Stage the APK in Android's temporary install area and verify bytes.
adb -s "$SERIAL" shell mkdir -p "$STAGE"
adb -s "$SERIAL" push "$APK" "$STAGE/worker.apk"
LOCAL_SHA="$(sha256sum "$APK" | awk '{print $1}')"
DEVICE_SHA="$(adb -s "$SERIAL" shell sha256sum "$STAGE/worker.apk" | awk '{print $1}')"
test "$LOCAL_SHA" = "$DEVICE_SHA"

# Install/update in place. Existing application data is retained.
adb -s "$SERIAL" shell pm install -r "$STAGE/worker.apk"

# Verify the installed package and version before declaring success.
adb -s "$SERIAL" shell dumpsys package "$PKG" | grep -E 'versionName=|versionCode=|firstInstallTime=|lastUpdateTime='
adb -s "$SERIAL" shell pm path "$PKG"

# Remove only the temporary staging copy after verification.
adb -s "$SERIAL" shell rm -rf "$STAGE"
```

`pm install -r` is an in-place update: do not use `-d`, `-t`, `-g`, uninstall, or clear-data options unless a separately approved migration explicitly requires them. A signature mismatch or `INSTALL_FAILED_USER_RESTRICTED` is a hard stop; diagnose it rather than changing package identity or deleting app data.

## Acceptance record

Record the following for each update: Git commit, Actions run and artifact ID, APK filename, package name, version name/code, local SHA-256, device SHA-256, `pm install` result, installed package/version verification, and whether Accessibility remains enabled/bound. Pairing codes must be generated only after installation and app readiness; the current PNS Sentinel one-time code expires after five minutes.


## Debian Desktop Commander ADB server

On the Debian host paired through Desktop Commander, the active ADB server may be exposed on port **5038**, not the CLI default 5037. Always inspect the already-running servers before using ADB:

```sh
ps -ef | grep '[a]db'
adb -P 5038 devices -l
```

For this host, use `ADB="adb -P 5038"` in the installation commands below, then invoke `$ADB -s "$SERIAL" ...`. Do not run `adb kill-server` against the shared Desktop Commander ADB server and do not assume an empty `adb devices` on port 5037 means USB is disconnected. Confirm the serial, model and state on port 5038 before staging anything.

## Verified USB reconnection — 2026-12-03

- Debian USB sysfs identified Xiaomi Redmi 10C, vendor/product `2717:ff08`, serial `b1c59069`.
- The correct shared ADB server was port `5038`; `adb -P 5038 devices -l` reported serial `b1c59069` as `device`, model `220333QNY`, product `rain_ru`.
- Installed package `com.psurvival.worker.migrated` is already version `1.0.9-pns-daily-quests-repeat-safe`, versionCode 10.
- The previously staged target APK `1.0.7-pns-orchestrator`, versionCode 8, is older. It was **not** installed; no downgrade flags were used and no app data was changed. Obtain/build a forward-version APK that includes the orchestrator migration before performing the temp-stage update.

