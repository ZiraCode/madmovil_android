import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Release signing: secrets never touch the repository.
// They are read from environment variables (<APP>_STORE_FILE, ...) and, if
// missing, from the keystore.properties file at the project root (already in
// .gitignore). Rename the prefix together with the app. If any value is
// missing, the release is built unsigned, so the project never breaks.
val signingEnvPrefix = "MADMOVIL"

val signingProperties = Properties()
val signingPropertiesFile = rootProject.file("keystore.properties")
if (signingPropertiesFile.exists()) {
    signingPropertiesFile.inputStream().use { signingProperties.load(it) }
}

fun signingValue(envName: String, property: String): String? =
    System.getenv("${signingEnvPrefix}_$envName")?.takeIf { it.isNotBlank() }
        ?: signingProperties.getProperty(property)?.takeIf { it.isNotBlank() }

android {
    // Rename namespace and applicationId with the new app:
    // com.ziracode.<app> (also the package folder and the "package" line).
    namespace = "com.ziracode.madmovil"
    compileSdk = 36

    // Signing data; if any value is missing, the release is built unsigned.
    val releaseStoreFile = signingValue("STORE_FILE", "storeFile")?.let { rootProject.file(it) }
    val releaseStorePassword = signingValue("STORE_PASSWORD", "storePassword")
    val releaseKeyAlias = signingValue("KEY_ALIAS", "keyAlias")
    val releaseKeyPassword = signingValue("KEY_PASSWORD", "keyPassword")

    if (releaseStoreFile != null && releaseStorePassword != null &&
        releaseKeyAlias != null && releaseKeyPassword != null
    ) {
        signingConfigs {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    defaultConfig {
        applicationId = "com.ziracode.madmovil"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        // java.time (ISO instants, Europe/Madrid) on Android 7: desugared.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // 1.17: NotificationCompat.setRequestPromotedOngoing (Android 16 Live Updates) on compileSdk 36
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    // Closed list of dependencies: justify each new one and check the
    // merged manifest after adding it (no tracking, no Play Services).
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("com.squareup.okhttp3:okhttp:5.1.0")
    // WebView message listener for the Turnstile page (creating the sync vault, M5)
    implementation("androidx.webkit:webkit:1.18.0")
    // Maps (M4): vector tiles from our own PMTiles on tiles.madmovil.es, no key, no Google.
    // OpenGL ES build: works on every device (the default artifact is Vulkan,
    // weak or missing on some Android 7-8 phones and on emulators).
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.0")

    // JVM unit tests
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.1.0")

    // Smoke tests on the emulator: ./gradlew connectedDebugAndroidTest
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
}
