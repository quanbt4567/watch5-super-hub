import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Load fixed release keystore credentials from android-app/keystore.properties
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.watch5.hub"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.watch5.hub"
        minSdk = 26
        targetSdk = 35
        versionCode = 24
        versionName = "2.6.11"
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file("keystore/release-key.jks")
            storePassword = keystoreProps.getProperty("storePassword", "RedmiWatchHub2026")
            keyAlias = keystoreProps.getProperty("keyAlias", "watch5hub")
            keyPassword = keystoreProps.getProperty("keyPassword", "RedmiWatchHub2026")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        viewBinding = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.media:media:1.7.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
