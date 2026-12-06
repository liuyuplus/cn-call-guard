# GitHub APK Release Checklist

Use this checklist when publishing CN Call Guard outside Google Play.

## One-Time Setup

1. Create the release keystore:

   ```bash
   scripts/create-release-keystore.sh
   ```

2. Back up these local-only files somewhere private:

   ```text
   release/cn-call-guard-release.jks
   keystore.properties
   ```

Losing the keystore means users cannot install future versions as an upgrade over the old APK.

## Build Release APK

```bash
scripts/build-release-apk.sh
```

The script regenerates and verifies `cn_offline_seed.db` before building.

Expected output:

```text
app/build/outputs/apk/release/app-release.apk
app/build/outputs/apk/release/app-release.apk.sha256
```

## Package GitHub Release Folder

For a dry-run or early tester build:

```bash
scripts/package-github-release.sh debug
```

For a signed release build after the keystore is configured:

```bash
scripts/package-github-release.sh release
```

The package script creates:

```text
release/cn-call-guard-v<version>-<variant>/
```

That folder contains a renamed APK, SHA-256 files, offline database build id,
release notes, and a machine-readable release manifest.

## GitHub Actions

The repository includes `.github/workflows/android-apk.yml`.

- Every push or pull request builds a debug APK artifact.
- Signed release APK artifacts are built for `v*` tags or manual workflow runs when signing secrets are configured.
- See [GITHUB_ACTIONS_SIGNING.md](GITHUB_ACTIONS_SIGNING.md) for the required secrets.

## GitHub Release Assets

Attach:

- The APK from the packaged release folder.
- The APK `.sha256` file.
- `release-notes.md`
- `release-manifest.properties`
- `cn_offline_seed_build_id.txt`

Release notes should include:

- Version name and version code.
- Whether this version is debug-signed or release-signed.
- Privacy state: offline-only, no internet permission, Android backup disabled.
- Call policy state: only notify, never auto-hang-up.
- Offline database source, schema version, build id, and record counts.
- Known device compatibility notes.
- Whether users need to reset call screening authorization.
- SHA-256 checksum.

## First User Test Flow

1. Download APK from GitHub Releases.
2. Install APK from browser or file manager.
3. Open CN Call Guard.
4. Tap `来电筛选授权`.
5. Select CN Call Guard as the call screening app.
6. Allow notifications if prompted.
7. Use `测试号码` to verify local rules.
8. Make a real incoming test call and confirm a notification appears for marked/prefix rules.
