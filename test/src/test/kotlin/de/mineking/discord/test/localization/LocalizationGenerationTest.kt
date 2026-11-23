package de.mineking.discord.test.localization

import de.mineking.discord.localization.runtime.TranslationManager
import de.mineking.discord.localization.source.yaml.YamlCatalogLoader
import de.mineking.discord.test.localization.fixtures.codegen.Names
import de.mineking.discord.test.localization.fixtures.codegen.`object`
import net.dv8tion.jda.api.interactions.DiscordLocale
import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalizationGenerationTest {
    // KotlinPoetGenerationTest
    @Test
    fun `generated APIs escape keywords and avoid captured context and collection function collisions`() {
        val translations = TranslationManager(DiscordLocale.ENGLISH_US, YamlCatalogLoader.resources())
        val names = translations.bind<Names>(DiscordLocale.ENGLISH_US) { `object` { "Shared" } }
        assertEquals("Ada", names.`when`(`is` = "Ada"))
        assertEquals("Context/Package", names.context(localizationContext = "Context", kotlin = "Package"))
        assertEquals("Value", names.mapOf("Value"))
        assertEquals("First/Second", names.aliases("First", "Second"))
        assertEquals("Shared", names.`object`)
        assertEquals("Shared", names.shared())
    }

    // LocalizationProcessorTest
    @Test
    fun `KSP requires every configured locale to contain every bundle`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture", locales = "en-US,de")
        localizationProcessorBundle(root, "fixture.test", "Text", "test.text")
        val result = localizationProcessorRunner(root).buildAndFail()
        assertTrue(result.output.contains("Missing bundle 'test.text' for de"), result.output.takeLast(6000))
    }

    @Test
    fun `KSP reports syntax errors alongside other message and locale errors without generating bundle`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture", locales = "en-US,de,fr")
        localizationProcessorWrite(
            root,
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.LocalizationBundle
            class Subject { val name = "Ada" }
            @LocalizationBundle interface Text {
                fun broken(): String
                fun unknown(): String
                fun unused(name: String): String
                fun missing(): String
                fun property(user: Subject): String
                fun invalidProperty(user: Subject): String
            }
            """.trimIndent(),
        )
        localizationProcessorWrite(
            root,
            "localization/en-US/test/text.yml",
            "broken: '{bad'\nunknown: '{unknown}'\nunused: Plain\nproperty: '{user.name}'\ninvalidProperty: '{user.missing}'\n",
        )
        localizationProcessorWrite(root, "localization/de/test/text.yml", "broken: '{alsoBad'\nunknown: '{other}'\nunused: Plain\nproperty: '{user.name}'\n")
        // Discovery has always checked syntax even in locales outside the configured required set.
        localizationProcessorWrite(root, "localization/es-ES/test/text.yml", "broken: '{extraBad'\n")
        val result = localizationProcessorRunner(root).buildAndFail()
        for (expected in listOf(
            "'test.text.broken' for en-US", "'test.text.broken' for de", "'test.text.broken' for es-ES",
            "Unknown MF1 argument 'unknown'", "Unknown MF1 argument 'other'", "Unused function arguments",
            "missing 'test.text.missing'", "Missing bundle 'test.text' for fr",
            "Invalid property path 'user.missing'",
        )) {
            assertTrue(result.output.contains(expected), result.output.takeLast(10000))
        }
        assertTrue(!Files.exists(root.resolve("build/generated/ksp/main/kotlin/fixture/test/Text_Localization.kt")))
    }

    @Test
    fun `KSP rejects invalid property paths and incompatible leaf formatters`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture")
        val cases = linkedMapOf(
            "Missing" to "{user.missing}",
            "Private" to "{user.hidden}",
            "Protected" to "{user.protectedName}",
            "Internal" to "{user.internalName}",
            "NullableReceiver" to "{user.child.name}",
            "Method" to "{user.method()}",
            "Extension" to "{user.extension}",
            "ObjectLeaf" to "{user.stats, number}",
            "DirectObject" to "{user, plural, other {bad}}",
            "ObjectDate" to "{user.stats, date}",
            "EnumNumber" to "{user.tone, number}",
            "EnumDate" to "{user.tone, date}",
            "WrongNumber" to "{user.name, number}",
            "WrongDate" to "{user.count, date}",
            "UnknownRoot" to "{missing.name}",
        )
        val bundles = cases.entries.joinToString("\n") { (name, pattern) ->
            val namespace = name.replaceFirstChar { it.lowercaseChar() }
            localizationProcessorWrite(root, "localization/en-US/test/$namespace.yml", "message: '$pattern'\n")
            "@LocalizationBundle interface $name { fun message(user: Subject): String }"
        }
        localizationProcessorWrite(
            root,
            "src/main/kotlin/fixture/test/Bundles.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.LocalizationBundle
            class Subject {
                val name = "Ada"
                val count = 2
                private val hidden = "Private"
                protected val protectedName = "Protected"
                internal val internalName = "Internal"
                val nullable: String? = null
                val child: Subject? = null
                val items = listOf("Ada")
                val stats = Stats(2)
                val tone = Tone.FORMAL
                fun method() = "Not a property"
            }
            data class Stats(val count: Int)
            enum class Tone { FORMAL; override fun toString() = "overridden" }
            val Subject.extension: String get() = "Not a member"
            $bundles
            """.trimIndent(),
        )
        val result = localizationProcessorRunner(root).buildAndFail()
        for (name in cases.keys) {
            val namespace = name.replaceFirstChar { it.lowercaseChar() }
            assertTrue(result.output.contains("test.$namespace.message"), result.output.takeLast(6000))
        }
    }

    @Test
    fun `KSP treats Any arguments and terminal properties as dynamic values`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture")
        localizationProcessorWrite(
            root,
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.LocalizationBundle
            class Subject { val value: Any = 42 }
            @LocalizationBundle interface Text {
                fun number(value: Any): String
                fun plural(value: Any): String
                fun date(value: Any): String
                fun property(user: Subject): String
            }
            """.trimIndent(),
        )
        localizationProcessorWrite(
            root,
            "localization/en-US/test/text.yml",
            """
            number: '{value, number}'
            plural: '{value, plural, one {# item} other {# items}}'
            date: '{value, date}'
            property: '{user.value, number}'
            """.trimIndent(),
        )
        localizationProcessorRunner(root).build()
        val generated = Files.readString(root.resolve("build/generated/ksp/main/kotlin/fixture/test/Text_Localization.kt"))
        assertTrue(generated.contains("ArgumentType.Dynamic"), generated)
        assertTrue(generated.contains(".value"), generated)
    }

    @Test
    fun `KSP supports object and enum plain select and terminal property paths`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture")
        localizationProcessorWrite(
            root,
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.LocalizationBundle
            enum class Tone { FORMAL; override fun toString() = "overridden" }
            class Value { override fun toString() = "formal" }
            class Subject { val value = Value(); val tone = Tone.FORMAL }
            @LocalizationBundle interface Text {
                fun objectValue(value: Value): String
                fun enumValue(value: Tone): String
                fun properties(user: Subject): String
            }
            """.trimIndent(),
        )
        localizationProcessorWrite(
            root,
            "localization/en-US/test/text.yml",
            """
            objectValue: '{value} {value, select, formal {yes} other {no}}'
            enumValue: '{value} {value, select, FORMAL {yes} other {no}}'
            properties: '{user.value} {user.value, select, formal {yes} other {no}} {user.tone} {user.tone, select, FORMAL {yes} other {no}}'
            """.trimIndent(),
        )
        localizationProcessorRunner(root).build()
        val generated = Files.readString(root.resolve("build/generated/ksp/main/kotlin/fixture/test/Text_Localization.kt"))
        assertTrue(generated.contains("ArgumentType.Enum"), generated)
        assertTrue(generated.contains("ArgumentType.Object"), generated)
        assertTrue(generated.contains(".value"), generated)
        assertTrue(generated.contains(".tone"), generated)
    }

    @Test
    fun `KSP supports generic message groups and generic factories`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture")
        localizationProcessorWrite(
            root,
            "localization/en-US/test/text.yml",
            "group:\n  description: Details\n  echo: Echo {value}\nstructured:\n  description: Structured {value}\n",
        )
        localizationProcessorWrite(
            root,
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.*
            @LocalizationMessageGroup interface Group<T> {
                val details: T
                fun description(): String
                fun <R> echo(value: Map<String, R>): String
            }
            @LocalizationMessageGroup interface Structured<T : CharSequence> {
                val details: List<T>
                fun <R : CharSequence> description(value: Map<String, R>): String
            }
            @LocalizationBundle interface Text {
                fun <T> group(details: T): Group<T>
                fun <T : CharSequence> structured(details: List<T>): Structured<T>
            }
            """.trimIndent(),
        )
        localizationProcessorRunner(root).build()
        val generated = root.resolve("build/generated/ksp/main/kotlin/fixture/test/Text_Localization.kt")
        assertTrue(Files.readString(generated).contains("override fun <T> group(details: T): Group<T>"))
    }

    @Test
    fun `KSP rejects incompatible generic group parameters`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture")
        localizationProcessorWrite(root, "localization/en-US/test/text.yml", "group:\n  description: Details\n")
        localizationProcessorWrite(
            root,
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.*
            @LocalizationMessageGroup interface Group<T> { val details: List<T>; fun description(): String }
            @LocalizationBundle interface Text { fun group(details: List<String>): Group<Int> }
            """.trimIndent(),
        )
        val result = localizationProcessorRunner(root).buildAndFail()
        assertTrue(result.output.contains("does not match message group parameter 'details'"), result.output.takeLast(6000))
    }

    @Test
    fun `KSP allows unused Unit parameters in message group factories`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture")
        localizationProcessorWrite(root, "localization/en-US/test/text.yml", "block:\n  footer:\n    message: '{x}'\n")
        localizationProcessorWrite(
            root,
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.*
            @LocalizationMessageGroup interface Footer { val x: String; fun message(): String }
            @LocalizationMessageGroup interface Block<T> { val x: String; fun footer(ignored: T): Footer }
            @LocalizationBundle interface Text { val x: String; fun block(): Block<Unit> }
            """.trimIndent(),
        )
        localizationProcessorRunner(root).build()
    }

    @Test
    fun `KSP supplies missing Unit group properties automatically`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture")
        localizationProcessorWrite(root, "localization/en-US/test/text.yml", "test:\n  description: Ready\n  nested:\n    description: Ready\n")
        localizationProcessorWrite(
            root,
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.*
            @LocalizationMessageGroup interface Nested { val ignored: Unit; fun description(): String }
            @LocalizationMessageGroup interface Message<T> {
                val parameter: T
                fun description(): String
                fun nested(): Nested
            }
            @LocalizationBundle interface Text { fun test(): Message<Unit> }
            """.trimIndent(),
        )
        localizationProcessorRunner(root).build()
        val generated = root.resolve("build/generated/ksp/main/kotlin/fixture/test/Text_Localization.kt")
        assertTrue(Files.readString(generated).contains("{ kotlin.Unit }"))
    }

    @Test
    fun `KSP allows unused concrete and resolved generic Unit message parameters`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture")
        localizationProcessorWrite(root, "localization/en-US/test/text.yml", "direct: Ready\ngroup:\n  description: Ready\n")
        localizationProcessorWrite(
            root,
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.*
            @LocalizationMessageGroup interface Group<T> { fun description(parameter: T): String }
            @LocalizationBundle interface Text { fun direct(parameter: Unit): String; fun group(): Group<Unit> }
            """.trimIndent(),
        )
        localizationProcessorRunner(root).build()
    }

    @Test
    fun `KSP does not resolve nested group parameters from beyond the immediate parent`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture")
        localizationProcessorWrite(root, "localization/en-US/test/text.yml", "block:\n  footer:\n    message: '{x}'\n")
        localizationProcessorWrite(
            root,
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.*
            @LocalizationMessageGroup interface Footer { val x: String; fun message(): String }
            @LocalizationMessageGroup interface Block { fun footer(): Footer }
            @LocalizationBundle interface Text { val x: String; fun block(): Block }
            """.trimIndent(),
        )
        val result = localizationProcessorRunner(root).buildAndFail()
        assertTrue(result.output.contains("requires parameter 'x'"), result.output.takeLast(6000))
    }

    @Test
    fun `KSP infers full packages when basePackage is unset`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root)
        localizationProcessorBundle(root, "consumer.test.menu", "Test", "consumer.test.menu.test")
        localizationProcessorBundle(
            root,
            "consumer.test.menu",
            "Relative",
            "consumer.test.menu.extra.nested.bundle",
            "@LocalizationBundle(\"bundle\", \".extra.nested\")",
        )
        localizationProcessorRunner(root).build()
        localizationProcessorAssertNamespace(root, "consumer.test.menu", "Test", "consumer.test.menu.test")
        localizationProcessorAssertNamespace(root, "consumer.test.menu", "Relative", "consumer.test.menu.extra.nested.bundle")
    }

    @Test
    fun `KSP applies independent overrides and removes basePackage only from inferred package segments`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "consumer")
        localizationProcessorBundle(root, "consumer.test.menu", "Inferred", "test.menu.inferred")
        localizationProcessorBundle(root, "consumer", "AtBase", "atBase")
        localizationProcessorBundle(root, "consumerExtra.test.menu", "Boundary", "consumerExtra.test.menu.boundary")
        localizationProcessorBundle(root, "consumer.test.menu", "Rooted", "rooted", "@LocalizationBundle(`package` = \"\")")
        localizationProcessorBundle(
            root,
            "consumer.test.menu",
            "Explicit",
            "consumer.test.explicit.exact",
            "@LocalizationBundle(name = \"exact\", `package` = \"consumer.test.explicit\")",
        )
        val relativePackages = listOf(
            Triple("consumer.test.menu", "Relative", "test.menu.extra.bundle"),
            Triple("consumer", "RelativeAtBase", "extra.bundle"),
            Triple("consumerExtra.test.menu", "RelativeBoundary", "consumerExtra.test.menu.extra.bundle"),
        )
        for ((sourcePackage, type, namespace) in relativePackages) {
            localizationProcessorBundle(root, sourcePackage, type, namespace, "@LocalizationBundle(\"bundle\", \".extra\")")
        }
        localizationProcessorRunner(root).build()
        for ((sourcePackage, type, namespace) in relativePackages) {
            localizationProcessorAssertNamespace(root, sourcePackage, type, namespace)
        }
        localizationProcessorAssertNamespace(root, "consumer.test.menu", "Inferred", "test.menu.inferred")
        localizationProcessorAssertNamespace(root, "consumer", "AtBase", "atBase")
        localizationProcessorAssertNamespace(root, "consumerExtra.test.menu", "Boundary", "consumerExtra.test.menu.boundary")
        localizationProcessorAssertNamespace(root, "consumer.test.menu", "Rooted", "rooted")
        localizationProcessorAssertNamespace(root, "consumer.test.menu", "Explicit", "consumer.test.explicit.exact")
    }

    @Test
    fun `KSP rejects invalid bundle name and package overrides`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "consumer")
        Files.createDirectories(root.resolve("localization/en-US/test"))
        val annotations = listOf(
            "@LocalizationBundle(name = \"../escape\")",
            "@LocalizationBundle(name = \"bad.name\")",
            "@LocalizationBundle(name = \"\")",
            "@LocalizationBundle(`package` = \"../escape\")",
            "@LocalizationBundle(`package` = \".\")",
            "@LocalizationBundle(`package` = \"..invalid\")",
            "@LocalizationBundle(`package` = \".invalid.\")",
            "@LocalizationBundle(`package` = \".invalid..nested\")",
        )
        for ((index, annotation) in annotations.withIndex()) {
            localizationProcessorWrite(
                root,
                "src/main/kotlin/consumer/test/Invalid$index.kt",
                """
                package consumer.test
                import de.mineking.discord.localization.LocalizationBundle
                $annotation interface Invalid$index { fun message(): String }
                """.trimIndent(),
            )
        }
        val result = localizationProcessorRunner(root).buildAndFail()
        for (value in listOf(
            "bundle name '../escape'",
            "bundle name 'bad.name'",
            "bundle name ''",
            "bundle package '../escape'",
            "bundle package '.'",
            "bundle package '..invalid'",
            "bundle package '.invalid.'",
            "bundle package '.invalid..nested'",
        )) {
            assertTrue(result.output.contains(value), result.output.takeLast(6000))
        }
    }

    // LocalizationResourcePluginTest
    @Test
    fun `plugin explicitly packages the localization directory next to src`() = localizationResourcePluginProject { root ->
        localizationResourcePluginConfigure(root, "localization")
        localizationResourcePluginWrite(root, "localization/en-US/test/menus/counter.yml", "title: Counter\n")
        localizationResourcePluginWrite(root, "localization/notes.txt", "Not a catalog")
        localizationResourcePluginWrite(root, "src/main/resources/application.properties", "example=true\n")
        localizationResourcePluginRunResources(root)
        val resources = root.resolve("build/resources/main/localization")
        assertEquals("title: Counter\n", Files.readString(resources.resolve("en-US/test/menus/counter.yml")))
        assertEquals("en-US/test/menus/counter.yml\n", Files.readString(resources.resolve("catalog.index")))
        assertFalse(Files.exists(resources.resolve("notes.txt")))
        assertFalse(Files.exists(root.resolve("build/resources/test/localization/catalog.index")))
        assertEquals("example=true\n", Files.readString(root.resolve("build/resources/main/application.properties")))
    }

    @Test
    fun `custom catalog directory packages once and stale catalog indexes are updated`() = localizationResourcePluginProject { root ->
        localizationResourcePluginConfigure(root, "catalogs with spaces", "my.package")
        localizationResourcePluginWrite(root, "catalogs with spaces/en-US/test/old.yml", "title: Old\n")
        localizationResourcePluginRunResources(root)
        assertEquals("en-US/test/old.yml\n", Files.readString(root.resolve("build/resources/main/localization/catalog.index")))
        assertFalse(Files.exists(root.resolve("build/resources/test/localization/catalog.index")))
        Files.delete(root.resolve("catalogs with spaces/en-US/test/old.yml"))
        localizationResourcePluginWrite(root, "catalogs with spaces/en-US/test/new.yml", "title: New\n")
        localizationResourcePluginRunResources(root)
        assertFalse(Files.exists(root.resolve("build/generated/localization/main/localization/en-US/test/old.yml")))
        assertEquals("en-US/test/new.yml\n", Files.readString(root.resolve("build/resources/main/localization/catalog.index")))
        assertTrue(Files.exists(root.resolve("build/resources/main/localization/en-US/test/new.yml")))
    }

    private fun localizationResourcePluginConfigure(root: Path, main: String, basePackage: String = "") {
        Files.writeString(root.resolve("settings.gradle.kts"), "rootProject.name = \"localization-resources\"\n")
        val directories = """
            discordToolKit {
                localization {
                    loader {
                        directory = layout.projectDirectory.dir("$main")
                    }
                    resources {
                        directory = layout.projectDirectory.dir("$main")
                    }
                    basePackage = "$basePackage"
                }
            }
        """.trimIndent()
        Files.writeString(
            root.resolve("build.gradle.kts"),
            """
            import com.google.devtools.ksp.gradle.KspAATask
            plugins { id("${checkNotNull(System.getProperty("toolkit.test.library.group"))}") }
            $directories
            tasks.register("verifyCatalogConfiguration") {
                doLast {
                    val mainOptions = tasks.named<KspAATask>("kspKotlin").get().kspConfig.processorOptions.get()
                    val testOptions = tasks.named<KspAATask>("kspTestKotlin").get().kspConfig.processorOptions.get()
                    check(mainOptions["discord.localization.directory"] == layout.projectDirectory.dir("$main").asFile.absolutePath)
                    check(testOptions["discord.localization.directory"] == layout.projectDirectory.dir("$main").asFile.absolutePath)
                    check(mainOptions["discord.localization.locales"] == "en-US")
                    check(mainOptions["discord.localization.basePackage"] == "$basePackage")
                    check(testOptions["discord.localization.basePackage"] == "$basePackage")
                }
            }
            """.trimIndent(),
        )
    }

    private fun localizationResourcePluginRunResources(root: Path) {
        // Exercise packaging without compiling a consumer or resolving its published toolkit dependencies.
        GradleRunner.create()
            .withProjectDir(root.toFile())
            .withPluginClasspath()
            .withTestKitDir(File(checkNotNull(System.getProperty("toolkit.test.gradle.user.home"))))
            .withGradleInstallation(File(checkNotNull(System.getProperty("toolkit.test.gradle.home"))))
            .withArguments(
                "processResources",
                "processTestResources",
                "verifyCatalogConfiguration",
                "-x",
                "kspKotlin",
                "-x",
                "kspTestKotlin",
                "--offline",
                "--console=plain",
                "--no-watch-fs",
            )
            .build()
    }

    private fun localizationResourcePluginWrite(root: Path, path: String, content: String) {
        val file = root.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    private fun localizationResourcePluginProject(block: (Path) -> Unit) {
        val root = Files.createTempDirectory("localization-resources")
        try {
            block(root)
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}

class LocalizationCustomLoaderGenerationTest {
    @Test
    fun `KSP diagnoses a missing loader factory dependency`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture")
        Files.writeString(
            root.resolve("build.gradle.kts"),
            "\nksp { arg(\"discord.localization.loaderFactory\", \"missing.Factory\") }\n",
            java.nio.file.StandardOpenOption.APPEND,
        )
        localizationProcessorBundle(root, "fixture.test", "Text", "test.text")
        val result = localizationProcessorRunner(root).buildAndFail()
        assertTrue(result.output.contains("missing.Factory"), result.output)
        assertTrue(result.output.contains("ksp/kspTest"), result.output)
    }

    @Test
    fun `KSP reports factory initialization failures with the factory name and underlying cause`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture")
        Files.writeString(
            root.resolve("build.gradle.kts"),
            "\nksp { arg(\"discord.localization.loaderFactory\", \"loader.Factory\") }\ndependencies { ksp(project(\":loader\")) }\n",
            java.nio.file.StandardOpenOption.APPEND,
        )
        localizationProcessorLoaderProject(root)
        localizationProcessorWrite(
            root,
            "loader/src/main/kotlin/loader/Factory.kt",
            """
            package loader
            import de.mineking.discord.localization.source.*
            class Factory : CatalogLoaderFactory {
                companion object {
                    init { throw IllegalStateException("missing translation configuration") }
                }
                override fun create(context: CatalogLoaderContext): CatalogLoader = error("Factory must not be created")
            }
            """.trimIndent(),
        )
        localizationProcessorBundle(root, "fixture.test", "Text", "test.text")
        val result = localizationProcessorRunner(root).buildAndFail()
        val diagnostic = result.output.lineSequence()
            .firstOrNull { it.contains("Cannot load localization catalog") }.orEmpty()
        assertTrue(diagnostic.contains("loader.Factory"), result.output)
        assertTrue(diagnostic.contains("missing translation configuration"), result.output)
    }

    @Test
    fun `KSP loads a separate custom factory once without YAML or directory`() = localizationProcessorProject { root ->
        localizationProcessorConfigure(root, "fixture")
        val input = root.resolve("catalog, ü.json")
        Files.writeString(input, "custom input")
        val encodedInput = java.util.Base64.getEncoder().encodeToString(input.toString().toByteArray(Charsets.UTF_8))
        val build = root.resolve("build.gradle.kts")
        Files.writeString(
            build,
            Files.readString(build).replace(
                "arg(\"discord.localization.directory\", layout.projectDirectory.dir(\"localization\").asFile.absolutePath)",
                "arg(\"discord.localization.loaderFactory\", \"loader.Factory\")\narg(\"discord.localization.loaderOption.marker\", layout.projectDirectory.file(\"loads.txt\").asFile.absolutePath)\narg(\"discord.localization.inputs\", \"$encodedInput\")",
            ) + "\ndependencies { ksp(project(\":loader\")) }\n",
        )
        localizationProcessorLoaderProject(root)
        localizationProcessorWrite(
            root,
            "loader/src/main/kotlin/loader/Factory.kt",
            """
            package loader
            import de.mineking.discord.localization.catalog.TranslationCatalog
            import de.mineking.discord.localization.source.*
            import net.dv8tion.jda.api.interactions.DiscordLocale
            import java.nio.file.*
            class Factory : CatalogLoaderFactory {
                override fun create(context: CatalogLoaderContext): CatalogLoader {
                    check(context.directory == null)
                    check(Files.readString(context.inputs.single()) == "custom input")
                    return CatalogLoader {
                        Files.writeString(Path.of(context.options.getValue("marker")), "load\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
                        TranslationCatalog.Builder()
                            .put(DiscordLocale.ENGLISH_US, "test.first.message", "Hello {user.profile.name}")
                            .put(DiscordLocale.ENGLISH_US, "test.second.message", "Hello {user.profile.name}")
                            .build()
                    }
                }
            }
            """.trimIndent(),
        )
        localizationProcessorWrite(
            root,
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.LocalizationBundle
            class Profile(val name: String)
            class User(val profile: Profile)
            @LocalizationBundle interface First { fun message(user: User): String }
            @LocalizationBundle interface Second { fun message(user: User): String }
            """.trimIndent(),
        )
        localizationProcessorRunner(root).build()
        assertEquals("load\n", Files.readString(root.resolve("loads.txt")))
        assertFalse(Files.exists(root.resolve("localization")))
        for (name in listOf("First", "Second")) {
            val generated = Files.readString(root.resolve("build/generated/ksp/main/kotlin/fixture/test/${name}_Localization.kt"))
            assertTrue(generated.contains(".profile.name"), generated)
        }
    }
}

private fun localizationProcessorLoaderProject(root: Path) {
    Files.writeString(root.resolve("settings.gradle.kts"), "\ninclude(\":loader\")\n", java.nio.file.StandardOpenOption.APPEND)
    val classpath = checkNotNull(System.getProperty("menu.test.classpath"))
        .split(File.pathSeparator).joinToString(",") { "\"${it.replace("\\", "\\\\").replace("\"", "\\\"")}\"" }
    localizationProcessorWrite(
        root,
        "loader/build.gradle.kts",
        """
        plugins { kotlin("jvm") }
        repositories { mavenCentral() }
        dependencies { implementation(files($classpath)) }
        kotlin { jvmToolchain(${System.getProperty("toolkit.test.jvm.target")}) }
        """.trimIndent(),
    )
}

private fun localizationProcessorConfigure(root: Path, basePackage: String? = null, locales: String = "en-US") {
    val classpath = checkNotNull(System.getProperty("menu.test.classpath"))
        .split(File.pathSeparator).joinToString(",") { "\"${it.replace("\\", "\\\\").replace("\"", "\\\"")}\"" }
    val baseOption = basePackage?.let { "arg(\"discord.localization.basePackage\", \"$it\")" }.orEmpty()
    localizationProcessorWrite(root, "settings.gradle.kts", "rootProject.name = \"localization-processor\"\n")
    localizationProcessorWrite(
        root,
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

private fun localizationProcessorBundle(root: Path, pkg: String, name: String, namespace: String, annotation: String = "@LocalizationBundle") {
    localizationProcessorWrite(
        root,
        "src/main/kotlin/${pkg.replace('.', '/')}/$name.kt",
        """
        package $pkg
        import de.mineking.discord.localization.LocalizationBundle
        $annotation interface $name { fun message(): String }
        """.trimIndent(),
    )
    localizationProcessorWrite(root, "localization/en-US/${namespace.replace('.', '/')}.yml", "message: Hello\n")
}

private fun localizationProcessorAssertNamespace(root: Path, pkg: String, name: String, namespace: String) {
    val source = root.resolve("build/generated/ksp/main/kotlin/${pkg.replace('.', '/')}/${name}_Localization.kt")
    assertTrue(Files.readString(source).contains("namespace = \"$namespace\""))
}

private fun localizationProcessorRunner(root: Path): GradleRunner = GradleRunner.create()
    .withProjectDir(root.toFile())
    .withPluginClasspath()
    .withTestKitDir(File(checkNotNull(System.getProperty("toolkit.test.gradle.user.home"))))
    .withGradleInstallation(File(checkNotNull(System.getProperty("toolkit.test.gradle.home"))))
    .withArguments("compileKotlin", "--offline", "--console=plain", "--no-watch-fs")

private fun localizationProcessorWrite(root: Path, path: String, content: String) {
    val file = root.resolve(path)
    Files.createDirectories(file.parent)
    Files.writeString(file, content)
}

private fun localizationProcessorProject(block: (Path) -> Unit) {
    val root = Files.createTempDirectory("localization-processor-test")
    try {
        block(root)
    } finally {
        root.toFile().deleteRecursively()
    }
}
