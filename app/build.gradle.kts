import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing: keystore.properties (git-ignored, see README "Release build") holds
//   storeFile=/absolute/path/to/upload.jks
//   storePassword=...
//   keyAlias=upload
//   keyPassword=...
// Without it the release build type falls back to the debug key so `bundleRelease` still runs.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val hasReleaseKey = keystoreProps.getProperty("storeFile")?.let { file(it).exists() } == true

val tmdbTrial = (project.findProperty("tmdb") ?: "false").toString() == "true"
gradle.taskGraph.whenReady {
    if (tmdbTrial && allTasks.any { it.project == project && (it.name == "bundleRelease" || it.name == "bundleDebug" || it.name.endsWith("Bundle")) }) {
        throw GradleException("-Ptmdb=true is for a trial APK only. A bundle goes to Google Play and must not contain the TMDB row.")
    }
}

android {
    namespace = "com.azura.tvlauncher"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.azura.tvlauncher"
        minSdk = 26
        targetSdk = 36
        versionCode = 21
        versionName = "2.0.0"

        // Phones and tablets are supported too (the launcher works as a kiosk-style home screen
        // there), so Android TV is optional by default. `-PtvOnly=true` builds a TV-only bundle.
        manifestPlaceholders["leanbackRequired"] = (project.findProperty("tvOnly") ?: "false").toString()

        // The "new and coming up" row (Releases.kt) uses TMDB's API, which is free for non-commercial
        // use only. It is a trial for the developer's own TV until TMDB agrees in writing, so it is
        // off unless asked for with -Ptmdb=true, and a bundle (what goes to Google Play) refuses it.
        buildConfigField("boolean", "TMDB_TRIAL", tmdbTrial.toString())

        // "Football this week" (Football.kt): a trial until it has been lived with. Its sources carry no
        // licence obstacle for a store build, so a bundle may include it once it is wanted there.
        buildConfigField("boolean", "SPORTS_TRIAL", ((project.findProperty("sports") ?: "false").toString() == "true").toString())
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Kept off on purpose: no ProGuard rules have been written or tested for this app.
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("release")
                            else signingConfigs.getByName("debug")
        }
    }

    testOptions {
        // SetupServer uses android.util.Log; plain JVM tests get a no-op Log.
        unitTests.isReturnDefaultValues = true
    }

    buildFeatures {
        buildConfig = true   // Net.USER_AGENT carries the version name
    }

    bundle {
        // One-APK-per-language splits are pointless for a single-language app and would stop
        // `bundletool build-apks --mode=universal` users from getting every resource.
        language { enableSplit = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.cardview:cardview:1.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // QR code for the "Set up from your phone" screen.
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    // Real org.json for JVM tests (android.jar only has stubs).
    testImplementation("org.json:json:20240303")
}
