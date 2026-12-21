# Building PPodcast

Start with the [required tools](#required-tools) and [normal checks](#normal-checks).
See [Developing a fork](#developing-a-fork) for independent distribution and
[Versioning](VERSIONING.md) for Android update codes.

## Required tools

- JDK 17.
- Android SDK Platform 37.0.
- Android SDK Build Tools 36.0.0.
- A POSIX shell for `gradlew` (or `gradlew.bat` on Windows).
- Bash and `curl` only when using the optional toolchain bootstrap helper.

Android Studio is not required. Point `ANDROID_HOME` or `ANDROID_SDK_ROOT` at the SDK; do not commit `local.properties`.

## Local SDK setup

Install the required JDK and SDK once and reuse them between local sessions.
Use the committed Gradle wrapper with a complete JDK 17. The optional Linux
bootstrap helper can provision the pinned Android tools when needed:

```sh
./tools/bootstrap-android-toolchain.sh
```

The script is idempotent and keeps downloads outside the repository in the
`plainpoddroid-toolchains` directory beside the checkout. It downloads only the pinned
Gradle 9.6.0 distribution and Android Platform 37.0, Build Tools 36.0.0, and
Platform Tools 37.0.1 archives. Android archives are checked against both the
officially published SHA-1 during the initial trust bootstrap and their
recorded SHA-256 identity on every subsequent run; Gradle is checked against
its published SHA-256. An unexpected cached file or installation is moved into
a task-specific quarantine instead of being overwritten.

The helper creates a compiler runtime under `/tmp` from the installed Java 17
runtime, adding any missing compiler/linker launchers. With a complete local
JDK, use the Gradle wrapper directly; no compiler overlay is needed.

Set `PLAINPOD_TOOLCHAIN_ROOT` to choose another cache location. Downloaded
binaries are reusable caches; the script records the versions, URLs and
checksums needed to recreate them.

## Wrapper integrity

The committed Gradle 9.6.0 wrapper is pinned to the official distribution checksum:

- `gradle-9.6.0-bin.zip`: `bbaeb2fef8710818cf0e261201dab964c572f92b942812df0c3620d62a529a01`
- `gradle-wrapper.jar`: `497c8c2a7e5031f6aa847f88104aa80a93532ec32ee17bdb8d1d2f67a194a9c7`

The hashes are published at `https://services.gradle.org/distributions/`.

## Dependency verification

Ordinary builds use the committed checksums and locks, including the first
build on a new machine. Gradle downloads missing dependencies and verifies them
against that metadata; no metadata-writing flags are needed.

Only an intentionally reviewed dependency update needs the metadata-generation
command below. Start from a clean local branch with a recoverable local commit:

```sh
./gradlew --no-daemon \
  --write-verification-metadata sha256 \
  --write-locks \
  testDebugUnitTest lintDebug assembleDebug lintRelease assembleRelease
```

Review every new component, repository origin, checksum, and lock entry. Commit the reviewed `gradle/verification-metadata.xml` and lock files. Then repeat without metadata-writing flags so strict verification is exercised:

```sh
./gradlew --no-daemon \
  testDebugUnitTest lintDebug assembleDebug lintRelease assembleRelease
```

## Normal checks

```sh
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug
./gradlew --no-daemon lintRelease assembleRelease
```

After dependencies have been downloaded and verified, add `--offline` to these
commands to build without accessing the dependency repositories.

The release build remains unsigned at
`app/build/outputs/apk/release/app-release-unsigned.apk`. The debug APK is
automatically debug-signed and uses the separate application ID
`io.github.jnesew.plainpoddroid.debug`. It appears as **PPodcast Debug** and
installs alongside the release app with its own library, downloads and settings.
It cannot update an installed release build. Copy the APK at
`app/build/outputs/apk/debug/app-debug.apk` to the device and open it to install,
or use `adb -s DEVICE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk`
with the serial shown by `adb devices`. The `-r` option preserves an existing
compatible debug installation's data; it does not touch the release app.

The optional local helper `tools/sign-release-apk.sh --help` describes APK
preflight and signing with an existing external keystore. Its `--check-only`
mode checks the unsigned input without opening a key. No Gradle signing
configuration or CI key is required. Keep keys/passwords outside the checkout,
and verify the original certificate SHA-256 independently for updates.
Signing an APK does not publish it.

### Release signature policy

Through version code 4 the original certificate signs v2 and v3. From code 5
the same APK must also carry [APK Signature Scheme v3.2](https://source.android.com/docs/security/features/apksigning/v3-2)
for API 37 and later. The hybrid signers are a fresh RSA-4096 key and an
ML-DSA-65 key. Each has a direct proof of rotation from the original signer.
API 29–36 retain the original identity. The v2 check uses a separate verifier
range and leaves the app minimum at API 29.

Signing and packaging code 5 or later require three distinct, reviewed
PPodcast certificate SHA-256 fingerprints in [release-hybrid.json](../tools/release-hybrid.json).
Unset pins block these operations. The original fingerprint remains the
independent `--cert-sha256` input. Both histories must preserve installed data
and allow recovery by the original signer while `remove_rollback_from_code`
is null. This retains update authority for anyone holding the original key.
A future cutoff requires matching changes to both histories.

Keep JDK 17 and Build Tools 36.0.0 for the existing build. Hybrid signing and
verification additionally need Build Tools 37.0.0 and an absolute
`PLAINPOD_HYBRID_JAVA_HOME` pointing to an ML-DSA-capable JDK (tested with 27).
Signing also needs `PLAINPOD_HYBRID_DIR`, an absolute path to a private
directory outside the checkout (0700). It holds `classical.p12`, `pqc.p12`
(aliases `ppodcast-classical`, `ppodcast-pqc`) and `classical.lineage`,
`pqc.lineage` (all 0600). Packaging only needs public pins and the verifier.
Unsigned preparation and preflight remain key-free.

With both toolchains and `ANDROID_HOME` set, opt in to generating temporary
fixture keys and testing a synthetic APK with

    PLAINPOD_TEST_HYBRID=1 python3 -B tools/tests/test_release_hybrid.py

## Executable catalog and UI binding tests

The host SQLite gate compiles current production `CatalogSql`, then executes
its statements using Python's standard-library SQLite. It requires Java 17 and
Python 3, with no extra packages:

```sh
python3 tools/tests/test_catalog_sql.py
./gradlew --no-daemon compileDebugAndroidTestJavaWithJavac
```

The frozen v9 schema is shared by host and Android migration tests. Android
instrumentation exercises the actual database adapter in isolated test databases
and inflates real drawer/row layouts with isolated callbacks. It covers route
restoration, drawer closure and background focus/accessibility as well as
distinct navigation/play controls. With a device/emulator attached, run:

```sh
./gradlew --no-daemon connectedDebugAndroidTest
```

Android tests use the already configured platform InstrumentationTestRunner and
the pinned SDK's `android.test.base` compile stubs. Platform test libraries are
declared only in the test APK; they add no Maven artifact or production runtime
dependency. Compilation and host SQLite execution do not count as Android test
execution. Keep device results separate.

## Source gate helper

`bash tools/verify-source-gates.sh` runs JVM tests and Android-test compilation
through the committed Gradle wrapper, using the same locks and verification as
ordinary builds. It accepts extra Gradle flags, including `--offline` once the
verified dependencies are cached. It requires a working Gradle/JDK/SDK setup.
This check does not execute Android tests or replace lint, APK inspection or
physical-device acceptance.

## Dependency inspection

```sh
./gradlew --no-daemon :app:dependencies
./gradlew --no-daemon :app:dependencyInsight \
  --dependency okhttp \
  --configuration debugRuntimeClasspath
```

Dependency graph changes require review of the policy in
[DEPENDENCY_POLICY.md](DEPENDENCY_POLICY.md), committed locks/checksums and the
runtime inventory/notices. Build provenance belongs in these public inputs.

## Checking a release build

Inspect the unsigned APK and its matching R8 report after `assembleRelease`.
This check uses Python 3 and the Android SDK. It verifies the package, version,
manifest, network policy, legal assets, ZIP alignment and shrinker output.

```sh
python3 tools/release_tools.py verify-apk \
  --apk app/build/outputs/apk/release/app-release-unsigned.apk \
  --usage app/build/outputs/mapping/release/usage.txt \
  --sdk "$ANDROID_HOME"
```

The optional release helpers separate unsigned preparation
(`tools/prepare-release.sh`), interactive signing (`tools/sign-prepared-release.sh`)
and verification of the signed APK against the candidate
(`tools/package-release.sh`). See each command’s `--help` for inputs and outputs.
The generated F-Droid recipe is a draft. Reproducibility requires independent
verification.

### Obtainium bundles

[The bundle helper](../tools/prepare-obtainium-release.sh) runs the existing
release gates and stages local files under the ignored `dist/` directory.
Use Python 3.11+ and a clean commit. With the Gradle wrapper, SDK and dependencies
already cached, check the unsigned workflow offline with

```sh
./tools/prepare-obtainium-release.sh --development --check
```

Omit `--check` to build. Development mode runs Gradle offline and needs no signing
files or GitHub access. Signed modes and version updates require an authenticated
GitHub CLI with `gh api --paginate --slurp` support for read-only history checks.
The helper never pushes, tags or publishes.

| Mode | Output under `dist/` | Purpose |
| --- | --- | --- |
| `--development` | `development-v<version>-<commit12>/` | Unsigned build for inspection |
| `--candidate` | `candidate-v<version>/` | Signed APK for device tests before tagging |
| Default | `obtainium-v<version>/` | Verified assets for the exact local and remote tag on the main branch |

Each directory contains one APK, its `.sha256` file, `release-notes.md`,
`changelog-en-US.txt` and `release.json`. The manifest records checks and hashes.
Signed assets retain the `PlainPodDroid-<version>.apk` filename expected by both
update profiles. Promotion reuses the tested bytes for the same source tree
and verifies them against a fresh unsigned build. Existing conflicting bundles
stop preparation.

An `-rc.N` version always targets a prerelease. A stable-numbered hybrid build
also defaults to a GitHub prerelease for update testing. Use `--stable` for direct
stable staging or `--prerelease` for an explicit preview. See
[versioning](VERSIONING.md) for the distinction between changing a version
and changing its distribution channel.

## Developing a fork

For a local patch or a contribution, keep the existing identifiers and use
the debug build. You can run the [normal checks](#normal-checks) without
release credentials or distribution accounts.

For an independently distributed app, review these items before sharing an APK.

1. Choose a unique `applicationId` in [app/build.gradle](../app/build.gradle).
   Keep the `.debug` suffix for development builds. The Java namespace can
   stay unchanged. Update package checks in the release and screenshot tools
   and their test fixtures to match the installed IDs.
2. Choose your own signing identity and keep private keys outside the repository.
   The [signature policy](#release-signature-policy) assumes an existing
   PPodcast installation history. Define the fork’s own certificate pins and
   rotation policy before using the release helpers.
3. Review the app name, About text, icons, screenshots, issue tracker and
   security reporting links. Preserve the [license](../LICENSE) and
   [third-party notices](../THIRD_PARTY_NOTICES.md).
4. Update [fastlane/Appfile](../fastlane/Appfile), listing text, the F-Droid
   recipe filename and contents, and both update profiles in
   [distribution](../distribution). Check the repository URL, APK filename
   filters and encoded install link in the README. Update the expected values
   in [the metadata validator](../tools/verify-metadata.py). Set the repository
   and APK prefix in [the bundle helper](../tools/prepare_obtainium_release.py).
   Signed modes require an existing published APK for identity and version checks.
   For a fork’s first release, use the separate build and signing tools above.
5. Track [version codes](VERSIONING.md) for the fork’s application ID.
   Run the checks below and test installation alongside PPodcast and an
   in-place update from an earlier build of the fork.

```sh
git grep -lF -e io.github.jnesew.plainpoddroid -e jnesew/PlainPodDroid -e PlainPodDroid \
  -- app tools fastlane distribution README.md SECURITY.md
python3 tools/verify-metadata.py
python3 -B -m unittest discover -s tools/tests -p 'test_release*.py'
python3 -B tools/tests/test_sign_release_apk.py
```

Review matches individually. A Java package declaration and an installed
application ID can contain the same text but serve different purposes.

## Optional listing tools

The listing files live under `fastlane/metadata/android/en-US/`. See the
[screenshot guide](screenshots/README.md) for the synthetic library.
The optional Fastlane interface uses Ruby 3.4 and Bundler 4.0.3 with the
versions and checksums in `Gemfile.lock`.

```sh
bundle config set --local path vendor/bundle
BUNDLE_FROZEN=true bundle install
bundle exec fastlane android metadata
```
