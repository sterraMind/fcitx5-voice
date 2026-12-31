import java.util.Properties

// Optional override for environments where AAPT2 cannot use the default build directory.
// Pass -PvoiceBuildRoot=<path> or set VOICE_BUILD_ROOT to redirect this module's build output.
// Set -PbundleModelsInRelease=true (or BUNDLE_MODELS_IN_RELEASE=true) to bundle model
// assets inside the release APK instead of using a Play install-time asset pack.
val bundleModelsInRelease = providers.gradleProperty("bundleModelsInRelease").orNull?.toBoolean()
    ?: (System.getenv("BUNDLE_MODELS_IN_RELEASE") == "true")
val voiceBuildRoot = providers.gradleProperty("voiceBuildRoot").orNull
    ?: System.getenv("VOICE_BUILD_ROOT")
if (!voiceBuildRoot.isNullOrBlank()) {
    layout.buildDirectory.set(File(voiceBuildRoot, "app"))
}

plugins {
    id("com.android.application")
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
}

android {
    namespace = "io.github.sterramind.voxstroke"
    compileSdk = 36
    ndkVersion = "28.1.13356709"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "io.github.sterramind.voxstroke"
        minSdk = 28
        targetSdk = 36
        versionCode = 13
        versionName = "0.5.0"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    sourceSets.named("debug") {
        assets.directories.add(rootProject.file("sensevoice_models/src/main/assets").path)
    }
    if (bundleModelsInRelease) {
        sourceSets.named("release") {
            assets.directories.add(rootProject.file("sensevoice_models/src/main/assets").path)
        }
    } else {
        assetPacks += listOf(":sensevoice_models")
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    androidResources {
        noCompress += "onnx"
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.8")
    implementation("androidx.activity:activity:1.13.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.google.android.material:material:1.14.0")
    // Local ASR HTTP server (openspec change phone-asr-http-server).
    implementation("io.ktor:ktor-server-core:3.6.3")
    implementation("io.ktor:ktor-server-cio:3.6.3")
    implementation("io.ktor:ktor-server-websockets:3.6.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("io.ktor:ktor-server-test-host:3.6.3")
    testImplementation("io.ktor:ktor-client-websockets:3.6.3")
}
