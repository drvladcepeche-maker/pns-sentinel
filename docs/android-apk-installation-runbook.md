# Android APK installation runbook

Status: canonical procedure for every PnS Worker APK update on the Redmi 10C.

## Canonical method: Debian USB ADB + Android temp folder

Use the paired Debian host and its shared ADB server. The shared ADB server listens on port 5038; the Redmi 10C USB serial is b1c59069. The Android device shell must report uid=2000(shell).

Stage the signed APK on the phone at:

`/data/local/tmp/pns-worker-install/app-release.apk`

Then install it in place through the Android Package Manager. This preserves the existing app data, preferences and Android Keystore token.

## Repeatable commands (run on Debian)

Set APK to the exact APK extracted from the intended GitHub Actions signed-release artifact.

```sh
set -eu
APK="/absolute/path/to/app-release.apk"
ADB=(adb -P 5038 -s b1c59069)
PKG="com.psurvival.worker.migrated"
REMOTE_DIR="/data/local/tmp/pns-worker-install"
REMOTE_APK="$REMOTE_DIR/app-release.apk"

# Verify the target device. Never use the unrelated TV box.
adb -P 5038 devices -l
"${ADB[@]}" shell id
"${ADB[@]}" shell 'getprop ro.product.model; getprop ro.build.version.release; getprop ro.product.device'
# Expected: uid=2000(shell), model 220333QNY, Android 13, device rain.

# Check the currently installed version before staging.
"${ADB[@]}" shell dumpsys package "$PKG" | grep -E 'versionName=|versionCode='
# If target versionCode is not greater than installed versionCode, STOP.

# Stage in Android temp and verify the transferred bytes.
"${ADB[@]}" shell "mkdir -p $REMOTE_DIR"
"${ADB[@]}" push "$APK" "$REMOTE_APK"
sha256sum "$APK"
"${ADB[@]}" shell "sha256sum $REMOTE_APK"

# Install in place as Android shell. Keep app data and Keystore token.
"${ADB[@]}" shell "pm install -r $REMOTE_APK"

# Verify installed package/version and Accessibility binding.
"${ADB[@]}" shell dumpsys package "$PKG" | grep -E 'versionName=|versionCode=|firstInstallTime=|lastUpdateTime='
"${ADB[@]}" shell pm path "$PKG"
"${ADB[@]}" shell dumpsys accessibility | grep -A3 -B2 'com.psurvival.worker.migrated/com.psurvival.worker.WorkerAccessibilityService'

# Clean only after successful install and verification.
"${ADB[@]}" shell "rm -rf $REMOTE_DIR"
```

Expected install result: `Success`. Preserve the command output and record the Git commit, Actions run/artifact ID, APK filename, package, version name/code, SHA-256, install result, installed version, and Accessibility binding.

## Hard stops

- Use only ADB server port 5038 and USB serial b1c59069 for this Debian-hosted session. The default ADB server port 5037 is a separate server; it can show no devices. Do not target the unrelated TV box at 192.168.1.231:5555.
- If b1c59069 is not listed as `device`, stop. Do not install to an offline or unauthorized device.
- If the ADB shell identity is not uid=2000(shell), stop.
- If the target APK's versionCode is less than or equal to the installed versionCode, stop and build a forward version. Never use `adb install -d`.
- A signature mismatch or `INSTALL_FAILED_USER_RESTRICTED` is a hard stop. Diagnose the signing/authorization issue; do not uninstall, clear data, change package identity, or bypass Android restrictions.
- Do not use direct `pm install` from the Termux app UID, `termux-open`, or the graphical package installer.
- Generate a one-time pairing code only if the existing encrypted Worker token cannot be recovered. The current code expires after five minutes. Keep the existing Worker registration until the updated client has sent a verified heartbeat.

## Historical fallback

On 2026-11-29, the same device was also updated from Termux by staging under `$HOME/tmp/pns-update` and using local ADB serial `127.0.0.1:5555` with `adb install -r`. That fallback is not active now: the loopback endpoint currently returns Connection refused. Prefer the Debian USB path above while it is available.

## Current Redmi 10C state — 2026-12-03

- Device: Redmi 10C, model `220333QNY`, codename `rain`, Android 13 / SDK 33.
- Debian ADB: shared server port `5038`; USB serial `b1c59069` is currently `device`. Shell identity verified as `uid=2000(shell)`.
- Installed package: `com.psurvival.worker.migrated`, version `1.0.9-pns-daily-quests-repeat-safe`, versionCode `10`.
- Superseded artifact #799 / artifact ID `15762036571`: version `1.0.7-pns-orchestrator`, versionCode `8`, APK SHA-256 `acf14508c6c3184de24b3aa52680e09a0deba525412e452b3149844ea6c018e3`. It is staged in Termux `$HOME/tmp/pns-update`, matches the CI artifact, and was **not installed** because it is a downgrade.
- Supabase has the enabled Worker `pns_android_92b64266-fe38-42d6-9ced-09cb9d923214`, protocol `pns-worker-v0.1`, with `bounded_claims_only=true`. Preserve it. The new client should reuse its existing encrypted token; do not create a duplicate registration.
- Forward build target: `1.0.10-pns-orchestrator-api-v4`, versionCode `11`, branch `feat/pns-worker-api-v3-client-0.1`. It retains the daily-quest worker sources and adds the required API key header and current Worker API contract. Build and signed-artifact verification are pending CI.
