plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.baselineprofile)
}

// Release signing comes from CI env vars (GitHub secrets). Locally, release falls back to debug signing.
val releaseKeystore = System.getenv("BN_KEYSTORE_PATH")?.let { file(it) }?.takeIf { it.exists() }

// Developer tools (Performance HUD...): on only in test builds made with -PdevTools=true, never in the Play bundle.
val devTools = (findProperty("devTools") as String?)?.toBoolean() == true

// BadNotes Pro licence server and its Ed25519 public key (public, so a default is committed);
// CI may override them with the LICENCE_API / LICENCE_PUBKEY repo variables. Empty means the default.
val licenceApi = System.getenv("LICENCE_API")?.trim()?.takeIf { it.isNotEmpty() } ?: "https://api.badnotes.space"
val licencePubkey = System.getenv("LICENCE_PUBKEY")?.trim()?.takeIf { it.isNotEmpty() } ?: "EJxtuey9KnMt2fc0a2BMlz7BSJZ6EIZv8DPYYyUP2YY="

android {
    namespace = "com.badnotes.ink"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // The Play listing of the old BadNotes (Flutter) app: this app replaces it there.
        applicationId = "com.badnotes.app"
        minSdk = 29
        targetSdk = 36
        // Above every version code the Flutter app uploaded (about 1,370,100 at most).
        versionCode = 2_000_000 + (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0)
        versionName = "2.0.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
        buildConfigField("boolean", "DEV_TOOLS", devTools.toString())
        buildConfigField("String", "LICENCE_API", "\"$licenceApi\"")
        buildConfigField("String", "LICENCE_PUBKEY", "\"$licencePubkey\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storeType = "PKCS12"
                storePassword = System.getenv("BN_KEY_STORE_PASSWORD")
                keyAlias = System.getenv("BN_KEY_ALIAS")
                keyPassword = System.getenv("BN_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (releaseKeystore != null) signingConfigs.getByName("release")
            else signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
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
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        jniLibs.useLegacyPackaging = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

baselineProfile {
    // Profiles are generated on an emulator by the baseline-profile workflow and committed to
    // src/release/generated/baselineProfiles. Normal builds just consume them.
    automaticGenerationDuringBuild = false
    saveInSrc = true
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // Ink engine
    implementation(libs.ink.authoring)
    implementation(libs.ink.brush)
    implementation(libs.ink.geometry)
    implementation(libs.ink.rendering)
    implementation(libs.ink.strokes)
    implementation(libs.ink.storage)
    implementation(libs.ink.nativeloader)
    // Low latency + prediction
    implementation(libs.graphics.core)
    implementation(libs.input.motionprediction)
    // PDF, handwriting, images
    implementation(libs.pdfium)
    implementation(libs.mlkit.digital.ink)
    implementation(libs.mlkit.document.scanner)
    implementation(libs.coil.compose)
    implementation(libs.ssiv)
    // Startup / baseline profile
    implementation(libs.profileinstaller)
    implementation(libs.jankstats)
    // Google Drive sync: sign-in (Identity Authorization API) and background syncs
    implementation(libs.play.services.auth)
    implementation(libs.androidx.work.runtime)
    // BadNotes Pro: Google Play Billing, and Ed25519 checks of the licence server's signed licences
    implementation(libs.billing.ktx)
    implementation(libs.tink.android)
    baselineProfile(project(":baselineprofile"))

    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.leakcanary)

    testImplementation(libs.junit)
    // the real org.json (android.jar's is a stub in unit tests), for the licence tests
    testImplementation(libs.json)
}
