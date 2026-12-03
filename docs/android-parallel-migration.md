# Parallel Android package migration

## Purpose

The legacy installation `com.psurvival.worker.debug` is signed with a certificate that is not available in the connected build environments. Android therefore will not accept an APK signed with a different key as an in-place update.

This branch changes the application ID to `com.psurvival.worker.migrated`. The new package can be installed alongside the legacy package. It must not replace or uninstall the legacy app during preparation.

## Signing key

The candidate signing key is the existing Windows debug keystore on the Pasha workstation:

`%USERPROFILE%\.android\debug.keystore`

Its certificate fingerprint was checked against the installed legacy app and does not match. It is therefore suitable only for the new package. Android's default Gradle debug signing uses this keystore when building on that workstation. Do not build the distributable APK on a hosted CI runner: its debug key is ephemeral and will not match future local builds.

Never copy the keystore into this repository, commit it, upload it as an artifact, or print its password/private key. Preserve a protected backup of the keystore outside the repository before relying on it for future releases.

## State migration

The Android client stores its configuration and recorded scenario in the private SharedPreferences file named `worker`. The values include the worker token. They must not be logged, pasted into chat, committed, or placed in a public artifact.

A safe migration requires a private, device-local transfer from the legacy app's private data to the new package, followed by a verification that the new app can authenticate. The current branch does not yet implement or perform this transfer. First establish whether Android `run-as` access is available for the installed legacy build; otherwise implement an explicit encrypted export/import flow.

## Service cutover

Both packages use the same backend worker identity. Never enable both Accessibility services simultaneously: they could compete for the same queue. Install and configure the new package first, validate it while its Accessibility service remains disabled, then perform a controlled cutover: disable the old service, enable the new service, verify a single active worker and successful heartbeat, and retain the old app/data until the new installation has passed acceptance checks.

No service cutover or legacy uninstall is authorized by this preparation branch.


## Current Redmi 10C inventory — 2026-11-29

A read-only package inventory on the connected Redmi 10C found `com.psurvival.worker.migrated` (`1.0.1-migration`, versionCode 2) and the game package. The previously documented legacy package `com.psurvival.worker.debug` was not present in the package list at that check. The migrated package's Accessibility service was enabled and bound. The installed APK was pulled read-only and its SHA-256 matched the signed release artifact. Therefore, do not assume the legacy package is currently available as a rollback path; identify the actual legacy package/build before any future cutover or uninstall operation. No settings, app data, or queue records were changed during this inspection.
