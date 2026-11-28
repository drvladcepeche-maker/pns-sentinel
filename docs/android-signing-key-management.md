# Persistent Android APK signing

## Package identity

- Application ID: `com.psurvival.worker.migrated`
- Legacy package remains separate and must not be uninstalled during migration.
- Release signing uses a dedicated long-lived upload/signing keystore, not the Android debug keystore and not an ephemeral runner key.

## GitHub Actions secrets

The repository must have these Actions secrets before the signed workflow can run:

| Secret | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Base64 encoding of the complete JKS/PKCS12 keystore file |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Key alias |
| `ANDROID_KEY_PASSWORD` | Private-key password |

Do not commit the keystore, passwords, base64 payload, or private key. Do not put them in workflow logs, artifacts, issues, pull requests, or chat. Use a separate encrypted offline backup of the original keystore and record its SHA-256 fingerprint. Losing the keystore or passwords makes future in-place updates impossible.

## Workflow

`.github/workflows/android-signed-release.yml` builds a release APK on manual dispatch or an `android-v*` tag. It restores the keystore from Actions secrets, signs the APK, verifies the APK certificate with Android build-tools, uploads the signed APK for 30 days, and removes the temporary keystore from the runner.

The workflow intentionally fails closed if any signing secret is missing. The existing generic validation workflow's debug APK is for CI validation only and must never be distributed or installed as the migration release.

## Provisioning limitation

The connected GitHub integration in this workspace can read and write repository files, but does not expose GitHub Actions secret-management operations. Therefore the workflow can be committed here, but the keystore and its passwords must be provisioned through GitHub's repository Settings > Secrets and variables > Actions interface (or an authorized secret-management API). Do not work around this by committing secret material.

## Key lifecycle

Generate the dedicated keystore once in a trusted environment, retain an encrypted offline backup, then add the four Actions secrets. Verify the certificate SHA-256 fingerprint from the generated keystore and publish only that fingerprint in non-secret project documentation. Do not regenerate the key for later versions. Increment `versionCode` for every accepted release. Keep the old app and Accessibility service unchanged until side-by-side install, private configuration migration, and a controlled service cutover are explicitly validated.
