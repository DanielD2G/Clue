# How to build Clue (Windows)

Steps to set up the build machine. They were tested on Windows 11 with Git Bash.

1. **JDK 21:**

   ```powershell
   winget install --id EclipseAdoptium.Temurin.21.JDK -e
   ```

   Then point `JAVA_HOME` to `C:\Program Files\Eclipse Adoptium\jdk-21.*-hotspot`.

2. **Android command-line tools.** Download `commandlinetools-win-*_latest.zip` from `https://dl.google.com/android/repository/` and unzip it so that you end up with `%LOCALAPPDATA%\Android\Sdk\cmdline-tools\latest\bin\sdkmanager.bat`.

3. **SDK licenses.** You have to read and accept them yourself:

   ```powershell
   & "$env:LOCALAPPDATA\Android\Sdk\cmdline-tools\latest\bin\sdkmanager.bat" --licenses
   ```

4. **SDK packages:**

   ```powershell
   sdkmanager "platform-tools" "platforms;android-37.0" "build-tools;37.0.0" "ndk;29.0.14206865"
   ```

5. **`ClueClient/local.properties`.** It is not under version control. It contains a single line:

   ```
   sdk.dir=C\:\\Users\\<user>\\AppData\\Local\\Android\\Sdk
   ```

6. **Debug build:**

   ```bash
   cd ClueClient && ./gradlew :app:assembleDebug
   ```

   The APK ends up in `app/build/outputs/apk/debug/`.

The JVM tests are run with:

```bash
./gradlew :app:testDebugUnitTest
```

Full lint runs with:

```bash
./gradlew :app:lint
```

`app/lint-baseline.xml` lists the findings that existed when lint joined CI, so only new errors fail. A PR that fixes a listed finding may leave the entry; lint reports it as fixed. Regenerate the file with `./gradlew :app:updateLintBaseline` only when a PR removes many entries at once. Lint writes two entries differently on each machine, so check them after regenerating on Windows. The Gradle wrapper entry must keep the relative path `../gradle/wrapper/gradle-wrapper.properties`. `IconMissingDensityFolder` names the folder with the separator of the machine that ran lint, so the file keeps two copies: `src\main\res` for Windows and `src/main/res` for the CI runner.

## Installing on the tablet

To build and install the release on the connected device:

```bash
tools/build-install.sh release
```

On HyperOS (Xiaomi and POCO) you have to turn on "Install via USB" in the developer options. Also, the first time you have to accept the install prompt on the tablet; if that option is not turned on, the install fails with `INSTALL_FAILED_USER_RESTRICTED`.

## Variants: standard and "game"

- **Standard** (`./gradlew :app:assembleRelease`): no `android:isGame` and no `appCategory="game"`. It is the default, because Lenovo's Legion Space caps game apps at 120 Hz (measured on the TB323FU on 8 November 2026).
- **Game** (`./gradlew :app:assembleRelease -PclueGameCategory`): adds `src/gameCategory/AndroidManifest.xml` on top of the main manifest and declares the app as a game. It is meant for other manufacturers' game modes, for example Game Turbo on Xiaomi.

Both have the same `applicationId`: if they are signed with the same key, one installs on top of the other without losing data or pairing.

## Version

The version lives in a single place: `clueVersion` in `ClueClient/gradle.properties` (currently `0.1.0`).

- `versionName` is `clueVersion` as is, and "About Clue" (Settings, then Clue) shows it.
- `versionCode` is computed in `app/build.gradle` as `MAJOR*1000000 + MINOR*10000 + PATCH*100 + N`, where `N` is the release candidate number (`-rc.N`, from 1 to 98) or 99 for the final version. For example, `0.1.0-rc.1` gives 10001 and `0.1.0` gives 10099. Each version installs on top of the previous one. Builds before 0.1.0 had `versionCode` 1.
- For a release candidate the file is not touched: CI passes `-PclueVersion=0.1.0-rc.1`.

## CI (GitHub Actions)

`.github/workflows/build-apk.yml`, at the repo root, runs on every push to `main`, on every PR and manually (`workflow_dispatch`). Pushes and PRs that change only the site, docs or Markdown skip it:

1. Runs the JVM tests.
2. Runs full lint against `app/lint-baseline.xml`. It uploads the report as the `lint-report` artifact on every run.
3. Builds both release variants.
4. Checks each APK: that only the "game" one declares `isGame`, that the package is `com.clue.client`, the version and the signature (`apksigner`).
5. Uploads `clue-<version>-standard.apk`, `clue-<version>-game.apk` and `SHA256SUMS.txt` as the run's `clue-apks` artifact.

## Publishing a version

1. If it is a new version, bump `clueVersion` in `gradle.properties` and merge it into `main`.
2. Create the release, in one of these two ways:
   - Push a tag: `git tag v0.1.0 && git push origin v0.1.0` (or `v0.1.0-rc.1` for a release candidate).
   - Or run the workflow manually with the version, without creating the tag: `gh workflow run build-apk.yml -R DanielD2G/Clue --ref main -f version=0.1.0`.
3. CI builds with that exact version and creates a **draft** release `v<version>`, with both APKs, `SHA256SUMS.txt` and notes (which APK to use, how to install, SHA-256 and the PRs since the previous release; the first one lists every PR merged up to that point). `-rc.N` candidates are marked as prerelease.
4. Review the draft in [Releases](https://github.com/DanielD2G/Clue/releases) and publish it manually. If there was no tag, GitHub creates it on publish, on the commit that was built.

The tag version has to match `clueVersion` (without the `-rc.N`); otherwise the workflow fails. If it is run again for a version that is still a draft, it replaces that draft; if it is already published, it fails.

**Signing.** For the CI APKs to install on top of an existing install, the repo needs four secrets (Settings, then Secrets and variables, then Actions). They have been set since November 2026. If they ever had to be set again, the repo owner does it, with the same key as always:

```bash
base64 -w0 ClueClient/clue-release.jks | gh secret set CLUE_KEYSTORE_BASE64 -R DanielD2G/Clue
gh secret set CLUE_KEYSTORE_PASSWORD -R DanielD2G/Clue
gh secret set CLUE_KEY_ALIAS -R DanielD2G/Clue
gh secret set CLUE_KEY_PASSWORD -R DanielD2G/Clue
```

(The last three prompt for the value on the keyboard; they are the same ones that are in `keystore.properties`.) Without those secrets, branch builds are signed with the debug key and the APK name ends in `-debugsigned`: they can be installed on a clean device, but not on top of the release. A release without those secrets fails instead of going out with the wrong signature.
