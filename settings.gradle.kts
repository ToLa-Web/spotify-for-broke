rootProject.name = "sonora"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(
    ":shared:core",
    ":shared:ui",
    ":androidApp",
    ":desktopApp",
    ":backend",
)
