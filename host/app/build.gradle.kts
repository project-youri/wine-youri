plugins { id("com.android.application") }

android {
    namespace = "org.projectyouri.winehost"
    compileSdk = 34
    ndkVersion = "27.3.13750724"
    defaultConfig {
        applicationId = "org.projectyouri.winehost"
        minSdk = 26
        // targetSdk 28: Wine must exec wineserver/wine from app storage (blocked from 29 on). Test host only.
        targetSdk = 28
        versionCode = 1
        versionName = "0.1"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    // fixed debug key (public, test app only) so every CI build installs over the previous one
    signingConfigs {
        getByName("debug") {
            storeFile = file("winehost-debug.keystore")
            storePassword = "android"; keyAlias = "winehost"; keyPassword = "android"
        }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

dependencies {
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.core:core:1.13.1")
}
