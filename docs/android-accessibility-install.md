# Android worker installation and Accessibility Service recovery

This repository uses a dedicated debug package on the Redmi 10C:

- Package: `com.psurvival.worker.debug`
- Accessibility component: `com.psurvival.worker.debug/com.psurvival.worker.WorkerAccessibilityService`

## Supported deployment paths

### 1. Existing installation: unattended update over an already-authorized ADB connection

Use:

```bash
bash scripts/android-worker-install-update.sh /path/to/psurvival-worker-debug.apk
```

The script:

1. Requires an online, already-authorized ADB target (defaults to `127.0.0.1:5555`; override with `ANDROID_SERIAL`).
2. Refuses to perform a first-time installation. The first installation remains subject to Android/OEM confirmation.
3. Uses `adb install -r`, which updates the existing package and preserves its app data when the signing certificate matches.
4. Confirms that the expected AccessibilityService is declared in the installed package.
5. Reads the existing `enabled_accessibility_services` list and preserves every other entry.
6. If the project's exact service component is missing, appends only that component and sets `accessibility_enabled=1` using the already-authorized ADB shell.
7. Verifies both the secure setting and the active service reported by `dumpsys accessibility`.

The script does not disable Android security checks, modify Play Protect/verifier settings, grant unrelated permissions, or enable any other accessibility service. If the OEM refuses the secure-setting write or the service does not become active, the script stops and reports that device-side confirmation may be required.

### 2. Shizuku shell (fallback)

A Shizuku-authorized shell can perform the same narrowly scoped settings operation, provided the Shizuku server is running and the terminal app is authorized. The shell commands are:

```bash
settings get secure enabled_accessibility_services
settings put secure enabled_accessibility_services "<existing-list>:com.psurvival.worker.debug/com.psurvival.worker.WorkerAccessibilityService"
settings put secure accessibility_enabled 1
```

Never replace the entire list with only the worker component; merge it with the current value. The project script currently prefers the already-working ADB transport and does not depend on Shizuku.

### 3. Root

A root shell can write the same secure settings. Root is not required for this project and must not be introduced merely to automate updates.

### 4. Android Device Owner / MDM

Device Owner policy can restrict which accessibility services are permitted, but Android's `DevicePolicyManager.setSecureSetting()` does not provide a general mechanism to silently enable a third-party accessibility service. Do not provision the personal Redmi as a managed device solely for this task.

### 5. Normal Android Settings UI

For first installation, a new device, a revoked ADB authorization, or an OEM restriction that blocks shell writes, open the system Accessibility Settings page and enable the service through the normal user-controlled flow. This is the supported fallback, not a failure to automate an already authorized update.

## Current Redmi 10C baseline (2026-11-28)

- Model: `220333QNY`
- Android API: 33
- ADB target: `127.0.0.1:5555`
- Debug package installed: `com.psurvival.worker.debug`
- Accessibility component listed in secure settings: yes
- Global accessibility enabled: yes
- ADB shell UID: `2000(shell)`
- Shizuku from Termux: connection timed out during this check; not currently the preferred transport

The installer was syntax/flow tested with a mocked ADB executable on the connected Termux environment. A real APK update and a forced service-recovery path have not yet been run by this script.

## Security boundary

An AccessibilityService can inspect UI content and perform gestures. Enable only this exact project component, preserve other enabled services, and never treat ADB/Shizuku shell access as permission to enable unrelated services. Do not automate first-time user confirmation or disable platform security controls.
