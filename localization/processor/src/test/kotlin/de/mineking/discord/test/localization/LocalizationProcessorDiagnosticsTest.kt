package de.mineking.discord.test.localization

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

class LocalizationProcessorDiagnosticsTest {
    @Test
    fun `KSP reports syntax errors alongside other message and locale errors without generating bundle`() = withProcessorFixture {
        configure("fixture", locales = "en-US,de,fr")
        write(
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
        write(
            "localization/en-US/test/text.yml",
            "broken: '{bad'\nunknown: '{unknown}'\nunused: Plain\nproperty: '{user.name}'\ninvalidProperty: '{user.missing}'\n",
        )
        write(
            "localization/de/test/text.yml",
            "broken: '{alsoBad'\nunknown: '{other}'\nunused: Plain\nproperty: '{user.name}'\n",
        )
        // Discovery has always checked syntax even in locales outside the configured required set.
        write(
            "localization/es-ES/test/text.yml",
            "broken: '{extraBad'\n",
        )
        val result = runner().buildAndFail()
        for (expected in listOf(
            "'test.text.broken' for en-US",
            "'test.text.broken' for de",
            "'test.text.broken' for es-ES",
            "Unknown MF1 argument 'unknown'",
            "Unknown MF1 argument 'other'",
            "Unused function arguments",
            "missing 'test.text.missing'",
            "Missing bundle 'test.text' for fr",
            "Invalid property path 'user.missing'",
        )) {
            assertTrue(result.output.contains(expected), result.output.takeLast(10000))
        }
        assertTrue(!Files.exists(root.resolve("build/generated/ksp/main/kotlin/fixture/test/Text_Localization.kt")))
    }

    @Test
    fun `KSP rejects invalid property paths and incompatible leaf formatters`() = withProcessorFixture {
        configure("fixture")
        val cases = linkedMapOf(
            "Private" to "{user.hidden}",
            "NullableReceiver" to "{user.child.name}",
            "Method" to "{user.method()}",
            "Extension" to "{user.extension}",
            "ObjectLeaf" to "{user.stats, number}",
            "DirectObject" to "{user, plural, other {bad}}",
            "EnumNumber" to "{user.tone, number}",
            "WrongNumber" to "{user.name, number}",
            "WrongDate" to "{user.count, date}",
            "UnknownRoot" to "{missing.name}",
        )
        val bundles = cases.entries.joinToString("\n") { (name, pattern) ->
            val namespace = name.replaceFirstChar { it.lowercaseChar() }
            write(
                "localization/en-US/test/$namespace.yml",
                "message: '$pattern'\n",
            )
            "@LocalizationBundle interface $name { fun message(user: Subject): String }"
        }
        write(
            "src/main/kotlin/fixture/test/Bundles.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.LocalizationBundle
            class Subject {
                val name = "Ada"
                val count = 2
                private val hidden = "Private"
                val child: Subject? = null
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
        val result = runner().buildAndFail()
        for (name in cases.keys) {
            val namespace = name.replaceFirstChar { it.lowercaseChar() }
            assertTrue(result.output.contains("test.$namespace.message"), result.output.takeLast(6000))
        }
    }

    @Test
    fun `KSP group parameters must match resolved types and come from the immediate parent`() = withProcessorFixture {
        configure("fixture")
        write(
            "localization/en-US/test/text.yml",
            "group:\n  description: Details\n",
        )
        write(
            "localization/en-US/test/scoped.yml",
            "block:\n  footer:\n    message: '{x}'\n",
        )
        write(
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.*
            @LocalizationMessageGroup interface Group<T> { val details: List<T>; fun description(): String }
            @LocalizationBundle interface Text { fun group(details: List<String>): Group<Int> }
            @LocalizationMessageGroup interface Footer { val x: String; fun message(): String }
            @LocalizationMessageGroup interface Block { fun footer(): Footer }
            @LocalizationBundle interface Scoped { val x: String; fun block(): Block }
            """.trimIndent(),
        )
        val result = runner().buildAndFail()
        assertTrue(result.output.contains("does not match message group parameter 'details'"), result.output.takeLast(6000))
        assertTrue(result.output.contains("requires parameter 'x'"), result.output.takeLast(6000))
    }

    @Test
    fun `KSP rejects invalid bundle name and package overrides`() = withProcessorFixture {
        configure("consumer")
        Files.createDirectories(root.resolve("localization/en-US/test"))
        val annotations = listOf(
            "@LocalizationBundle(name = \"../escape\")",
            "@LocalizationBundle(name = \"bad.name\")",
            "@LocalizationBundle(name = \"\")",
            "@LocalizationBundle(`package` = \"../escape\")",
            "@LocalizationBundle(`package` = \".\")",
            "@LocalizationBundle(`package` = \".invalid..nested\")",
        )
        for ((index, annotation) in annotations.withIndex()) {
            write(
                "src/main/kotlin/consumer/test/Invalid$index.kt",
                """
                package consumer.test
                import de.mineking.discord.localization.LocalizationBundle
                $annotation interface Invalid$index { fun message(): String }
                """.trimIndent(),
            )
        }
        val result = runner().buildAndFail()
        for (value in listOf(
            "bundle name '../escape'",
            "bundle name 'bad.name'",
            "bundle name ''",
            "bundle package '../escape'",
            "bundle package '.'",
            "bundle package '.invalid..nested'",
        )) {
            assertTrue(result.output.contains(value), result.output.takeLast(6000))
        }
    }
}
