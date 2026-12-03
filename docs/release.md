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

2. Check which key signed it. `apksigner` is in the Android SDK's `build-tools` folder:

   ```sh
   apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
   ```

3. Install it on a phone that has the previous version, and check that the data is still there:

   ```sh
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

### The signing key: still to be decided

Today `app/build.gradle.kts` signs release builds with the debug key (`signingConfig = signingConfigs.getByName("debug")`). That key is the debug keystore of the machine that builds, `.android/debug.keystore` in the user's home folder. As a result:
- An APK built on another machine has a different key. Android refuses to install it over the app already on the phone.
- Google Play does not accept an app signed with a debug key.

The project owner still has to choose one of these options:

- **Keep sideloading with the debug key.** Nothing changes in the code. Every release must be built on the same machine, or with a copy of its `debug.keystore`. Back up that file: if it is lost, the next APK cannot update the installed app.
- **Sign with Tasca's own release key.**
  - Create it once with `keytool -genkeypair`.
  - Add a `release` signing configuration that reads the keystore path and passwords from `~/.gradle/gradle.properties` or from environment variables. Never commit them.
  - Keep the keystore and its passwords outside the repository, in a password manager and an encrypted backup.
- **Publish on Google Play with Play App Signing.**
  - Google holds the key that signs the app on users' phones. You sign uploads with an upload key, which Google can replace if it is lost.
  - Play needs a developer account and an Android App Bundle, `./gradlew :app:bundleRelease`, instead of an APK.
  - In December 2026, Play also requires apps to target API level 36, while `targetSdk` is 35. A new personal developer account must also run a closed test with at least 12 testers for 14 days before it can publish.

Moving from the debug key to any other key changes the app's signature, and the new APK does not install over the old one. There are two ways through:
- On Android 9 and later, key rotation lets the phone update in place. Add the new key with `apksigner rotate`, then sign the APK with `apksigner sign --lineage`.
- Otherwise, and always on Android 8, uninstall Tasca once before installing the new APK. Uninstalling deletes its data, so first use Settings › Excel › Export to Excel on the phone, then import the file into the newly installed app.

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

Before sending the build to anyone, also try the checks that the simulator cannot do on a real iPhone: the camera, the microphone, the 23:00 notification, the widgets on the Home Screen, Siri and the control. The "Feature checks" in `docs/ios-testing.md` list them.
