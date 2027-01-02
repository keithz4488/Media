import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Signing comes from local.properties on a desktop, or KEYSTORE_* env vars in CI.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun setting(prop: String, env: String): String? =
    (localProps.getProperty(prop) ?: System.getenv(env))?.takeIf { it.isNotBlank() }

val keystorePath = setting("keystore.path", "KEYSTORE_PATH")
val keystorePassword = setting("keystore.password", "KEYSTORE_PASSWORD")
val signingKeyAlias = setting("key.alias", "KEY_ALIAS")
val signingKeyPassword = setting("key.password", "KEY_PASSWORD")
val signingConfigured =
    listOf(keystorePath, keystorePassword, signingKeyAlias, signingKeyPassword).all { it != null }

android {
    namespace = "com.kzaller.parlor"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.kzaller.parlor"
        minSdk = 28
        targetSdk = 35
        // Android refuses to install an older versionCode over a newer one, so CI feeds its run number.
        versionCode = 1 + ((System.getenv("BUILD_NUMBER") ?: "0").toIntOrNull() ?: 0)
        versionName = "1.0"
    }

    signingConfigs {
        if (signingConfigured) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signingConfigured) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.coil.video)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.okhttp)
    implementation(libs.okhttp)
    implementation(libs.haze)
    // Only its message packing is used, so its networking dependencies stay out.
    implementation(libs.mms) { isTransitive = false }
    implementation(libs.swipe)
    implementation(libs.konfetti)
    implementation(libs.telephoto)
    implementation(libs.androidx.emoji2.emojipicker)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
