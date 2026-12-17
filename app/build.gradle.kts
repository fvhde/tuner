plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

/*
 * Version: the release tag on GitHub Actions (TUNER_VERSION=v0.2.0); on this machine, what git says
 * (the last tag, plus the commits made since), so a build made here is never offered the release it
 * already contains. versionCode comes from it (0.2.0 -> 200) so every release installs over the last.
 */
val described = runCatching {
    providers.exec {
        commandLine("git", "describe", "--tags", "--match", "v*")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
}.getOrDefault("")
val appVersion = (System.getenv("TUNER_VERSION") ?: described.ifEmpty { "0.1.0" }).removePrefix("v")
val appVersionCode = appVersion.split('.', '-').map { it.toIntOrNull() ?: 0 }.let { (it + listOf(0, 0, 0)).take(3) }
    .let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }

android {
    namespace = "com.perso.tuner"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.perso.tuner"
        minSdk = 23
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion
        // TV boxes are ARM; leaving the x86 builds of the native decoder out keeps the APK small.
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }

    signingConfigs {
        // An update only installs over an app signed with the same key. GitHub Actions gets the key
        // from its secrets (TUNER_KEYSTORE…); a build made here uses this machine's Android debug key.
        create("release") {
            storeFile = file(System.getenv("TUNER_KEYSTORE") ?: "${System.getProperty("user.home")}/.android/debug.keystore")
            storePassword = System.getenv("TUNER_KEYSTORE_PASSWORD") ?: "android"
            keyAlias = System.getenv("TUNER_KEY_ALIAS") ?: "androiddebugkey"
            keyPassword = System.getenv("TUNER_KEY_PASSWORD") ?: "android"
        }
    }

    buildTypes {
        // The build to put on the TV: optimised by R8, which makes Compose several times faster than
        // the debug build.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        // The same build under another name (com.perso.tuner.side): it installs beside the real one with
        // a playlist and settings of its own, to try another provider without touching the one in use.
        // ./gradlew assembleSide, then uninstall it to forget what it was given.
        create("side") {
            initWith(getByName("release"))
            applicationIdSuffix = ".side"
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.all { it.testLogging.showStandardStreams = true }
    }
}

// Room writes each version of the database's layout to app/schemas: the migration test builds the
// old database from the previous file and compares what the migration leaves with the new one.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.tv.material)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coil.compose)
    // Puts the compile profile of an update in the device's own form, for the install (see Updater.installWithProfile).
    implementation(libs.profileinstaller)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.media3.ffmpeg)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.security.crypto)

    testImplementation(libs.junit)
    // A real XmlPullParser for the guide-file tests: the one in android.jar is a stub off the device.
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    // A real SQLite for the tests of the database's migration and of the listings' SQL.
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.3")
}

// The unit tests read texts in English whatever the language of the machine they run on (the app's
// texts follow the device's language, and so would the tests).
tasks.withType<Test>().configureEach {
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
}
