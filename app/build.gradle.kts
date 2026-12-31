import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val secretProps = Properties().apply {
    listOf("local.properties", "secrets.properties").forEach { fileName ->
        val f = rootProject.file(fileName)
        if (f.exists()) {
            f.inputStream().use { load(it) }
        }
    }
}

fun secretValue(propKey: String, envKey: String): String {
    val raw = secretProps.getProperty(propKey) ?: System.getenv(envKey) ?: ""
    return raw.trim().replace("\\", "\\\\").replace("\"", "\\\"")
}

android {
    namespace = "com.zhhach.mediaplus"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.zhhach.mediaplus"
        minSdk = 28
        targetSdk = 37
        versionCode = 10
        versionName = "1.9"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "PGYER_API_KEY", "\"${secretValue("pgyer.apiKey", "PGYER_API_KEY")}\"")
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    flavorDimensions += "edition"
    productFlavors {
        create("phone") {
            dimension = "edition"
            buildConfigField("boolean", "IS_TV_EDITION", "false")
            buildConfigField("String", "PGYER_APP_KEY", "\"${secretValue("pgyer.appKey", "PGYER_APP_KEY")}\"")
        }
        create("tv") {
            dimension = "edition"
            applicationIdSuffix = ".tv"
            buildConfigField("boolean", "IS_TV_EDITION", "true")
            buildConfigField("String", "PGYER_APP_KEY", "\"${secretValue("pgyer.tvAppKey", "PGYER_TV_APP_KEY")}\"")
        }
    }

    val releaseStoreFilePath = secretValue("signing.storeFile", "SIGNING_STORE_FILE")
    val hasCustomReleaseKeystore = releaseStoreFilePath.isNotBlank() && file(releaseStoreFilePath).exists()

    signingConfigs {
        if (hasCustomReleaseKeystore) {
            create("release") {
                storeFile = file(releaseStoreFilePath)
                storePassword = secretValue("signing.storePassword", "SIGNING_STORE_PASSWORD")
                keyAlias = secretValue("signing.keyAlias", "SIGNING_KEY_ALIAS")
                keyPassword = secretValue("signing.keyPassword", "SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (hasCustomReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.ui)

    implementation(libs.libtorrent4j)
    implementation(libs.libtorrent4j.android.arm64)
    implementation(libs.libtorrent4j.android.arm)
    implementation(libs.libtorrent4j.android.x8664)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
