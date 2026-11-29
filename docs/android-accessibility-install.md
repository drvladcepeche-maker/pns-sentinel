# Android worker installation, update recovery, and error handling

Target package: `com.psurvival.worker.migrated`  
Accessibility component: `com.psurvival.worker.migrated/com.psurvival.worker.WorkerAccessibilityService`

## Safe update command

```bash
bash scripts/android-worker-install-update.sh /path/to/psurvival-worker-migrated.apk
```

The updater requires an existing installation and an already-authorized ADB target. It requires `apkanalyzer` or Android `aapt` to verify the APK application ID and versionCode before installation. It records SHA-256 when `sha256sum` is available, checks version downgrade and available `/data` space, and runs only `adb install -r`. Before replacement it pulls the currently installed APK into `$HOME/psurvival-worker-backups` (override with `BACKUP_DIR`). It aborts if the installed package is split into multiple APKs or if the backup cannot be verified as a non-empty file.

Before installation it records whether this project's Accessibility service was enabled. After installation it verifies the installed versionCode and service declaration. If the service was enabled before the update but disappeared from Android's setting, the updater restores only that component while preserving every other entry, then verifies it is active. If the service was disabled before the update, it leaves it disabled and does not change the global Accessibility setting.

## Error matrix and recovery

| Failure | Likely cause | Safe response |
|---|---|---|
| ADB offline / unauthorized / no device | Wi-Fi/USB transport lost, ADB authorization revoked, wrong serial | Reconnect the existing authorized transport. If authorization was revoked, confirm it normally on-device. No install retry until target reports `device`. |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | APK signed with a different certificate | Stop. Rebuild with the original signing key and verify provenance. Never uninstall automatically; that would erase app data. |
| `INSTALL_FAILED_VERSION_DOWNGRADE` | APK versionCode is lower than installed | Build a higher versionCode. Do not add `-d` automatically. |
| `INSTALL_FAILED_INSUFFICIENT_STORAGE` / `INSTALL_FAILED_DEXOPT` | Insufficient internal storage or dex optimization failure | Inspect `df -k /data` and system logs; free space manually. Never clear app data or delete package-manager directories automatically. |
| `INSTALL_FAILED_MISSING_SPLIT` / invalid APK | Incomplete split APK set, damaged or malformed APK | Obtain the correct universal APK or complete split set. A separate reviewed workflow may use `adb install-multiple`; this single-APK script must not guess split membership. |
| `INSTALL_FAILED_OLDER_SDK`, `NO_MATCHING_ABIS`, CPU ABI error | Build targets a newer Android API or unsupported CPU architecture | Rebuild for the device's minSdk/ABI; do not force installation. |
| `INSTALL_FAILED_USER_RESTRICTED`, verifier failure/timeout, blocked | OEM policy, USB install restriction, package verifier, pending user action | Resolve through normal Android/OEM UI. Do not disable verifier, Play Protect, or security policy. |
| Provider / duplicate permission / shared-user conflict | Manifest identity collision with another installed package | Correct the manifest or package identity after review; do not remove unrelated packages. |
| ADB reports Success but post-check fails | Wrong artifact, service removed/renamed, package state not as expected, service crash | Stop and preserve app data. Inspect package dump, service declaration, accessibility dump and logcat. Restore a known-good signed APK only after confirming it matches the installed signing identity. |

## Retry policy

Only a clearly transient ADB transport failure receives one reconnect and one retry. PackageManager errors are not retried automatically because repeating them cannot repair a signing, version, manifest, storage, policy, or ABI problem. The updater never uses `adb uninstall`, `-d`, `-t`, `-g`, `pm clear`, broad permission grants, or package-manager directory cleanup.

A successful `adb install -r` is not by itself considered success: package version, service declaration, secure setting and active service are checked separately. If a post-install check fails, the preserved APK path is printed; after reviewing the cause, restore it with `adb install -r /path/to/backup.apk` (only if it has the same signing identity).

## Split APKs

Android platform-tools documents `install-multiple` for a complete set of APK splits. Do not pass only `base.apk` when configuration splits are required. Keep split installation as a separate explicit workflow that validates a common package name, version and signing identity across every APK.

## Current Redmi 10C baseline (2026-11-28)

- Model: `220333QNY`
- Android API: 33
- ADB target: `127.0.0.1:5555`
- Migrated package installed: `com.psurvival.worker.migrated`
- Accessibility component currently enabled and active
- ADB shell UID: `2000(shell)`
- Shizuku from Termux timed out; ADB remains the preferred transport

## Security boundary

First install, revoked ADB authorization, and OEM-blocked operations may require normal user confirmation. Never bypass Play Protect/package verification, silently grant unrelated access, remove the app to force an update, or delete user data. If an update fails, leave the previous installation intact and report the exact PackageManager error.
