# Android APK installation runbook

Status: canonical procedure for installing/updating the PnS Worker on the Redmi 10C.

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

Record the following for each update: Git commit, Actions run and artifact ID, APK filename, package name, version name/code, local SHA-256, device SHA-256, `pm install` result, installed package/version verification, and whether Accessibility remains enabled/bound. Pairing codes must be generated only after installation and app readiness; the current PnS one-time code expires after five minutes.

## Current Redmi 10C attempt — 2026-12-03

- Target: Redmi 10C (`220333QNY`, device codename `rain`, Android 13 / SDK 33).
- Intended package: `com.psurvival.worker.migrated`; intended client version: `1.0.7-pns-orchestrator`, version code 8.
- CI artifact #799 (`15762036571`); APK SHA-256 `acf14508c6c3184de24b3aa52680e09a0deba525412e452b3149844ea6c018e3`.
- APK was transferred to Termux shared Downloads and its SHA-256 matched the CI artifact. The graphical installer was opened, but no verified installation result was received.
- On 2026-12-03 continuation, the currently paired Desktop Commander inventory exposed only Windows workstations and Debian; the Redmi 10C device endpoint was absent/removed. Debian ADB listed only an unrelated TV box as `offline`, not the Redmi 10C. Therefore the `/data/local/tmp` installation could not be executed or verified in this session. No installation success is claimed.
- Existing Supabase Worker registration remains active and must not be revoked until the new client enrolls and sends a successful heartbeat.
