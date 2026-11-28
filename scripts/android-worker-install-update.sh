#!/usr/bin/env bash
# Safely update the already-installed Puzzles & Survival debug worker on Redmi/Android.
# First-time installation is intentionally not automated: OEM/Android may require
# an explicit on-device confirmation. This script only updates an existing package.
set -Eeuo pipefail

PACKAGE="com.psurvival.worker.debug"
SERVICE="com.psurvival.worker.debug/com.psurvival.worker.WorkerAccessibilityService"
ADB_BIN="${ADB:-adb}"
SERIAL="${ANDROID_SERIAL:-127.0.0.1:5555}"
APK="${1:-}"

fail() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
info() { printf '%s\n' "$*"; }

[[ -n "$APK" ]] || fail "Usage: $0 /path/to/psurvival-worker-debug.apk"
[[ -f "$APK" ]] || fail "APK file not found: $APK"
command -v "$ADB_BIN" >/dev/null 2>&1 || fail "adb is not installed or not on PATH"

adb_cmd() { "$ADB_BIN" -s "$SERIAL" "$@"; }

STATE="$(adb_cmd get-state 2>/dev/null || true)"
[[ "$STATE" == "device" ]] || fail "Device $SERIAL is not authorized/online (state: ${STATE:-missing})"

INSTALLED="$(adb_cmd shell pm path "$PACKAGE" 2>/dev/null | tr -d '\r' || true)"
[[ "$INSTALLED" == package:* ]] || fail "First install is not automated. Install this package once with the device's normal confirmation, then rerun for unattended updates."

info "Updating existing package $PACKAGE..."
INSTALL_OUTPUT="$(adb_cmd install -r "$APK" 2>&1)" || fail "adb install -r failed: $INSTALL_OUTPUT"
printf '%s\n' "$INSTALL_OUTPUT"
printf '%s\n' "$INSTALL_OUTPUT" | grep -q '^Success$' || fail "ADB did not report a successful update"

# Confirm the expected AccessibilityService is still declared by the installed APK.
DUMP="$(adb_cmd shell dumpsys package "$PACKAGE" 2>/dev/null | tr -d '\r')"
printf '%s\n' "$DUMP" | grep -Fq "$SERVICE" || fail "Expected AccessibilityService is not declared in the installed package"

CURRENT="$(adb_cmd shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r')"
[[ "$CURRENT" == "null" ]] && CURRENT=""
case ":$CURRENT:" in
  *":$SERVICE:"*)
    info "Accessibility service is already enabled; preserving all other enabled services."
    ;;
  *)
    UPDATED="$CURRENT"
    if [[ -n "$UPDATED" ]]; then UPDATED="$UPDATED:$SERVICE"; else UPDATED="$SERVICE"; fi
    info "Restoring only the project's previously authorized AccessibilityService..."
    adb_cmd shell settings put secure enabled_accessibility_services "$UPDATED" >/dev/null
    adb_cmd shell settings put secure accessibility_enabled 1 >/dev/null
    ;;
esac

AFTER="$(adb_cmd shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r')"
case ":$AFTER:" in
  *":$SERVICE:"*) ;;
  *) fail "Android did not retain the AccessibilityService setting; OEM security policy may require on-device confirmation" ;;
esac

# Verify that Android actually connected the service, not merely that the setting was written.
sleep 2
ACCESSIBILITY="$(adb_cmd shell dumpsys accessibility 2>/dev/null | tr -d '\r')"
printf '%s\n' "$ACCESSIBILITY" | grep -Fq "$SERVICE" || fail "Service is listed in Settings but not confirmed active by dumpsys accessibility"
info "SUCCESS: APK updated and the expected AccessibilityService is active."
