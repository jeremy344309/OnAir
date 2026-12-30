import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// A file for each kind of processor (releases): current phones, older 32-bit ones, and Android emulators on a computer.
val perChip = project.hasProperty("perChip")
val keystoreFile: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "com.israeliradio.app"
    compileSdk = 36

    defaultConfig {

        applicationId = "com.israeliradio.app"
        minSdk = 26
        targetSdk = 36
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "2.11-dev"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The GitHub repository this build comes from ("owner/name"), set by GitHub Actions:
        // used for update checks and as the contact link that Wikipedia and MusicBrainz ask apps to send.
        val repo = System.getenv("GITHUB_REPOSITORY") ?: "jeremy344309/OnAir"
        buildConfigField("String", "GITHUB_REPO", "\"$repo\"")
        // The test app: installs beside the real one, and is never released.
        buildConfigField("boolean", "TRIAL", "false")
        buildConfigField("String", "PROJECT_URL", "\"https://github.com/$repo\"")
    }

    signingConfigs {
        create("release") {
            if (keystoreFile != null) {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // Debug builds also run on the test emulators (the TV one is 32-bit).
            if (!perChip) ndk { abiFilters += listOf("arm64-v8a", "x86_64", "x86") }
        }
        release {
            // Modern phones (most current models are 64-bit ARM only): keeps the file small.
            if (!perChip) ndk { abiFilters += listOf("arm64-v8a") }
            // Kept unminified on purpose: easier to diagnose, and size is not a concern.
            isMinifyEnabled = false
            signingConfig = if (keystoreFile != null) signingConfigs.getByName("release")
            else signingConfigs.getByName("debug")
        }
        create("trial") {
            initWith(getByName("release")); matchingFallbacks += "release"
            applicationIdSuffix = ".trial"
            buildConfigField("boolean", "TRIAL", "true")
        }
    }

    splits {
        abi {
            isEnable = perChip
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }

    // The music models are memory-mapped straight from the APK, so they must not be compressed.
    androidResources {
        noCompress += listOf("tflite", "bin")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

val media3 = "1.11.2"

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")

    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    // Web channels: silence, a corner of their own for cookies, and the script for allowed websites only.
    implementation("androidx.webkit:webkit:1.14.0")

    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")

    implementation("androidx.datastore:datastore-preferences:1.2.0")
    implementation("androidx.glance:glance-appwidget:1.1.1")

    implementation("io.coil-kt.coil3:coil-compose:3.4.0")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.4.0")
    implementation("io.coil-kt.coil3:coil-svg:3.4.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.10.2")
    implementation("org.jsoup:jsoup:1.22.1")
    // On-device music analysis (YAMNet + Discogs-EffNet models in assets/models).
    implementation("com.google.ai.edge.litert:litert:1.4.1")
    // Radio map: MapLibre GL JS (bundled in assets/map) in a WebView, with free OpenFreeMap tiles.

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
