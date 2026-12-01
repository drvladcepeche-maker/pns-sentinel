# Android Direct Boot recovery — Puzzles & Survival Worker

## Objective

Reduce manual intervention after Android reboot and during normal screen-off operation. The host supervisor and Android app have separate responsibilities.

## Android state model

- **BOOT_LOCKED**: Android boot completed, but the primary user has not completed the first unlock. Credential-encrypted app data is unavailable.
- **USER_UNLOCKED**: credential-encrypted storage is available. The Worker may read its existing token/preferences and begin normal polling, provided Accessibility is enabled and bound.
- **SCREEN_OFF**: display is asleep after a user session has already been unlocked. This is not equivalent to BOOT_LOCKED; CE storage normally remains available.
- **DEGRADED**: ADB, service binding, process, network, or backend health checks fail. Do not claim or execute new game jobs.

## App behavior in this branch

The AccessibilityService is marked `android:directBootAware="true"`. Both event recording and Worker credential loading are gated by `UserManager.isUserUnlocked`. The app does not copy tokens or game credentials into Device Encrypted Storage.

This allows the service to avoid touching CE preferences during Direct Boot if Android binds it in that phase. It does not guarantee that the OEM firmware will bind the service before unlock, nor does it enable Accessibility if the user/system has disabled it.

## Host supervisor

The Debian host runs `psurvival-supervisor.service` as the unprivileged `debian` user. It polls the explicitly selected ADB server/serial and records transitions to:

- `/var/log/psurvival/supervisor.log`
- `/var/log/psurvival/current.state`

Current target: ADB port 5038, serial `b1c59069`, package `com.psurvival.worker.migrated`.

The service is read-only. It does not issue `force-stop`, modify secure settings, toggle Accessibility, enter a PIN, launch game jobs, or restart arbitrary Android processes.

## Required validation

1. Build and unit tests pass in GitHub Actions.
2. On Redmi 10C / Android 13, verify whether the service binds in BOOT_LOCKED when Accessibility is enabled.
3. Verify that no CE preferences or token are read before USER_UNLOCKED.
4. Verify transition to USER_UNLOCKED without opening MainActivity, and confirm the Worker can poll only after CE is available.
5. Verify SCREEN_OFF after one successful unlock, without a reboot.
6. Verify ADB disconnect/reconnect and Debian supervisor restart.
7. Verify that no jobs are claimed while Accessibility is unbound or the app is in BOOT_LOCKED/DEGRADED.

## Explicit constraints

- No automatic PIN entry, Keyguard bypass, credential extraction, or secure-settings writes.
- No migration of worker tokens into Device Encrypted Storage.
- No production APK or merge until CI and real-device validation pass.
- A user-mediated first unlock after a full reboot may remain an Android platform requirement. The design must not disguise that limitation as an automatic recovery feature.
