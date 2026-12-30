plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.mdfpva.asl"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.mdfpva.asl"
        minSdk = 26
        targetSdk = 36
        versionCode = 13
        versionName = "0.6.2"
        // AndroidX also ships other ABIs, but only arm64 has the complete runtime.
        ndk { abiFilters += "arm64-v8a" }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // "standard" is the full F-Droid/GitHub build (optional all-files access
    // and APK handoff). "play" omits Google Play restricted permissions and
    // disables those two optional features.
    flavorDimensions += "distribution"
    productFlavors {
        create("standard") {
            dimension = "distribution"
        }
        create("play") {
            dimension = "distribution"
        }
    }

    val releaseStoreFile = providers.environmentVariable("ANDROID_KEYSTORE_FILE").orNull
    val releaseStorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
    val releaseKeyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
    val releaseKeyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
    val hasReleaseSigning = listOf(
        releaseStoreFile,
        releaseStorePassword,
        releaseKeyAlias,
        releaseKeyPassword,
    ).all { !it.isNullOrBlank() }

    val releaseSigning = if (hasReleaseSigning) {
        signingConfigs.create("release") {
            storeFile = file(requireNotNull(releaseStoreFile))
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
        }
    } else {
        null
    }

    buildTypes {
        debug {
            // Keep test installs and their private Linux data separate from releases.
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
            // GitHub releases must be signed with a persistent key provided
            // through environment variables/CI secrets.
            // F-Droid ignores this configuration and signs its own APK.
            if (releaseSigning != null) {
                signingConfig = releaseSigning
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        create("preview") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            // Reuse the local test installation and its distributions for store captures.
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        // Required to extract proot/loader/lib*.so from the APK into
        // nativeLibraryDir (a read-only, executable directory). On Android 10+,
        // files in filesDir cannot be executed (W^X).
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("preview").withFlavor("distribution" to "standard")) { variant ->
        variant.enable = false
    }
}

val generatedNativeDir = layout.buildDirectory.dir("generated/native").get().asFile

val buildNativeLibs = tasks.register<Exec>("buildNativeLibs") {
    group = "build"
    description = "Builds bundled native libraries and shims from checked-in sources."
    inputs.dir(file("src/main/cpp"))
    inputs.dir(file("../third_party"))
    inputs.file(file("../scripts/build-native-libs.sh"))
    outputs.dir(generatedNativeDir)
    workingDir = rootProject.projectDir
    executable = "bash"
    args = listOf(file("../scripts/build-native-libs.sh").absolutePath)
    environment("ASL_NATIVE_OUT", generatedNativeDir.absolutePath)
    environment("ASL_JAVA_HOME", System.getProperty("java.home").orEmpty())
    // ANDROID_HOME/ANDROID_NDK* are inherited for NDK discovery on CI/F-Droid.
}

val privacyAssets = layout.buildDirectory.dir("generated/privacy").get().asFile
val packagePrivacyPolicy = tasks.register<Sync>("packagePrivacyPolicy") {
    from(rootProject.file("docs/PRIVACY.md"))
    into(privacyAssets)
}

android.sourceSets.getByName("main") {
    jniLibs.directories.add(File(generatedNativeDir, "jniLibs").absolutePath)
    assets.directories.add(File(generatedNativeDir, "assets").absolutePath)
    assets.directories.add(privacyAssets.absolutePath)
}

tasks.named("preBuild").configure {
    dependsOn(buildNativeLibs, packagePrivacyPolicy)
}
tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("Assets")) {
        dependsOn(packagePrivacyPolicy)
    }
    if (name.startsWith("merge") && (name.endsWith("JniLibFolders") || name.endsWith("Assets"))) {
        dependsOn(buildNativeLibs)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.documentfile)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.apache.commons.compress)
    implementation(libs.tukaani.xz)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
}
