# Android escrow-token boot unlock (Redmi 10C / Android 13)

## Objective

Avoid a manual PIN challenge after reboot while preserving the existing screen-lock PIN, using Android's supported Device Owner / DevicePolicyManager escrow-token APIs. This is a candidate design, not yet validated on Xiaomi firmware.

## Verified platform contracts

- `setResetPasswordToken(admin, token)` provisions a reset token. If a lockscreen credential exists, the token is not active until the user completes Android's credential-confirmation flow. An inactive token is memory-only and is lost at reboot.
- `isResetPasswordTokenActive(admin)` is the required readiness check.
- `resetPasswordWithToken(admin, password, token, flags)` can change the lockscreen password before the user/device is unlocked or decrypted.
- `RESET_PASSWORD_DO_NOT_ASK_CREDENTIALS_ON_BOOT` is Device-Owner-only. Android documents that it suppresses the credential prompt at boot and cannot be reverted without factory reset.
- Android Direct Boot keeps CE storage unavailable until unlock unless a supported escrow mechanism unlocks it. DE storage is available during Direct Boot.

Sources:
- https://developer.android.com/reference/android/app/admin/DevicePolicyManager#setResetPasswordToken(android.content.ComponentName,byte[])
- https://developer.android.com/reference/android/app/admin/DevicePolicyManager#resetPasswordWithToken(android.content.ComponentName,java.lang.String,byte[],int)
- https://developer.android.com/reference/android/app/admin/DevicePolicyManager#RESET_PASSWORD_DO_NOT_ASK_CREDENTIALS_ON_BOOT
- https://developer.android.com/privacy-and-security/direct-boot
- https://developer.android.com/work/dpc/security
- https://developer.android.com/work/guide

## Proposed DPC flow

1. Install a dedicated DPC package alongside the existing worker. Do not replace the worker package or signing identity.
2. Provision the DPC as Device Owner. The documented ADB test path is `adb shell dpm set-device-owner <package>/<DeviceAdminReceiver>`; provisioning preconditions must be checked first (no secondary users/work profile/accounts as required by the chosen provisioning flow).
3. Generate a cryptographically random escrow token (at least 32 bytes). Store it only encrypted at rest using Android Keystore AES-GCM; never log it or send it to the host.
4. Call `setResetPasswordToken`, launch `KeyguardManager.createConfirmDeviceCredentialIntent`, and require the owner to complete the normal Android credential confirmation once.
5. Verify `isResetPasswordTokenActive == true`. Persist readiness state only after this check.
6. In a separately confirmed action, call `resetPasswordWithToken` with the user's existing PIN entered transiently (not stored) and flag `RESET_PASSWORD_DO_NOT_ASK_CREDENTIALS_ON_BOOT`. This is intended to preserve the PIN while suppressing the boot-time challenge. The actual behavior must be validated on the Redmi 10C before relying on it.
7. Reboot only during an explicitly approved device test. Verify `sys.boot_completed`, `UserManager.isUserUnlocked`, CE-backed app access, Accessibility binding and worker health. Repeat after a normal screen-off lock.
8. Keep the Debian supervisor read-only until this test passes. Never send PINs through shell command lines, ADB logs, GitHub Actions, Telegram or application logs.

## Important limitations / risk gates

- Device Owner is not currently configured on the Redmi 10C (`dpm list-owners` returned `no owners`).
- Device Owner provisioning can require a clean device / factory reset depending on current device state and provisioning path. Do not attempt it on the production phone until data backup and explicit approval are complete.
- The boot flag is effectively irreversible without factory reset. The user must explicitly approve this trade-off.
- This is not a PIN injection mechanism. It is an Android policy/escrow mechanism that may permit boot without the normal credential prompt while preserving the credential.
- Xiaomi/MIUI/HyperOS behavior and whether CE storage is unlocked as expected must be empirically tested. Do not claim success based only on API return values.
- If the DPC cannot be provisioned without wiping data, pause before any destructive operation.
- Do not use Accessibility, UI automation, root exploits, hidden APIs or ADB input commands to type the PIN into Keyguard.

## Acceptance criteria

- DPC is Device Owner and reports the active escrow token.
- Existing PIN remains usable for a manual lock/unlock test before enabling the boot flag.
- The boot policy call returns true and policy state is observable.
- After reboot, no PIN prompt blocks boot and `UserManager.isUserUnlocked()` is true.
- CE-protected preferences/database are readable by the worker after boot.
- Accessibility service is actually bound and worker process is healthy without manual toggles.
- Normal screen-off lock/unlock behavior remains acceptable.
- Reboot tests pass at least three consecutive times, including one cold boot.
- No credential/token appears in logs, shell history, CI artifacts or repository content.

## Current status

Research and design only. A dedicated branch was created from `feature/android-direct-boot-recovery`. No DPC APK has been installed, no device policy has been changed, no PIN has been entered into an app, and no factory reset has been performed.
