#!/usr/bin/env bash
# Safely update the already-installed parallel Puzzles & Survival worker on Android.
# Never uninstall, downgrade, bypass verification, or grant unrelated permissions.
set -Eeuo pipefail

PACKAGE="com.psurvival.worker.migrated"
SERVICE="com.psurvival.worker.migrated/com.psurvival.worker.WorkerAccessibilityService"
ADB_BIN="${ADB:-adb}"
SERIAL="${ANDROID_SERIAL:-127.0.0.1:5555}"
APK="${1:-}"
MIN_FREE_KB="${MIN_FREE_KB:-32768}"
RETRY_TRANSPORT="${RETRY_TRANSPORT:-1}"

fail() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
info() { printf '%s\n' "$*"; }
warn() { printf 'WARNING: %s\n' "$*" >&2; }

[[ -n "$APK" ]] || fail "Usage: $0 /path/to/psurvival-worker-migrated.apk"
[[ -f "$APK" && -r "$APK" ]] || fail "APK file is missing or unreadable: $APK"
command -v "$ADB_BIN" >/dev/null 2>&1 || fail "adb is not installed or not on PATH"
[[ "$MIN_FREE_KB" =~ ^[0-9]+$ ]] || fail "MIN_FREE_KB must be an integer"

adb_cmd() { "$ADB_BIN" -s "$SERIAL" "$@"; }

classify_install_error() {
  local output="$1"
  case "$output" in
    *INSTALL_FAILED_UPDATE_INCOMPATIBLE*|*signatures\ do\ not\ match*) printf 'Signing-certificate mismatch. Keep the installed app/data; rebuild APK with the original signing key. Never auto-uninstall. Details: %s' "$output" ;;
    *INSTALL_FAILED_VERSION_DOWNGRADE*) printf 'Version downgrade rejected. Increase versionCode; automatic -d is disabled. Details: %s' "$output" ;;
    *INSTALL_FAILED_INSUFFICIENT_STORAGE*|*INSTALL_FAILED_DEXOPT*) printf 'Storage/DEX optimization failure. Check df -k /data and logs; updater will not delete data. Details: %s' "$output" ;;
    *INSTALL_FAILED_MISSING_SPLIT*|*INSTALL_FAILED_INVALID_APK*) printf 'Invalid or incomplete APK/split set. Obtain the complete universal APK or all splits and use a reviewed install-multiple workflow. Details: %s' "$output" ;;
    *INSTALL_FAILED_OLDER_SDK*|*INSTALL_FAILED_NEWER_SDK*|*INSTALL_FAILED_NO_MATCHING_ABIS*|*INSTALL_FAILED_CPU_ABI_INCOMPATIBLE*) printf 'APK is incompatible with Android SDK/CPU ABI. Build for this device. Details: %s' "$output" ;;
    *INSTALL_FAILED_USER_RESTRICTED*|*INSTALL_FAILED_VERIFICATION_FAILURE*|*INSTALL_FAILED_VERIFICATION_TIMEOUT*|*INSTALL_FAILED_ABORTED*|*INSTALL_FAILED_BLOCKED*) printf 'Android/OEM policy or package verifier blocked installation. Resolve through normal device controls; no security bypass is attempted. Details: %s' "$output" ;;
    *INSTALL_FAILED_CONFLICTING_PROVIDER*|*INSTALL_FAILED_DUPLICATE_PERMISSION*|*INSTALL_FAILED_SHARED_USER_INCOMPATIBLE*) printf 'Manifest/permission identity conflict. Correct package manifest; do not remove another app automatically. Details: %s' "$output" ;;
    *) printf 'ADB/PackageManager update failed. Preserve installed app and inspect exact output/logcat before retrying. Details: %s' "$output" ;;
  esac
}


# Require a manifest parser so a wrong APK cannot be installed under this workflow.
APK_ID=""
APK_VERSION=""
if command -v apkanalyzer >/dev/null 2>&1; then
  APK_ID="$(apkanalyzer manifest application-id "$APK" 2>/dev/null || true)"
  APK_VERSION="$(apkanalyzer manifest version-code "$APK" 2>/dev/null || true)"
elif command -v aapt >/dev/null 2>&1; then
  BADGING="$(aapt dump badging "$APK" 2>/dev/null || true)"
  APK_ID="$(printf '%s\n' "$BADGING" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -n 1)"
  APK_VERSION="$(printf '%s\n' "$BADGING" | sed -n "s/^package:.*versionCode='\([0-9]*\)'.*/\1/p" | head -n 1)"
else
  fail "No apkanalyzer/aapt found. Install Android build-tools; refusing an unverified APK."
fi
[[ "$APK_ID" == "$PACKAGE" ]] || fail "APK package mismatch (expected $PACKAGE, found ${APK_ID:-unreadable})"
[[ "$APK_VERSION" =~ ^[0-9]+$ ]] || fail "Cannot read APK versionCode; refusing update"

if command -v sha256sum >/dev/null 2>&1; then
  APK_SHA256="$(sha256sum "$APK" | awk '{print $1}')"
  info "APK SHA-256: $APK_SHA256"
else
  warn "sha256sum unavailable; APK integrity hash not recorded."
fi

STATE="$(adb_cmd get-state 2>/dev/null || true)"
[[ "$STATE" == "device" ]] || fail "Device $SERIAL is not authorized/online (state: ${STATE:-missing}). Check USB/Wi-Fi ADB and authorization; no device settings were changed."

MODEL="$(adb_cmd shell getprop ro.product.model 2>/dev/null | tr -d '\r' || true)"
API="$(adb_cmd shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r' || true)"
info "Target: ${MODEL:-unknown}, Android API ${API:-unknown}, serial $SERIAL"

INSTALLED_PATHS="$(adb_cmd shell pm path "$PACKAGE" 2>/dev/null | tr -d '\r' || true)"
[[ "$INSTALLED_PATHS" == package:* ]] || fail "Package is not installed. First install remains a normal user-confirmed operation."
PATH_COUNT="$(printf '%s\n' "$INSTALLED_PATHS" | grep -c '^package:' || true)"
[[ "$PATH_COUNT" == "1" ]] || fail "Installed package has multiple APK splits. Use a separately reviewed split-aware backup/update workflow; refusing a partial backup."
INSTALLED_APK_PATH="$(printf '%s\n' "$INSTALLED_PATHS" | sed -n 's/^package://p' | head -n 1)"

BEFORE_DUMP="$(adb_cmd shell dumpsys package "$PACKAGE" 2>/dev/null | tr -d '\r' || true)"
BEFORE_VERSION="$(printf '%s\n' "$BEFORE_DUMP" | sed -n 's/.*versionCode=\([0-9][0-9]*\).*/\1/p' | head -n 1)"
if [[ "$BEFORE_VERSION" =~ ^[0-9]+$ ]] && (( APK_VERSION < BEFORE_VERSION )); then
  fail "Version downgrade blocked (installed=$BEFORE_VERSION, APK=$APK_VERSION). Build a higher versionCode; automatic -d downgrade is intentionally disabled."
fi
info "Version preflight: installed=${BEFORE_VERSION:-unknown}, APK=$APK_VERSION"

# Preserve the currently installed APK before attempting replacement.
BACKUP_DIR="${BACKUP_DIR:-$HOME/psurvival-worker-backups}"
mkdir -p "$BACKUP_DIR" || fail "Cannot create APK backup directory: $BACKUP_DIR"
BACKUP_APK="$BACKUP_DIR/${PACKAGE}-${BEFORE_VERSION:-unknown}-$(date +%Y%m%d-%H%M%S)-${BASHPID}.apk"
[[ ! -e "$BACKUP_APK" ]] || fail "Backup path already exists; refusing to overwrite: $BACKUP_APK"
adb_cmd pull "$INSTALLED_APK_PATH" "$BACKUP_APK" >/dev/null || fail "Could not preserve the currently installed APK; update aborted."
[[ -s "$BACKUP_APK" ]] || fail "Backup APK is empty; update aborted."
if command -v sha256sum >/dev/null 2>&1; then
  BACKUP_SHA256="$(sha256sum "$BACKUP_APK" | awk '{print $1}')"
  info "Rollback APK preserved: $BACKUP_APK (SHA-256: $BACKUP_SHA256)"
else
  info "Rollback APK preserved: $BACKUP_APK"
fi

# Preflight free /data space. Do not delete user data to make room.
DF="$(adb_cmd shell df -k /data 2>/dev/null | tr -d '\r' | tail -n 1 || true)"
AVAILABLE_KB="$(printf '%s\n' "$DF" | awk '{print $4}')"
APK_BYTES="$(wc -c < "$APK" | tr -d ' ')"
REQUIRED_KB=$(( (APK_BYTES * 3 + 1023) / 1024 + MIN_FREE_KB ))
if [[ "$AVAILABLE_KB" =~ ^[0-9]+$ ]]; then
  info "Storage preflight: available=${AVAILABLE_KB}KB, conservative required=${REQUIRED_KB}KB"
  (( AVAILABLE_KB >= REQUIRED_KB )) || fail "Insufficient /data headroom. Free space manually; the updater will not delete files or app data."
else
  warn "Could not parse /data free space; PackageManager will make the final decision."
fi

# Record the service state before installation. An updater must not enable a service
# that the owner had intentionally disabled.
ACCESSIBILITY_BEFORE="$(adb_cmd shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r' || true)"
GLOBAL_ACCESSIBILITY_BEFORE="$(adb_cmd shell settings get secure accessibility_enabled 2>/dev/null | tr -d '\r' || true)"
SERVICE_WAS_ENABLED=0
case ":$ACCESSIBILITY_BEFORE:" in
  *":$SERVICE:"*)
    [[ "$GLOBAL_ACCESSIBILITY_BEFORE" == "1" ]] && SERVICE_WAS_ENABLED=1
    ;;
esac

info "Updating existing package $PACKAGE..."
INSTALL_OUTPUT=""
if INSTALL_OUTPUT="$(adb_cmd install -r "$APK" 2>&1)"; then
  :
elif [[ "$RETRY_TRANSPORT" == "1" ]] && printf '%s' "$INSTALL_OUTPUT" | grep -Eiq 'device offline|device not found|connection reset|closed|transport error|no devices/emulators'; then
  warn "Transient ADB transport failure; attempting one reconnect and one retry."
  adb_cmd reconnect >/dev/null 2>&1 || true
  sleep 2
  STATE="$(adb_cmd get-state 2>/dev/null || true)"
  [[ "$STATE" == "device" ]] || fail "ADB did not recover. Original install output: $INSTALL_OUTPUT"
  INSTALL_OUTPUT="$(adb_cmd install -r "$APK" 2>&1)" || fail "Update failed after one transport retry: $(classify_install_error "$INSTALL_OUTPUT")"
else
  fail "$(classify_install_error "$INSTALL_OUTPUT")"
fi
printf '%s\n' "$INSTALL_OUTPUT"
printf '%s\n' "$INSTALL_OUTPUT" | grep -q '^Success$' || fail "ADB did not report a successful update"

# Confirm exact package/version and service declaration after PackageManager commit.
AFTER_DUMP="$(adb_cmd shell dumpsys package "$PACKAGE" 2>/dev/null | tr -d '\r' || true)"
AFTER_VERSION="$(printf '%s\n' "$AFTER_DUMP" | sed -n 's/.*versionCode=\([0-9][0-9]*\).*/\1/p' | head -n 1)"
[[ "$AFTER_VERSION" == "$APK_VERSION" ]] || fail "Installed version verification failed (expected=$APK_VERSION, found=${AFTER_VERSION:-unknown}). Package may have updated; rollback APK is at $BACKUP_APK. Inspect before retrying or restore with adb install -r "$BACKUP_APK"."
printf '%s\n' "$AFTER_DUMP" | grep -Fq "$SERVICE" || fail "Updated APK does not declare expected AccessibilityService. Do not uninstall; rollback APK is at $BACKUP_APK. Restore with adb install -r "$BACKUP_APK" if the backup matches the installed signing identity."

CURRENT="$(adb_cmd shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r' || true)"
[[ "$CURRENT" == "null" ]] && CURRENT=""
if [[ "$SERVICE_WAS_ENABLED" == "1" ]]; then
  case ":$CURRENT:" in
    *":$SERVICE:"*) info "Previously enabled Accessibility service remains in the setting; preserving all other entries." ;;
    *)
      UPDATED="$CURRENT"
      [[ -z "$UPDATED" ]] && UPDATED="$SERVICE" || UPDATED="$UPDATED:$SERVICE"
      info "Restoring only the project AccessibilityService that was enabled before the update..."
      adb_cmd shell settings put secure enabled_accessibility_services "$UPDATED" >/dev/null || fail "Android refused to restore the previously enabled service setting."
      ;;
  esac
  AFTER_SETTING="$(adb_cmd shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r' || true)"
  case ":$AFTER_SETTING:" in *":$SERVICE:"*) ;; *) fail "Android did not retain the previously enabled service setting; do not retry blindly." ;; esac
  sleep 3
  ACCESSIBILITY="$(adb_cmd shell dumpsys accessibility 2>/dev/null | tr -d '\r' || true)"
  printf '%s\n' "$ACCESSIBILITY" | grep -Fq "$SERVICE" || fail "Previously enabled service is not active after update. Inspect Accessibility Settings and service crash logs."
  info "SUCCESS: package $PACKAGE versionCode=$APK_VERSION installed; previously enabled AccessibilityService is active."
else
  info "Accessibility service was disabled before the update; leaving it disabled."
  info "SUCCESS: package $PACKAGE versionCode=$APK_VERSION installed; no Accessibility setting was enabled or changed."
fi

