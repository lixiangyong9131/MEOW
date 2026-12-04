import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
}

val osName = System.getProperty("os.name").lowercase()
val osArch = System.getProperty("os.arch").lowercase()
val bytedecoClassifier = when {
    osName.contains("mac") && (osArch.contains("aarch64") || osArch.contains("arm64")) -> "macosx-arm64"
    osName.contains("mac") -> "macosx-x86_64"
    osName.contains("win") -> "windows-x86_64"
    else -> "linux-x86_64"
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:domain"))
    implementation(project(":core:network-jvm"))
    implementation(project(":core:catalog-jvm"))

    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.kotlinx.coroutines.core)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.okhttp.dnsoverhttps)
    implementation(libs.nanohttpd)

    implementation("org.bytedeco:javacv:1.5.11") {
        isTransitive = false
    }
    implementation("org.bytedeco:javacpp:1.5.11")
    implementation("org.bytedeco:javacpp:1.5.11:$bytedecoClassifier")
    implementation("org.bytedeco:ffmpeg:7.1-1.5.11")
    implementation("org.bytedeco:ffmpeg:7.1-1.5.11:$bytedecoClassifier")

    testImplementation(libs.junit)
}

compose.desktop {
    application {
        mainClass = "com.shieldstream.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Exe)
            packageName = "MEOW"
            packageVersion = "1.0.14"
            macOS {
                bundleID = "com.shieldstream.desktop"
                iconFile.set(project.file("src/main/resources/meow_logo.icns"))
            }
            windows {
                menuGroup = "MEOW"
                upgradeUuid = "b9e2b3c4-7c4a-4b11-9d2a-8f0c3a5e6d14"
                iconFile.set(project.file("src/main/resources/meow_logo.ico"))
                perUserInstall = true
                dirChooser = true
                shortcut = true
                menu = true
            }
        }
    }
}
