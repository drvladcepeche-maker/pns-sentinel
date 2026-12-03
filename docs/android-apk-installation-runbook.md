# Android APK installation runbook

Status: canonical procedure for every PnS Worker APK update on the Redmi 10C.

## Canonical method: Termux temp folder + local ADB shell

Use the Termux host on the Redmi 10C. Stage the exact APK in the private Termux temporary workspace:

`$HOME/tmp/pns-update`

The previously successful installation (2026-11-29) used the local Android ADB daemon at `127.0.0.1:5555`. The ADB shell identity must be `uid=2000(shell)`. Install in place with `adb install -r`; this preserves the app's private data and Android Keystore token.

Do not substitute the public Downloads folder, `termux-open`, the graphical package installer, direct `pm install` from the Termux app UID, or `/data/local/tmp` staging. Those are not the proven procedure used for this device.

## Repeatable commands (run in Termux on Redmi 10C)

Set `APK_SOURCE` to the APK extracted from the intended GitHub Actions artifact. If the artifact is a ZIP, extract its APK into the temp folder first.

```sh
set -eu
STAGE="$HOME/tmp/pns-update"
PKG="com.psurvival.worker.migrated"
SERIAL="127.0.0.1:5555"
mkdir -p "$STAGE"

# Copy the exact CI artifact APK into the persistent staging workspace.
cp "$APK_SOURCE" "$STAGE/worker.apk"
test -s "$STAGE/worker.apk"
sha256sum "$STAGE/worker.apk"
aapt dump badging "$STAGE/worker.apk" | head -2

# Confirm that this is the Redmi 10C's authorized local ADB shell.
adb connect "$SERIAL"
adb -s "$SERIAL" get-state | grep -qx device
adb -s "$SERIAL" shell id
# Expected identity includes: uid=2000(shell)

# Never downgrade: compare target and installed versionCode first.
adb -s "$SERIAL" shell dumpsys package "$PKG" | grep -E 'versionName=|versionCode='
# If target versionCode is not greater than installed versionCode, STOP.

# Install/update in place; do not uninstall or clear application data.
adb -s "$SERIAL" install -r "$STAGE/worker.apk"

# Verify installed package/version and Accessibility binding.
adb -s "$SERIAL" shell dumpsys package "$PKG" | grep -E 'versionName=|versionCode=|firstInstallTime=|lastUpdateTime='
adb -s "$SERIAL" shell pm path "$PKG"
adb -s "$SERIAL" shell dumpsys accessibility | grep -A3 -B2 'com.psurvival.worker.migrated/com.psurvival.worker.WorkerAccessibilityService'
```

Expected install result: `Success`. Preserve the command output and record the Git commit, Actions run/artifact ID, APK filename, package, version name/code, SHA-256, install result, installed version, and Accessibility binding.

After successful verification, the temporary staging copy may be removed with:

```sh
rm -rf "$HOME/tmp/pns-update"
```

Do not remove the folder while an installation is pending or unverified.

## Hard stops

- If `adb connect 127.0.0.1:5555` returns `Connection refused`, stop. Restore the already-authorized Shizuku/ADB service, then repeat the same procedure. Do not try to install through the Termux app UID; Android/MIUI denies that permission.
- If `rish -c id` times out, Shizuku is not ready. Do not claim ADB shell access.
- If `adb devices -l` does not show the Redmi 10C as `device`, do not target another attached device.
- If the target APK's versionCode is less than or equal to the installed versionCode, stop and build a forward version. Never use `adb install -d`.
- A signature mismatch or `INSTALL_FAILED_USER_RESTRICTED` is a hard stop. Diagnose the signing/authorization issue; do not uninstall, clear data, change package identity, or bypass Android restrictions.
- Generate a one-time pairing code only after the correct APK is installed and the app is ready. The current code expires after five minutes. Keep the existing Worker registration until the replacement has enrolled and sent a verified heartbeat.

## Current Redmi 10C state — 2026-12-03

- Device: Redmi 10C, model `220333QNY`, codename `rain`, Android 13 / SDK 33.
- Installed package: `com.psurvival.worker.migrated`, version `1.0.9-pns-daily-quests-repeat-safe`, versionCode `10`.
- Prepared artifact #799 / artifact ID `15762036571`: version `1.0.7-pns-orchestrator`, versionCode `8`, APK SHA-256 `acf14508c6c3184de24b3aa52680e09a0deba525412e452b3149844ea6c018e3`.
- The APK is staged at `$HOME/tmp/pns-update/psurvival-worker-1.0.7.apk`; its SHA-256 matches the CI artifact. It was **not installed** because it is a downgrade (8 below 10).
- Current ADB loopback endpoint `127.0.0.1:5555` returns `Connection refused`; Shizuku `rish -c id` times out. Direct `pm install` from Termux app UID fails with Android/MIUI permission denial. No installation success is claimed.
- Supabase still has the enabled Worker `pns_android_92b64266-fe38-42d6-9ced-09cb9d923214`, protocol `pns-worker-v0.1`, with `bounded_claims_only=true`. Preserve it. Do not create a duplicate registration or revoke this Worker until the installed client's compatibility with the deployed API is checked and a replacement heartbeat is verified.
- The next APK must be built from the newer Android worker line while incorporating the current Orchestrator API contract, and must have a versionCode greater than 10. Do not install the older version 8 artifact.

## Debian USB ADB transport

The paired Debian Desktop Commander host exposes its shared ADB server on port `5038`. Use `adb -P 5038 devices -l` to identify the physical Redmi 10C (`b1c59069`, model `220333QNY`). Do not use the default port 5037 to infer disconnection and do not kill the shared ADB server. This USB transport is distinct from the on-device Termux local endpoint `127.0.0.1:5555` described above. If the Termux endpoint is unavailable, diagnose/recover it rather than silently substituting a different installation method.
