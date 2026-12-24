plugins {
    alias(libs.plugins.kmp); alias(libs.plugins.android.kmp); alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler); alias(libs.plugins.serialization)
}
kotlin {
    jvm()
    android {
        namespace = "app.nabd.shared"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 26
        androidResources { enable = true }
    }
    sourceSets {
        commonMain.dependencies {
            api(compose.runtime); api(compose.foundation); api(compose.material3); api(compose.ui)
            implementation(compose.components.resources)
            implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
            implementation(libs.ktor.core); implementation(libs.ktor.okhttp)
            implementation(libs.coil.compose); implementation(libs.coil.ktor)
            implementation(libs.ksoup); implementation(libs.serialization); api(libs.coroutines)
        }
        androidMain.dependencies { implementation(libs.activity); implementation(libs.core) }
        jvmTest.dependencies { implementation(kotlin("test")); implementation(compose.desktop.currentOs); implementation(libs.coroutines.swing) }
    }
}
compose.resources { packageOfResClass = "app.nabd.res" }
