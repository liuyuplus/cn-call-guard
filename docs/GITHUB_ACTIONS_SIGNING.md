# GitHub Actions Signing Secrets

The workflow in `.github/workflows/android-apk.yml` always builds a debug APK artifact.

Signed release APKs are optional. They are built only when these GitHub repository secrets are configured:

```text
ANDROID_KEYSTORE_BASE64
ANDROID_KEYSTORE_PASSWORD
ANDROID_KEY_ALIAS
ANDROID_KEY_PASSWORD
```

## Create Local Keystore

```bash
scripts/create-release-keystore.sh
```

Back up:

```text
release/cn-call-guard-release.jks
keystore.properties
```

## Convert Keystore to Base64

On macOS:

```bash
base64 -i release/cn-call-guard-release.jks | pbcopy
```

Paste the copied value into the GitHub secret:

```text
ANDROID_KEYSTORE_BASE64
```

Then set:

```text
ANDROID_KEYSTORE_PASSWORD = storePassword from keystore.properties
ANDROID_KEY_ALIAS = keyAlias from keystore.properties
ANDROID_KEY_PASSWORD = keyPassword from keystore.properties
```

## Trigger Release Build

Either:

- Push a tag like `v0.1.0`, or
- Run the `Android APK` workflow manually from GitHub Actions.

The signed artifact will be named:

```text
cn-call-guard-release
```

Attach `app-release.apk` and `app-release.apk.sha256` to a GitHub Release.

## Important

Do not rotate or lose the keystore after publishing a release APK. Android uses the signing key to decide whether future APKs can upgrade the installed app.
