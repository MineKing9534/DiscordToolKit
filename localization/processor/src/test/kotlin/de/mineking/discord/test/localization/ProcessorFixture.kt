package de.mineking.discord.test.localization

import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import kotlin.test.assertTrue

internal class ProcessorFixture(val root: Path) {
    private val classpath = checkNotNull(System.getProperty("menu.test.classpath"))
        .split(File.pathSeparator).joinToString(",") { "\"${it.replace("\\", "\\\\").replace("\"", "\\\"")}\"" }

    fun configure(basePackage: String? = null, locales: String = "en-US") {
        val baseOption = basePackage?.let { "arg(\"discord.localization.basePackage\", \"$it\")" }.orEmpty()
        write("settings.gradle.kts", "rootProject.name = \"localization-processor\"\n")
        write(
            "build.gradle.kts",
            """
            plugins { kotlin("jvm"); id("com.google.devtools.ksp") }
            repositories { mavenCentral() }
            dependencies { implementation(files($classpath)); ksp(files($classpath)) }
            kotlin { jvmToolchain(${System.getProperty("toolkit.test.jvm.target")}) }
            ksp {
                arg("discord.localization.directory", layout.projectDirectory.dir("localization").asFile.absolutePath)
                arg("discord.localization.locales", "$locales")
                $baseOption
            }
            """.trimIndent(),
        )
    }

    fun loaderProject() {
        Files.writeString(root.resolve("settings.gradle.kts"), "\ninclude(\":loader\")\n", APPEND)
        write(
            "loader/build.gradle.kts",
            """
            plugins { kotlin("jvm") }
            repositories { mavenCentral() }
            dependencies { implementation(files($classpath)) }
            kotlin { jvmToolchain(${System.getProperty("toolkit.test.jvm.target")}) }
            """.trimIndent(),
        )
    }

    fun bundle(pkg: String, name: String, namespace: String, annotation: String = "@LocalizationBundle") {
        write(
            "src/main/kotlin/${pkg.replace('.', '/')}/$name.kt",
            """
            package $pkg
            import de.mineking.discord.localization.LocalizationBundle
            $annotation interface $name { fun message(): String }
            """.trimIndent(),
        )
        write("localization/en-US/${namespace.replace('.', '/')}.yml", "message: Hello\n")
    }

    fun assertNamespace(pkg: String, name: String, namespace: String) {
        val source = root.resolve("build/generated/ksp/main/kotlin/${pkg.replace('.', '/')}/${name}_Localization.kt")
        assertTrue(Files.readString(source).contains("namespace = \"$namespace\""))
    }

    fun runner(): GradleRunner = GradleRunner.create()
        .withProjectDir(root.toFile())
        .withPluginClasspath(checkNotNull(System.getProperty("toolkit.test.gradle.plugins")).split(File.pathSeparator).map(::File))
        .withTestKitDir(File(checkNotNull(System.getProperty("toolkit.test.gradle.user.home"))))
        .withGradleInstallation(File(checkNotNull(System.getProperty("toolkit.test.gradle.home"))))
        .withArguments("compileKotlin", "--offline", "--console=plain", "--no-watch-fs")

    fun write(path: String, content: String) {
        val file = root.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }
}

internal fun withProcessorFixture(block: ProcessorFixture.() -> Unit) {
    val root = Files.createTempDirectory("localization-processor-test")
    try {
        ProcessorFixture(root).block()
    } finally {
        root.toFile().deleteRecursively()
    }
}
