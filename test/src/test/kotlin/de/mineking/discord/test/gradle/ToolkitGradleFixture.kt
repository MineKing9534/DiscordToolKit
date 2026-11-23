package de.mineking.discord.test.gradle

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

internal enum class ToolkitPluginMode {
    Enabled,
    Disabled,
    Absent,
}

internal class ToolkitGradleFixture(private val root: Path, private val mode: ToolkitPluginMode) {
    private val group = property("toolkit.test.library.group")
    private val version = property("toolkit.test.library.version")
    private val jvmTarget = property("toolkit.test.jvm.target")
    val compilerArtifactPath: String = artifactPath("compiler-plugin")

    fun prepare() {
        publish("core")
        if (mode != ToolkitPluginMode.Absent) {
            publish("extensions")
        }
        if (mode == ToolkitPluginMode.Enabled) {
            publish("compiler-plugin")
        }
        write("settings.gradle.kts", "rootProject.name = \"toolkit-compiler-fixture\"\n")
        write("runtime-classpath.txt", property("menu.test.classpath"))
        write("build.gradle.kts", buildScript())
        write("src/main/kotlin/Fixture.kt", source())
    }

    fun run(): BuildResult = GradleRunner.create()
        .withProjectDir(root.toFile())
        .withPluginClasspath()
        .withTestKitDir(File(property("toolkit.test.gradle.user.home")))
        .withGradleInstallation(File(property("toolkit.test.gradle.home")))
        .withArguments("runFixture", "--offline", "--console=plain", "--no-watch-fs", "--no-build-cache")
        .build()

    private fun artifactPath(artifact: String): String = "${group.replace('.', '/')}/$artifact/$version"

    private fun publish(artifact: String) {
        val jar = property("toolkit.test.artifacts").split(File.pathSeparator).map(::File).single {
            it.name.startsWith("$artifact-") && it.extension == "jar"
        }
        val directory = root.resolve("repo/${artifactPath(artifact)}")
        Files.createDirectories(directory)
        Files.copy(jar.toPath(), directory.resolve("$artifact-$version.jar"))
        write(
            "repo/${artifactPath(artifact)}/$artifact-$version.pom",
            """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>$group</groupId>
                <artifactId>$artifact</artifactId>
                <version>$version</version>
            </project>
            """.trimIndent(),
        )
    }

    private fun buildScript(): String {
        val plugin = if (mode == ToolkitPluginMode.Absent) "org.jetbrains.kotlin.jvm" else group
        val configuration = when (mode) {
            ToolkitPluginMode.Enabled -> "discordToolKit { core { stateReferences = true }; extensions() }"
            ToolkitPluginMode.Disabled -> "discordToolKit { extensions() }"
            ToolkitPluginMode.Absent -> ""
        }
        val core = if (mode == ToolkitPluginMode.Absent) "implementation(\"$group:core:$version\")" else ""
        return """
            import java.io.File
            import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

            plugins { id("$plugin") }
            repositories {
                maven { url = uri("repo"); content { includeGroup("$group") } }
                mavenCentral { content { excludeGroup("$group") } }
            }
            extensions.configure<KotlinJvmProjectExtension> { jvmToolchain($jvmTarget) }
            $configuration
            dependencies {
                implementation(files(file("runtime-classpath.txt").readText().split(File.pathSeparator)))
                $core
            }
            ${verificationTask()}
            tasks.register<JavaExec>("runFixture") {
                dependsOn("classes", "verifyToolkitConfiguration")
                classpath = project.extensions.getByType<SourceSetContainer>()["main"].runtimeClasspath
                mainClass.set("FixtureKt")
                javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of($jvmTarget)) })
            }
        """.trimIndent()
    }

    private fun verificationTask(): String = """
        tasks.register("verifyToolkitConfiguration") {
            doLast {
                check(!pluginManager.hasPlugin("com.google.devtools.ksp"))
                check(configurations.flatMap { it.dependencies }.none {
                    it.group == "$group" && it.name == "localization"
                })
                check(configurations.getByName("implementation").dependencies.any {
                    it.group == "$group" && it.name == "core" && it.version == "$version"
                } == ${mode != ToolkitPluginMode.Disabled})
                check(configurations.getByName("implementation").dependencies.any {
                    it.group == "$group" && it.name == "extensions" && it.version == "$version"
                } == ${mode != ToolkitPluginMode.Absent})
                check(pluginManager.hasPlugin("$group") == ${mode != ToolkitPluginMode.Absent})
                check((project.extensions.findByName("discordToolKit") != null) == ${mode != ToolkitPluginMode.Absent})
                ${compilerResolutionCheck()}
            }
        }
    """.trimIndent()

    private fun compilerResolutionCheck(): String = if (mode == ToolkitPluginMode.Enabled) {
        """
        check(configurations.getByName("kotlinCompilerPluginClasspathMain").files.any {
            it.name == "compiler-plugin-$version.jar"
        })
        """.trimIndent()
    } else {
        // Also reject declarations: a shared offline cache must not hide accidental compiler resolution.
        """
        check(configurations.flatMap { it.allDependencies }.none {
            it.group == "$group" && it.name == "compiler-plugin"
        })
        """.trimIndent()
    }

    private fun source(): String {
        val operations = if (mode == ToolkitPluginMode.Enabled) {
            """
            check(count.ref === cell)
            check(count.ref.key === cell.key)
            count.ref.value = 5
            check(count == 5)
            """.trimIndent()
        } else {
            """
            count = 3
            check(cell.value == 3)
            val handle: MutableState<Int> = cell
            check(handle === cell)
            handle.value = 5
            check(count == 5)
            """.trimIndent()
        }
        return """
            import de.mineking.discord.menu.state.MutableState
            import de.mineking.discord.menu.state.StateKey
            import de.mineking.discord.menu.state.ref
            import de.mineking.discord.menu.runtime.MenuContext
            import de.mineking.discord.menu.runtime.MenuRuntime
            import de.mineking.discord.menu.action
            import de.mineking.discord.menu.components.text
            import de.mineking.discord.menu.message.components.actionRow
            import de.mineking.discord.menu.message.components.button
            import kotlinx.coroutines.runBlocking
            import net.dv8tion.jda.api.JDA
            import java.lang.reflect.Proxy

            private class Cell : MutableState<Int> {
                override val key = StateKey(0, "cell")
                override var value: Int = 0
            }

            fun main() = runBlocking {
                val runtime = MenuRuntime()
                val menu = runtime.registerMessageMenu("fixture") {
                    val cell = Cell()
                    var count by cell
                    check(count == 0)
                    $operations
                    text("Ready")
                    val noop = action("noop") {}
                    actionRow { button(noop, "Ready") }
                }
                val jda = Proxy.newProxyInstance(
                    JDA::class.java.classLoader,
                    arrayOf(JDA::class.java),
                ) { proxy, method, args ->
                    when (method.name) {
                        "toString" -> "Fixture JDA"
                        "hashCode" -> System.identityHashCode(proxy)
                        "equals" -> proxy === args?.firstOrNull()
                        else -> null
                    }
                } as JDA
                runtime.create(menu, MenuContext(null, jda))
                println("toolkit-fixture-ok")
            }
        """.trimIndent()
    }

    private fun write(path: String, content: String) {
        val file = root.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    private fun property(name: String): String = checkNotNull(System.getProperty(name)) { "Missing test system property: $name" }
}
