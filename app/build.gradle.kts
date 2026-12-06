plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.example.autoinstaller"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.example.autoinstaller"
        minSdk = 30; targetSdk = 34; versionCode = 1; versionName = "1.0"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    signingConfigs {
        // Stable debug key: repo-te app/debug.keystore thakle seta use hobe (update install-er jonno dorkar)
        if (file("debug.keystore").exists()) getByName("debug") {
            storeFile = file("debug.keystore"); storePassword = "android"
            keyAlias = "androiddebugkey"; keyPassword = "android"
        }
        // Release key: CI-te env var theke ashe
        System.getenv("KEYSTORE_PATH")?.let { ks ->
            create("release") {
                storeFile = file(ks); storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS"); keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (System.getenv("KEYSTORE_PATH") != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    packaging { resources.excludes += "META-INF/**" }
}
dependencies {
    implementation("androidx.work:work-runtime:2.9.1")
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1") // JitPack; latest tag check korun
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.81")
}

// libadb-android bcprov-jdk15to18 ane, amader bcprov-jdk18on-er shathe duplicate hoy; ekta-i rakhi
configurations.all { exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18") }

