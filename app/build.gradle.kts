/*
 * ============================================================================
 * GARAGE - STRICT 100% FOSS & F-DROID COMPLIANCE POLICY
 * ============================================================================
 * This application is strictly Free and Open Source Software (FOSS) built for F-Droid.
 *
 * DO NOT ADD:
 *  - Google Play Services (com.google.android.gms:*)
 *  - Google Mobile Ads / AdMob
 *  - ML Kit or proprietary Google SDKs
 *  - Firebase or non-free binary dependencies
 *  - Closed-source analytics, tracking, or ads
 * ============================================================================
 */

plugins {
    // AGP 9's built-in Kotlin support means we do NOT apply
    // org.jetbrains.kotlin.android here; Kotlin compilation is handled by AGP
    // itself. We still need the Compose compiler plugin (decoupled from AGP
    // since Kotlin 2.0), KSP (Room/Hilt annotation processing) and Hilt.
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Distribution channel, chosen with a Gradle property instead of a product flavor so the
// F-Droid/GitHub build keeps its task and output names (`assembleRelease` ->
// app-release-unsigned.apk) that the merged fdroiddata recipe and scripts/build-release.sh use.
//   (no property)          F-Droid / GitHub build, unchanged
//   -Pdistribution=play    Google Play build: same applicationId and version, but no donation
//                          link or affiliate store (Play payments policy). See docs/PLAY_RELEASE.md.
// Nothing else differs: no extra dependencies, no Google libraries, no Play Billing.
val distribution: String = providers.gradleProperty("distribution").getOrElse("fdroid")
require(distribution == "fdroid" || distribution == "play") {
    "Unknown -Pdistribution=$distribution (use 'play', or leave it out for the F-Droid/GitHub build)"
}

android {
    namespace = "com.fearmikey.garage"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.fearmikey.garage"
        minSdk = 29
        targetSdk = 37
        versionCode = 41
        versionName = "1.7.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Read through FlavorConfig.donationsEnabled. A compile-time constant, so the Play build
        // drops the donation/affiliate code paths entirely.
        buildConfigField("boolean", "PLAY_BUILD", (distribution == "play").toString())
    }

    buildTypes {
        release {
            optimization {
                enable = true
                keepRules {
                    files.add(file("proguard-rules.pro"))
                }
            }
            isShrinkResources = true
            vcsInfo {
                include = false
            }
        }
        // A release-like build type -- R8 optimization/shrinking enabled,
        // non-debuggable -- but signed with the debug keystore so it can be
        // installed straight from Studio/adb without a production signing
        // config. Use this (`installBenchmark`/`assembleBenchmark`) instead of
        // `debug` when evaluating real-world performance: `debuggable=true`
        // (the default on `debug`) disables several ART runtime
        // optimizations independent of R8, so a merely R8-minified debug
        // build still won't feel like what a real user experiences.
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // App bundles (Google Play) only; APK builds ignore this block. Keep every language in the
    // base module: the in-app language picker (Settings > User Preferences > Language) switches
    // to languages the device itself isn't set to, and Play would otherwise not install them.
    bundle {
        language {
            enableSplit = false
        }
    }
    // Lets FlavorConfigTest check the flag against the property it was built with.
    testOptions {
        unitTests.all { it.systemProperty("garage.distribution", distribution) }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.sqlite.jdbc)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.splashscreen)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Retrofit / networking
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.gson)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // WorkManager
    implementation(libs.androidx.work.runtime.ktx)

    // Image loading (internal file storage)
    implementation(libs.coil.compose)

    // DataStore
    implementation(libs.androidx.datastore)

    // DocumentFile
    implementation(libs.androidx.documentfile)

    implementation(libs.coil.network.okhttp)

    // Glance app widget
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    // Cloud backup (WebDAV)
    implementation(libs.okhttp)
    implementation(libs.androidx.security.crypto)

    // EXIF orientation handling for vehicle photo downsampling
    implementation(libs.androidx.exifinterface)

    // Barcode scanning
    implementation(libs.zxing.android.embedded)

    // Palette extraction for vehicle photos
    implementation(libs.androidx.palette)

    // Markdown rendering
    implementation(libs.multiplatform.markdown.renderer)
}
