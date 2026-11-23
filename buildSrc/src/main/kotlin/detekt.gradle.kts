import dev.detekt.gradle.Detekt
import dev.detekt.gradle.extensions.FailOnSeverity

plugins {
    id("dev.detekt")
}

val catalog = rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs")
dependencies {
    add("detektPlugins", catalog.findLibrary("detekt-ktlint").get())
}

val toolkitRoot = rootProject.layout.projectDirectory.dir(providers.gradleProperty("toolkitRoot").getOrElse("."))

detekt {
    buildUponDefaultConfig = true
    config.setFrom(toolkitRoot.file("config/detekt/detekt.yml"))
    basePath = toolkitRoot
    failOnSeverity = FailOnSeverity.Warning
    ignoreFailures = false
}

tasks.withType<Detekt>().configureEach {
    exclude("**/build/**", "**/generated/**")
    exclude { it.file.toPath().startsWith(layout.buildDirectory.get().asFile.toPath()) }
    reports {
        html.required = true
        sarif.required = true
        checkstyle.required = false
        markdown.required = false
    }
}

tasks.named("check") {
    dependsOn("detektMain", "detektTest")
}
