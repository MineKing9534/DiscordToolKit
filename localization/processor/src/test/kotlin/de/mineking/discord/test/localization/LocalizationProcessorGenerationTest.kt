package de.mineking.discord.test.localization

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

class LocalizationProcessorGenerationTest {
    @Test
    fun `KSP supplies Unit group properties and permits unused resolved Unit parameters`() = withProcessorFixture {
        configure("fixture")
        write(
            "localization/en-US/test/text.yml",
            "test:\n  description: Ready\n  nested:\n    description: Ready\n",
        )
        write(
            "src/main/kotlin/fixture/test/Text.kt",
            """
            package fixture.test
            import de.mineking.discord.localization.*
            @LocalizationMessageGroup interface Nested { val ignored: Unit; fun description(unused: Unit): String }
            @LocalizationMessageGroup interface Message<T> {
                val parameter: T
                fun description(unused: T): String
                fun nested(unused: T): Nested
            }
            @LocalizationBundle interface Text { fun test(): Message<Unit> }
            """.trimIndent(),
        )
        runner().build()
        val generated = root.resolve("build/generated/ksp/main/kotlin/fixture/test/Text_Localization.kt")
        assertTrue(Files.readString(generated).contains("{ kotlin.Unit }"))
    }

    @Test
    fun `KSP infers full packages when basePackage is unset`() = withProcessorFixture {
        configure()
        bundle("consumer.test.menu", "Test", "consumer.test.menu.test")
        bundle(
            "consumer.test.menu",
            "Relative",
            "consumer.test.menu.extra.nested.bundle",
            "@LocalizationBundle(\"bundle\", \".extra.nested\")",
        )
        runner().build()
        assertNamespace("consumer.test.menu", "Test", "consumer.test.menu.test")
        assertNamespace("consumer.test.menu", "Relative", "consumer.test.menu.extra.nested.bundle")
    }

    @Test
    fun `KSP applies independent overrides and removes basePackage only from inferred package segments`() = withProcessorFixture {
        configure("consumer")
        bundle("consumer.test.menu", "Inferred", "test.menu.inferred")
        bundle(
            "consumerExtra.test.menu",
            "Boundary",
            "consumerExtra.test.menu.boundary",
        )
        bundle("consumer.test.menu", "Rooted", "rooted", "@LocalizationBundle(`package` = \"\")")
        bundle(
            "consumer.test.menu",
            "Explicit",
            "consumer.test.explicit.exact",
            "@LocalizationBundle(name = \"exact\", `package` = \"consumer.test.explicit\")",
        )
        val relativePackages = listOf(
            Triple("consumer.test.menu", "Relative", "test.menu.extra.bundle"),
            Triple("consumer", "RelativeAtBase", "extra.bundle"),
        )
        for ((sourcePackage, type, namespace) in relativePackages) {
            bundle(sourcePackage, type, namespace, "@LocalizationBundle(\"bundle\", \".extra\")")
        }
        runner().build()
        for ((sourcePackage, type, namespace) in relativePackages) {
            assertNamespace(sourcePackage, type, namespace)
        }
        assertNamespace("consumer.test.menu", "Inferred", "test.menu.inferred")
        assertNamespace("consumerExtra.test.menu", "Boundary", "consumerExtra.test.menu.boundary")
        assertNamespace("consumer.test.menu", "Rooted", "rooted")
        assertNamespace("consumer.test.menu", "Explicit", "consumer.test.explicit.exact")
    }
}
