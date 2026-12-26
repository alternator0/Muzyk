import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    id("org.jetbrains.compose") version "1.13.0"
}

group = "pl.muzyk.app"
version = "1.0.0"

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
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")

    testImplementation("junit:junit:4.13.2")
}

compose.desktop {
    application {
        mainClass = "pl.muzyk.app.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Muzyk"
            packageVersion = "1.0.0"
            description = "Nauka gry na pianinie z nut"
            vendor = "Konrad Fraczek"
            copyright = "Copyright (c) 2026 Konrad Fraczek"

            modules(
                "java.desktop",
                "java.xml",
                "java.logging",
                "java.management",
                "java.naming",
                "java.prefs",
                "jdk.accessibility",
                "jdk.charsets",
                "jdk.crypto.ec",
                "jdk.localedata",
                "jdk.unsupported"
            )

            windows {
                menu = true
                shortcut = true
                menuGroup = "Muzyk"
                perUserInstall = true
                dirChooser = true
                upgradeUuid = "9a4c6e71-8c3d-4f5a-b2d1-7e3a9f8c4d12"
                iconFile.set(project.file("src/main/resources/icon.ico"))
            }

            linux {
                packageName = "muzyk"
                debMaintainer = "konrad.fraczek@protonmail.com"
                menuGroup = "AudioVideo;Music;Education;"
                appCategory = "sound"
                shortcut = true
                iconFile.set(project.file("src/main/resources/icon.png"))
            }
        }
    }
}
