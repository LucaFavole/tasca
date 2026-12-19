import com.android.build.api.artifact.ArtifactTransformationRequest
import com.android.build.api.artifact.SingleArtifact
import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Tasca's own release key and its lineage come from these properties, set in ~/.gradle/gradle.properties and never in
// the repository. See "The signing key" in docs/release.md.
fun nonBlankProperty(name: String) = providers.gradleProperty(name).orNull?.takeIf { it.isNotBlank() }
val missingReleaseKey = listOf("TASCA_RELEASE_STORE_FILE", "TASCA_RELEASE_STORE_PASSWORD", "TASCA_RELEASE_KEY_ALIAS", "TASCA_RELEASE_KEY_PASSWORD")
    .filter { nonBlankProperty(it) == null }

android {
    namespace = "app.tasca"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.tasca"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "1.2.4"
    }

    signingConfigs {
        if (missingReleaseKey.isEmpty()) create("release") {
            storeFile = file(nonBlankProperty("TASCA_RELEASE_STORE_FILE")!!)
            storePassword = nonBlankProperty("TASCA_RELEASE_STORE_PASSWORD")
            keyAlias = nonBlankProperty("TASCA_RELEASE_KEY_ALIAS")
            keyPassword = nonBlankProperty("TASCA_RELEASE_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        // BuildConfig.VERSION_NAME, the version Settings shows at its foot.
        buildConfig = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.forkEvery = 1
            // PNGs of the home-screen widgets, only when asked for: ./gradlew :app:testDebugUnitTest -Pscreenshots=<folder>
            providers.gradleProperty("screenshots").orNull?.let { folder -> it.systemProperty("tasca.screenshots", folder) }
        }
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val lineage = nonBlankProperty("TASCA_RELEASE_LINEAGE")
        val warning = when {
            missingReleaseKey.isNotEmpty() ->
                "The release APK is signed with this machine's debug key. Missing: ${missingReleaseKey.joinToString()}. " +
                    "See docs/release.md."
            lineage == null ->
                "The release APK is signed with Tasca's key alone, because TASCA_RELEASE_LINEAGE is not set: " +
                    "it won't install over a Tasca signed with the debug key. See docs/release.md."
            else -> null
        }
        if (warning != null) {
            tasks.named { it == "packageRelease" }.configureEach { doFirst { logger.warn(warning) } }
            return@onVariants
        }

        val sign = tasks.register<SignWithLineage>("signReleaseWithLineage") {
            val windows = System.getProperty("os.name").startsWith("Windows")
            val buildTools = android.buildToolsVersion
            apksigner.set(androidComponents.sdkComponents.sdkDirectory.map {
                it.file("build-tools/$buildTools/apksigner${if (windows) ".bat" else ""}").asFile.path
            })
            // The debug key must be the one that signed the installed app, and the first in the lineage.
            listOf("debug", "release").map { android.signingConfigs.getByName(it) }.forEachIndexed { i, key ->
                if (i > 0) signArgs.add("--next-signer")
                signArgs.addAll("--ks", key.storeFile!!.path, "--ks-key-alias", key.keyAlias!!)
                signArgs.addAll("--ks-pass", "env:STORE_PASSWORD_$i", "--key-pass", "env:KEY_PASSWORD_$i")
                passwords.putAll(mapOf("STORE_PASSWORD_$i" to key.storePassword!!, "KEY_PASSWORD_$i" to key.keyPassword!!))
                keyFiles.from(key.storeFile)
            }
            signArgs.addAll("--lineage", file(lineage!!).path)
            keyFiles.from(lineage)
            // Puts Tasca's key in the v3 block, which Android 9 and later read. By default apksigner puts it in a v3.1
            // block, which only Android 13 and later read, and leaves Android 9 to 12 with the debug key.
            signArgs.addAll("--rotation-min-sdk-version", "28")
            // No v4 signature, which only incremental installs from a computer use, and no .idsig file beside the APK.
            signArgs.addAll("--v4-signing-enabled", "false")
        }
        val request = variant.artifacts.use(sign)
            .wiredWithDirectories(SignWithLineage::apks, SignWithLineage::signedApks)
            .toTransformMany(SingleArtifact.APK)
        sign.configure { transformationRequest.set(request) }
    }
}

// Signs the release APK again with apksigner, because AGP can't sign with a lineage: v2 with the debug key, which is
// all that Android 8 reads, and v3 with Tasca's key and the lineage from the debug key to it, which Android 9 and later
// read. Both then install it over a Tasca signed with the debug key.
abstract class SignWithLineage : DefaultTask() {
    @get:InputFiles abstract val apks: DirectoryProperty
    @get:OutputDirectory abstract val signedApks: DirectoryProperty
    @get:Internal abstract val transformationRequest: Property<ArtifactTransformationRequest<SignWithLineage>>
    @get:Input abstract val apksigner: Property<String>
    // Every argument but the passwords. apksigner reads those from its environment, so that they never reach a
    // command line, a log or Gradle's record of the task's inputs.
    @get:Input abstract val signArgs: ListProperty<String>
    @get:InputFiles abstract val keyFiles: ConfigurableFileCollection
    @get:Internal abstract val passwords: MapProperty<String, String>
    @get:Inject abstract val exec: ExecOperations

    @TaskAction
    fun sign() = transformationRequest.get().submit(this) { apk ->
        signedApks.file(File(apk.outputFile).name).get().asFile.also { signed ->
            exec.exec {
                executable(apksigner.get())
                args(listOf("sign") + signArgs.get() + listOf("--out", signed.path, apk.outputFile))
                environment(passwords.get())
            }
        }
    }
}

dependencies {
    implementation(project(":shared"))

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.core:core-remoteviews:1.1.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.test.ext:junit:1.3.0")
    // Runs a WorkManager worker directly, without waiting for its time.
    testImplementation("androidx.work:work-testing:2.10.0")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.12.1")
    // The empty activity createComposeRule() hosts a composable in, for tests that render one piece of UI alone.
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.12.1")
}
