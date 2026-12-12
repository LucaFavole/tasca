# Releasing Tasca

The steps to release a new version: the version number, the changelog, the tag, the Android APK and the iPhone build on TestFlight. No version has been published yet. `v1.1` is a git tag only.

## 1. Check that `main` is ready

1. Make sure every pull request meant for the release is merged, and update your checkout:

   ```sh
   git switch main
   git pull
   ```

2. Run the tests and the release build, one at a time:

   ```sh
   ./gradlew :shared:jvmTest
   ./gradlew :app:testDebugUnitTest
   ./gradlew :shared:compileKotlinIosArm64
   ./gradlew :app:assembleRelease
   ```

3. On GitHub, open Actions › iOS and check that the latest run on `main` passed.

## 2. Set the version

Android and iPhone carry the same two numbers. Change both places in the same commit:

| | Android: `app/build.gradle.kts` | iPhone: `iosApp/project.yml` |
| --- | --- | --- |
| The version people see, such as `1.2` | `versionName` | `MARKETING_VERSION` |
| A whole number that grows by one with every release | `versionCode` | `CURRENT_PROJECT_VERSION` |

The second number must always grow. Android refuses to install an APK whose `versionCode` is lower than the installed one, and App Store Connect refuses a build number it has already seen for that version.

## 3. Update the changelog

1. In `CHANGELOG.md`, rename `## Unreleased` to `## 1.2 - YYYY-MM-DD`, with the release date.
2. Add a new, empty `## Unreleased` above it.
3. Update the note at the top that says which versions were never published.

## 4. Merge the version change

1. Create a branch, commit the version and the changelog together, and open a pull request against `main`. Follow the commit style of 1.1, for example: "Call this version 1.2: …", followed by the release's main changes.
2. Merge the pull request after the checks pass.

## 5. Tag the release

Tag the commit on `main` that holds the new version, with an annotated tag:

```sh
git switch main
git pull
git tag -a v1.2 -m "Tasca 1.2: <the release's main changes in one line>"
git push origin v1.2
```

Do not move or delete a tag after it is pushed. If the release needs a fix, release `1.2.1`.

## 6. Build and sign the Android APK

1. Build the release APK from the tagged commit:

   ```sh
   git switch --detach v1.2
   ./gradlew :app:assembleRelease
   ```

   The APK is `app/build/outputs/apk/release/app-release.apk`. It is minified with R8.

2. Check which keys signed it. `apksigner` is in the Android SDK's `build-tools` folder:

   ```sh
   apksigner verify --print-certs --verbose app/build/outputs/apk/release/app-release.apk
   apksigner lineage --in app/build/outputs/apk/release/app-release.apk --print-certs
   ```

   - The first command says "Verified using v3 scheme (APK Signature Scheme v3): true". Its signer's SHA-256 digest is the one of Tasca's key.
   - The second command lists the lineage: first the debug key's certificate, then Tasca's.
   - If the signer is the debug key, or there is no lineage, don't publish this APK. The build warns about either case while it packages the APK, but prints nothing when packaging was up to date. See "The signing key" below.

3. Install it on a phone that has the previous version, and check that the data is still there:

   ```sh
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

### The signing key

Release APKs are signed with Tasca's own key, an RSA key in a PKCS12 keystore that only the project owner holds. Its keystore and passwords never go in the repository. `app/build.gradle.kts` reads them from these properties in `~/.gradle/gradle.properties`, the Gradle home of the user who builds:

```properties
TASCA_RELEASE_STORE_FILE=/path/to/tasca-release.jks
TASCA_RELEASE_STORE_PASSWORD=<the keystore's password>
TASCA_RELEASE_KEY_ALIAS=tasca
TASCA_RELEASE_KEY_PASSWORD=<the key's password>
TASCA_RELEASE_LINEAGE=/path/to/tasca-release.lineage
```

When any of the first four is missing, as on GitHub's runners or another computer, a release build is signed with that machine's debug key instead. The build then warns: "The release APK is signed with this machine's debug key". Such an APK does not install over a Tasca signed with Tasca's key.

#### Key rotation

Versions up to 1.2.4 were signed with the debug key of the computer that built them: `.android/debug.keystore` in the user's home folder. The first APK signed with Tasca's key has to install over them without losing data. So, after AGP builds the APK, the release build signs it again with `apksigner`, with both keys:

- **v2 signature, with the debug key.** Android 8 reads only this one. It keeps knowing Tasca by the debug key and updates in place.
- **v3 signature, with Tasca's key and the lineage.** The lineage records that the debug key handed over to Tasca's key. Android 9 and later read this signature, update in place, and from then on know Tasca by its new key. `--rotation-min-sdk-version 28` puts this signature in the v3 block, which Android 9 to 16 read. By default, apksigner puts it in a v3.1 block, which only Android 13 and later read, and Android 9 to 12 keep the debug key.

This second signing runs only when the key and `TASCA_RELEASE_LINEAGE` are both set. With the key but no lineage, the build warns that the APK won't install over a Tasca signed with the debug key.

The lineage was created once, with `apksigner rotate`:

```sh
apksigner rotate --out /path/to/tasca-release.lineage \
  --old-signer --ks ~/.android/debug.keystore --ks-key-alias androiddebugkey --ks-pass pass:android \
  --new-signer --ks /path/to/tasca-release.jks --ks-key-alias tasca
```

It asks for the release keystore's password. The lineage holds the two certificates, not their private keys. It doesn't give the debug key the rollback capability. So on Android 9 and later, an APK signed with the debug key alone can't replace a Tasca that has moved to the new key. That includes a debug build from `./gradlew :app:assembleDebug`, which has the same app ID: installing it fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. It installs only after Tasca is uninstalled, and uninstalling deletes Tasca's data, so export to Excel before any uninstall.

#### What to back up

Keep these together in a password manager or an encrypted backup, never in the repository:

- **The release keystore and its two passwords.** If they are lost, phones that have moved to Tasca's key take no later APK. They have to move by hand, with the steps under "Android 8" below. Phones on Android 8, and phones still on a version signed with the debug key, keep taking APKs signed with the debug key alone, because they still know Tasca by that key.
- **The debug keystore that signed the old versions.** Every release still signs its v2 signature with it, for Android 8. If the file is deleted, the next Android build creates a new debug key without saying so. The release build then fails, because the new key is not in the lineage.
- **The lineage file.** It can be created again from the two keystores.

#### Android 8

Android 8 cannot rotate keys. It installs each new release only because the v2 signature still comes from the debug key. If that key is lost, Tasca on Android 8 has to move by hand. Uninstalling deletes Tasca's data, so export it first:

1. On the phone, use Settings › Excel › Export to Excel.
2. Uninstall Tasca, then install the new APK.
3. Import the file into the new Tasca.

#### Google's developer verification

Google's Android developer verification also covers apps installed outside Google Play. `app.tasca` is registered there under a limited distribution account, with the SHA-256 fingerprint of this key's certificate. `apksigner verify --print-certs` prints that fingerprint, as in step 2 above.

#### Google Play

Tasca is not on Google Play. Publishing there would need:

- a developer account;
- an Android App Bundle, from `./gradlew :app:bundleRelease`, instead of an APK;
- Play App Signing;
- in December 2026, a `targetSdk` of 36, while it is 35;
- for a new personal developer account, a closed test with at least 12 testers for 14 days first.

## 7. Publish the APK on GitHub

1. Copy the APK under a name that says the version, such as `tasca-1.2.apk`.
2. Save the version's section of `CHANGELOG.md` in a file, for example `notes.md`.
3. Create the release from the tag:

   ```sh
   gh release create v1.2 tasca-1.2.apk --title "Tasca 1.2" --notes-file notes.md
   ```

## 8. Put the iPhone build on TestFlight

No workflow uploads to TestFlight. The iOS workflow builds for the simulator only. TestFlight needs:
- a membership in the Apple Developer Program;
- a Mac with what the "Prerequisites" in `docs/ios-testing.md` list: the right Xcode, JDK 17 or later, and XcodeGen;
- the Android SDK on that Mac too, because Gradle configures the Android parts of the build. Point to it with `ANDROID_HOME` or with `sdk.dir` in `local.properties`.

### Once

1. Find your Team ID in Xcode › Settings › Accounts. The repository leaves `DEVELOPMENT_TEAM` empty in `iosApp/project.yml`, and each archive below sets it only in your checkout.
2. In the Apple Developer account, under Certificates, Identifiers & Profiles, register:
   - the bundle IDs `app.tasca` and `app.tasca.widgets`;
   - the App Group `group.app.tasca`, enabled on both bundle IDs.

   Or skip this step: Xcode's automatic signing (`CODE_SIGN_STYLE: Automatic`) registers them on the first archive.
3. Once the bundle IDs exist, create the app in App Store Connect with the bundle ID `app.tasca`. App Store Connect lists only registered bundle IDs. If you skip this step, Xcode offers to create the app during the first upload.

### For every version

1. On the Mac, check out the tag. In `iosApp/project.yml`, set `DEVELOPMENT_TEAM` to your Team ID, and leave that change uncommitted. Then generate the Xcode project:

   ```sh
   git switch --detach v1.2
   # edit DEVELOPMENT_TEAM in iosApp/project.yml
   cd iosApp
   xcodegen
   open iosApp.xcodeproj
   ```

2. In Xcode, pick the `iosApp` scheme and the destination "Any iOS Device (arm64)", then choose Product › Archive. The "Compile Kotlin Framework" build step runs Gradle to build the shared Kotlin code.
3. When the Organizer opens, choose Distribute App › TestFlight & App Store, then Distribute. If Xcode raises the build number because App Store Connect already has it, raise `CURRENT_PROJECT_VERSION` to at least that number in the next release.
4. In App Store Connect, open TestFlight and wait until the build finishes processing.
   - The export-compliance question does not come up, because `Info.plist` sets `ITSAppUsesNonExemptEncryption` to `NO`.
   - The privacy manifest, `PrivacyInfo.xcprivacy`, is already in the app, and the iOS workflow checks it on every run.
5. Add testers, who install the build with Apple's TestFlight app.
6. Undo the Team ID from the repository root, so that the next `git switch` works:

   ```sh
   git restore iosApp/project.yml
   ```

Before sending the build to anyone, also try the checks that the simulator cannot do on a real iPhone: the camera, the microphone, the daily notification, the widgets on the Home Screen, Siri and the control. The "Feature checks" in `docs/ios-testing.md` list them.
