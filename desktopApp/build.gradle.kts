import org.jetbrains.compose.desktop.application.dsl.TargetFormat
plugins { alias(libs.plugins.kjvm); alias(libs.plugins.compose); alias(libs.plugins.compose.compiler) }
dependencies { implementation(project(":shared")); implementation(compose.desktop.currentOs); implementation(libs.coroutines.swing); implementation(libs.jna) }
// One version for every platform: the Android one
val appVersion = Regex("versionName = \"([^\"]+)\"").find(rootProject.file("androidApp/build.gradle.kts").readText())!!.groupValues[1]
compose.desktop { application {
    mainClass = "app.nabd.desktop.MainKt"
    nativeDistributions {
        targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
        packageName = "NabdTech"; packageVersion = appVersion; vendor = "SanabelApps"; description = "Tech and AI news reader"
        modules("java.naming", "jdk.unsupported")
        windows {
            iconFile.set(file("icons/nabd.ico")); menu = true; menuGroup = "NabdTech"; shortcut = true; perUserInstall = true
            // Never change this. It is how Windows knows a newer installer replaces the older version.
            upgradeUuid = "7d0c2f0e-5b1a-4c39-9a5e-3f6b8e21c4d7"
        }
        macOS { iconFile.set(file("icons/nabd.icns")); bundleID = "com.sanabelapps.nabdtech" }
        linux { iconFile.set(file("icons/nabd.png")) }
    }
} }
