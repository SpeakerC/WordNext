import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val signingDirectory = providers.environmentVariable("WORDNEXT_SIGNING_DIR")
    .map { file(it) }
    .getOrElse(file(System.getProperty("user.home")).resolve(".wordnext-signing"))
val releaseProperties = Properties()
val releasePropertiesFile = signingDirectory.resolve("release.properties")
if (releasePropertiesFile.isFile) {
    releasePropertiesFile.inputStream().use { releaseProperties.load(it) }
}
val releasePassword = providers.environmentVariable("WORDNEXT_RELEASE_STORE_PASSWORD")
    .orElse(providers.provider { releaseProperties.getProperty("storePassword") })

android {
    namespace = "com.wordnext.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.wordnext.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "0.1.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    androidResources { noCompress += "ogg" }
    signingConfigs {
        getByName("debug") {
            storeFile = signingDirectory.resolve("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            storeFile = signingDirectory.resolve("release.p12")
            storeType = "PKCS12"
            storePassword = releasePassword.orNull
            keyAlias = "wordnext-release"
            keyPassword = releasePassword.orNull
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["appLabel"] = "WordNext Debug"
        }
        release {
            signingConfig = signingConfigs.getByName("release")
            manifestPlaceholders["appLabel"] = "WordNext"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
