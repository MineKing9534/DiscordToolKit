pluginManagement {
    includeBuild("gradle-plugin") {
        name = "discord-toolkit-gradle-plugin"
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
rootProject.name = "DiscordToolKit"

include(":core")
include(":extensions")

include(":localization")
include(":localization:processor")
include(":compiler-plugin")

include(":test")
