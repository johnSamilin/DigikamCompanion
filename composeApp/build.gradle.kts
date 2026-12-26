import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

tasks.withType<AbstractJPackageTask>().configureEach {
    if (targetFormat == TargetFormat.Deb) {
        freeArgs.addAll("--linux-package-deps", "zenity,x11-xserver-utils")
    }
}

kotlin {
    jvmToolchain(17)
    jvm("desktop")

    sourceSets {
        commonMain.dependencies {
            implementation(compose.foundation)
            implementation(compose.material)
            implementation(libs.coroutines.core)
        }
        val desktopMain by getting
        desktopMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.coroutines.swing)
            implementation(libs.sqlite)
        }
        val desktopTest by getting
        desktopTest.dependencies {
            implementation(kotlin("test-junit"))
        }
    }
}

compose.desktop.application {
    mainClass = "ru.example.ninexfifteen.MainKt"
    nativeDistributions {
        targetFormats(TargetFormat.Deb)
        packageName = "9x15"
        packageVersion = rootProject.version.toString()
        description = "Browse your digiKam photo library"
        vendor = "9x15"
        modules("java.sql", "java.prefs", "jdk.unsupported")
        linux {
            packageName = "ninexfifteen"
            appRelease = providers.gradleProperty("debRelease").orElse("1").get()
            shortcut = true
        }
    }
}
