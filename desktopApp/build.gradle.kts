import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":shared:core"))
    implementation(project(":shared:ui"))

    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.jaudiotagger)
    implementation(libs.mp3spi)
    implementation(libs.jflac.codec)
    implementation(libs.vorbisspi)

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
}

compose.desktop {
    application {
        mainClass = "com.sonora.music.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Sonora"
            packageVersion = "1.0.0"
            description = "Sonora Personal Music Player"
            vendor = "Sonora Audio"
            copyright = "Copyright (c) 2026 Sonora Audio"

            modules(
                "java.sql",
                "java.naming",
                "java.desktop",
                "java.net.http",
                "java.logging",
                "jdk.crypto.ec",
                "jdk.unsupported",
            )

            windows {
                menu = true
                menuGroup = "Sonora"
                shortcut = true
                perUserInstall = true
                upgradeUuid = "9D6E7B42-81A1-4F7D-A93E-6F21E88B5C14"
                iconFile.set(project.file("src/main/resources/sonora.ico"))
            }
        }
    }
}
