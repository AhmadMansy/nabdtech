import java.util.Properties
plugins { alias(libs.plugins.android.app); alias(libs.plugins.compose.compiler) }
// Signing details stay out of git. Without keystore.properties a release is signed with this computer's debug key, which is fine for personal use.
val keys = Properties().apply { rootProject.file("keystore.properties").takeIf { it.exists() }?.reader()?.use { load(it) } }
android {
    namespace = "app.nabd.android"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { applicationId = "com.sanabelapps.nabdtech"; minSdk = 26; targetSdk = 36; versionCode = 5; versionName = "1.2.2" }
    signingConfigs { if (keys.isNotEmpty()) create("release") { storeFile = file(keys.getProperty("storeFile")); storePassword = keys.getProperty("storePassword"); keyAlias = keys.getProperty("keyAlias"); keyPassword = keys.getProperty("keyPassword") } }
    // The model engine only exists for 64-bit phones, so its other libraries would be dead weight on 32-bit ones
    packaging { jniLibs { excludes += setOf("lib/armeabi-v7a/libLiteRt*.so", "lib/armeabi-v7a/liblitert*.so") } }
    buildTypes {
        release {
            isMinifyEnabled = true; isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // The release build under another name, so it installs next to the real app and leaves its data alone
        create("preview") { initWith(getByName("release")); signingConfig = signingConfigs.getByName("debug"); applicationIdSuffix = ".preview"; matchingFallbacks += "release" }
    }
}
dependencies { implementation(project(":shared")); implementation(libs.activity); implementation(libs.work); implementation(libs.core); implementation(libs.litertlm) }
