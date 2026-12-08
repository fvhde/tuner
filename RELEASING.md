# Releasing a new version

Pushing a version tag builds, tests and publishes the app as a GitHub release ([`.github/workflows/release.yml`](.github/workflows/release.yml)):

```sh
git tag v0.3.0
git push origin v0.3.0
```

A few minutes later, the installed apps say "Tuner 0.3.0 is out" when they are opened, and Settings › About installs it.

## Signing key

Android only installs an update over an app signed with the same key. The workflow signs with the key stored in these repository secrets:

| Secret | Value |
|---|---|
| `TUNER_KEYSTORE_BASE64` | the keystore file, base64-encoded |
| `TUNER_KEYSTORE_PASSWORD` | keystore password |
| `TUNER_KEY_ALIAS` | key alias |
| `TUNER_KEY_PASSWORD` | key password |

Keep a copy of that keystore. A version signed with another key won't install over the current one.

Local builds (`./gradlew assembleRelease`) are signed with the machine's Android debug key (`~/.android/debug.keystore`), and take their version from `git describe`: a build made after the last tag is never offered that tag's release.
