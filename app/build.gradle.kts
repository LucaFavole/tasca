plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.tasca"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.tasca"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "1.2.3"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.forkEvery = 1
            // PNGs of the home-screen widgets, only when asked for: ./gradlew :app:testDebugUnitTest -Pscreenshots=<folder>
            providers.gradleProperty("screenshots").orNull?.let { folder -> it.systemProperty("tasca.screenshots", folder) }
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
