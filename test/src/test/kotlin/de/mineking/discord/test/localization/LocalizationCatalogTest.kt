package de.mineking.discord.test.localization

import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.catalog.ArgumentSchema
import de.mineking.discord.localization.catalog.ArgumentType
import de.mineking.discord.localization.catalog.BundleSchema
import de.mineking.discord.localization.catalog.CatalogNode
import de.mineking.discord.localization.catalog.MessageSchema
import de.mineking.discord.localization.catalog.PropertySchema
import de.mineking.discord.localization.catalog.TranslationCatalog
import de.mineking.discord.localization.runtime.TranslationManager
import de.mineking.discord.localization.source.CatalogLoader
import de.mineking.discord.localization.source.yaml.YamlCatalogLoader
import de.mineking.discord.localization.validation.CatalogValidator
import de.mineking.discord.test.localization.fixtures.AtBase
import de.mineking.discord.test.localization.fixtures.CommonText
import de.mineking.discord.test.localization.fixtures.CounterText
import de.mineking.discord.test.localization.fixtures.count
import de.mineking.discord.test.localization.fixtures.menu.BothOverrides
import de.mineking.discord.test.localization.fixtures.menu.BundleContainer
import de.mineking.discord.test.localization.fixtures.menu.NameOverride
import de.mineking.discord.test.localization.fixtures.menu.PackageOverride
import de.mineking.discord.test.localization.fixtures.menu.RootOverride
import de.mineking.discord.test.localization.fixtures.userName
import net.dv8tion.jda.api.interactions.DiscordLocale
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import de.mineking.discord.test.localization.fixtures.menu.Test as MenuTest

class LocalizationCatalogTest {
    // BundlePathTest
    private val translations = TranslationManager(DiscordLocale.ENGLISH_US, YamlCatalogLoader.resources())
    private val locale = DiscordLocale.ENGLISH_US

    @Test
    fun `bundle paths infer the interface name and package relative to basePackage`() {
        assertEquals("Inferred", translations.bind<MenuTest>(locale).message())
        assertEquals("Base package", translations.bind<AtBase>(locale).message())
        assertEquals("Nested interface", translations.bind<BundleContainer.Nested>(locale).message())
    }

    @Test
    fun `name and package can be overridden independently including the test root package`() {
        assertEquals("Name override", translations.bind<NameOverride>(locale).message())
        assertEquals("Package override", translations.bind<PackageOverride>(locale).message())
        assertEquals("Both overrides", translations.bind<BothOverrides>(locale).message())
        assertEquals("Root override", translations.bind<RootOverride>(locale).message())
    }

    // CatalogValidationTest
    private val english = DiscordLocale.ENGLISH_US
    private val schema = BundleSchema(
        "test.example",
        listOf(ArgumentSchema("count", ArgumentType.Int)),
        listOf(
            MessageSchema("title", "title"),
            MessageSchema("entry", "nested.entry", listOf(ArgumentSchema("name", ArgumentType.String))),
        ),
    )

    @Test
    fun `bundle fragments merge and shared parameters may be unused`() = catalogValidationCatalog { root ->
        catalogValidationWrite(root, "en-US/test/example.yml", "title: Plain title\n")
        catalogValidationWrite(root, "en-US/test/example/nested.yaml", "entry: '{name}: {count, plural, one {# item} other {# items}}'\n")
        CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), schema, english)
    }

    @Test
    fun `missing translations unknown arguments and missing function parameters are rejected`() = catalogValidationCatalog { root ->
        val invalid = listOf(
            "title: Title\n",
            "title: '{unknown}'\nnested:\n  entry: '{name}'\n",
            "title: Title\nnested:\n  entry: No name\n",
            "title: Title\nnested:\n  entry: '{name, plural, other {bad}}'\n",
            "title: '{count, plural, one {broken}}'\nnested:\n  entry: '{name}'\n",
            "title: Title\nnested:\n  entry: '{name, date}'\n",
        )
        for (source in invalid) {
            catalogValidationWrite(root, "en-US/test/example.yml", source)
            assertFailsWith<IllegalArgumentException> { CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), schema, english) }
        }
    }

    @Test
    fun `duplicates within and across files and nonstring values are rejected`() = catalogValidationCatalog { root ->
        for (source in listOf(
            "title: A\ntitle: B\n",
            "title: 123\n",
            "title: null\n",
            "1: A\n",
            "title: !!java/object:java.lang.Object {}\n",
        )) {
            catalogValidationWrite(root, "en-US/test/example.yml", source)
            assertFailsWith<IllegalArgumentException> { YamlCatalogLoader.directory(root).load() }
        }
        catalogValidationWrite(root, "en-US/test/example.yml", "nested:\n  entry: A\n")
        catalogValidationWrite(root, "en-US/test/example/nested.yml", "entry: B\n")
        assertFailsWith<IllegalArgumentException> { YamlCatalogLoader.directory(root).load() }
    }

    @Test
    fun `an incomplete secondary locale is not repaired from the default locale`() = catalogValidationCatalog { root ->
        catalogValidationWrite(root, "en-US/test/example.yml", "title: Title\nnested:\n  entry: '{name}'\n")
        catalogValidationWrite(root, "de/test/example.yml", "title: Titel\n")
        val failure = assertFailsWith<LocalizationException> { CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), schema, english) }
        assertTrue(checkNotNull(failure.message).contains("de"))
    }

    @Test
    fun `empty nested sections and scalar bundle roots cannot silently use fallback`() = catalogValidationCatalog { root ->
        catalogValidationWrite(root, "en-US/test/example.yml", "title: Title\nnested:\n  entry: '{name}'\n")
        catalogValidationWrite(root, "de/test/example.yml", "Not a bundle mapping\n")
        assertFailsWith<LocalizationException> { CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), schema, english) }
        Files.delete(root.resolve("de/test/example.yml"))
        catalogValidationWrite(root, "de/test/example/nested.yml", "{}\n")
        assertFailsWith<LocalizationException> { CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), schema, english) }
    }

    @Test
    fun `locale directories must use supported Discord locale codes`() = catalogValidationCatalog { root ->
        catalogValidationWrite(root, "en-AU/test/example.yml", "title: Title\n")
        assertFailsWith<IllegalArgumentException> { YamlCatalogLoader.directory(root).load() }
    }

    @Test
    fun `schema declarations reject overlapping parameter names and duplicate message identities`() {
        assertFailsWith<IllegalArgumentException> {
            BundleSchema(
                "test.example",
                listOf(ArgumentSchema("name", ArgumentType.String)),
                listOf(
                    MessageSchema("title", "title", listOf(ArgumentSchema("name", ArgumentType.String))),
                ),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BundleSchema("test.example", emptyList(), listOf(MessageSchema("title", "same"), MessageSchema("other", "same")))
        }
    }

    @Test
    fun `property paths use scalar leaf types and count as root argument usage`() = catalogValidationCatalog { root ->
        val objectSchema = catalogValidationObjectSchema(
            PropertySchema("user.count", ArgumentType.Int),
            PropertySchema("user.name", ArgumentType.String),
            PropertySchema("user.at", ArgumentType.Instant),
        )
        catalogValidationWrite(root, "en-US/test/objects.yml", "message: '{user.count, plural, other {{user.name}: #}} {user.at, date}'\n")
        CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), objectSchema, english)
        for (source in listOf(
            "{user.name, plural, other {bad}}",
            "{user.name, number}",
            "{user.count, date}",
            "{user.at, number}",
            "{user.missing}",
            "{missing.name}",
            "No argument",
        )) {
            catalogValidationWrite(root, "en-US/test/objects.yml", "message: '$source'\n")
            assertFailsWith<IllegalArgumentException>(source) { CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), objectSchema, english) }
        }
    }

    @Test
    fun `objects and enums allow plain and select but reject numeric and date formatters`() = catalogValidationCatalog { root ->
        for (type in listOf(ArgumentType.Object, ArgumentType.Enum)) {
            val schema = catalogValidationObjectSchema(PropertySchema("user.value", type)).let {
                it.copy(
                    messages = it.messages.map { message ->
                        message.copy(arguments = listOf(ArgumentSchema("user", type)))
                    },
                )
            }
            for (name in listOf("user", "user.value")) {
                for (pattern in listOf("{$name}", "{$name, select, FORMAL {yes} other {no}}")) {
                    catalogValidationWrite(root, "en-US/test/objects.yml", "message: '$pattern'\n")
                    CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), schema, english)
                }
                for (pattern in listOf(
                    "{$name, plural, other {bad}}", "{$name, selectordinal, other {bad}}",
                    "{$name, choice, 0#bad|1#bad}", "{$name, number}", "{$name, spellout}",
                    "{$name, ordinal}", "{$name, duration}", "{$name, date}", "{$name, time}",
                )) {
                    catalogValidationWrite(root, "en-US/test/objects.yml", "message: '$pattern'\n")
                    assertFailsWith<IllegalArgumentException>("$type: $pattern") {
                        CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), schema, english)
                    }
                }
            }
        }
    }

    @Test
    fun `path discovery respects ICU quoting choice decimals and literal branch text`() = catalogValidationCatalog { root ->
        catalogValidationWrite(
            root,
            "en-US/test/objects.yml",
            "message: \"'{user.quoted}' {user.count, choice, 0.5#user.literal|1.0#{user.name}}\"\n",
        )
        val paths = CatalogValidator.propertyPaths(YamlCatalogLoader.directory(root).load(), catalogValidationObjectSchema())
        assertEquals(setOf("user.count", "user.name"), paths.getValue("message"))
    }

    @Test
    fun `path discovery includes all locale versions`() = catalogValidationCatalog { root ->
        catalogValidationWrite(root, "en-US/test/objects.yml", "message: '{user.first}'\n")
        catalogValidationWrite(root, "de/test/objects.yml", "message: '{user.second}'\n")
        assertEquals(
            setOf("user.first", "user.second"),
            CatalogValidator.propertyPaths(YamlCatalogLoader.directory(root).load(), catalogValidationObjectSchema()).getValue("message"),
        )
    }

    @Test
    fun `required locale validation collects missing bundles messages and invalid templates`() = catalogValidationCatalog { root ->
        catalogValidationWrite(root, "en-US/test/example.yml", "title: '{unknown}'\n")
        catalogValidationWrite(root, "de/test/example.yml", "title: '{count, plural, one {broken}}'\nnested:\n  entry: No name\n")
        val loaded = YamlCatalogLoader.directory(root).load()
        val failure = assertFailsWith<LocalizationException> {
            CatalogValidator.validate(loaded, schema, listOf(english, DiscordLocale.GERMAN, DiscordLocale.FRENCH, DiscordLocale.UNKNOWN))
        }
        val text = checkNotNull(failure.message)
        for (expected in listOf(
            "Unknown MF1 argument 'unknown'",
            "en-US",
            "missing 'test.example.nested.entry'",
            "Invalid ICU MF1 message 'test.example.title' for de",
            "Unused function arguments",
            "Missing bundle 'test.example' for fr",
            "cannot contain UNKNOWN",
        )) {
            assertTrue(text.contains(expected), text)
        }
    }

    @Test
    fun `required and present locale validation report the same message failures`() = catalogValidationCatalog { root ->
        catalogValidationWrite(root, "en-US/test/example.yml", "title: '{unknown}'\n")
        val loaded = YamlCatalogLoader.directory(root).load()

        val present = assertFailsWith<LocalizationException> { CatalogValidator.validate(loaded, schema) }
        val required = assertFailsWith<LocalizationException> { CatalogValidator.validate(loaded, schema, listOf(english, english)) }

        assertEquals(present.message, required.message)
        assertEquals(present.suppressedExceptions.size, required.suppressedExceptions.size)
    }

    @Test
    fun `similarly named bundles do not count as the required namespace`() = catalogValidationCatalog { root ->
        catalogValidationWrite(root, "en-US/test/examples.yml", "title: Title\n")
        val loaded = YamlCatalogLoader.directory(root).load()

        val present = assertFailsWith<LocalizationException> { CatalogValidator.validate(loaded, schema) }
        assertEquals("No translations exist for bundle 'test.example'", present.message)
        val required = assertFailsWith<LocalizationException> { CatalogValidator.validate(loaded, schema, listOf(english)) }
        assertEquals("Missing bundle 'test.example' for en-US", required.message)
    }

    @Test
    fun `default validation collects all locale failures and rejects incomplete default`() = catalogValidationCatalog { root ->
        catalogValidationWrite(root, "en-US/test/example.yml", "title: '{unknown}'\n")
        catalogValidationWrite(root, "de/test/example.yml", "title: '{other}'\nnested:\n  entry: No name\n")
        val failure = assertFailsWith<LocalizationException> { CatalogValidator.validate(YamlCatalogLoader.directory(root).load(), schema, english) }
        val text = checkNotNull(failure.message)
        for (expected in listOf(
            "Unknown MF1 argument 'unknown'",
            "Unknown MF1 argument 'other'",
            "for de",
            "missing 'test.example.nested.entry'",
            "Unused function arguments",
            "Missing complete default bundle 'test.example' for en-US",
        )) {
            assertTrue(text.contains(expected), text)
        }
    }

    @Test
    fun `path discovery collects syntax errors across messages and locales`() = catalogValidationCatalog { root ->
        catalogValidationWrite(root, "en-US/test/example.yml", "title: '{broken'\nnested:\n  entry: '{name.first}'\n")
        catalogValidationWrite(root, "de/test/example.yml", "title: '{broken'\nnested:\n  entry: '{alsoBroken'\n")
        val loaded = YamlCatalogLoader.directory(root).load()
        val failure = assertFailsWith<LocalizationException> { CatalogValidator.propertyPaths(loaded, schema) }
        val text = checkNotNull(failure.message)
        for (expected in listOf(
            "'test.example.title' for en-US",
            "'test.example.title' for de",
            "'test.example.nested.entry' for de",
        )) {
            assertTrue(text.contains(expected), text)
        }
        val errors = mutableListOf<LocalizationException>()
        val paths = CatalogValidator.propertyPaths(loaded, schema, errors::add)
        assertEquals(1, errors.size)
        assertEquals(setOf("name.first"), paths.getValue("entry"))
        assertFailsWith<LocalizationException> { CatalogValidator.validate(loaded, schema, english) }
    }

    @Test
    fun `YAML loading collects malformed files invalid leaves and duplicates`() = catalogValidationCatalog { root ->
        catalogValidationWrite(root, "de/broken.yml", "message: [\n")
        catalogValidationWrite(root, "en-US/test/example.yml", "title: 123\nnullValue: null\nnested:\n  entry: A\n")
        catalogValidationWrite(root, "en-US/test/example/nested.yml", "entry: B\nother: false\n")
        catalogValidationWrite(root, "invalid/test.yml", "message: Test\n")
        val failure = assertFailsWith<LocalizationException> { YamlCatalogLoader.directory(root).load() }
        val text = checkNotNull(failure.message)
        for (expected in listOf(
            "broken.yml",
            "test.example.title",
            "test.example.nullValue",
            "Duplicate localization key or conflicting shape 'test.example.nested.entry'",
            "test.example.nested.other",
            "Unsupported Discord locale directory",
        )) {
            assertTrue(text.contains(expected), text)
        }
    }

    private fun catalogValidationObjectSchema(vararg properties: PropertySchema) = BundleSchema(
        "test.objects",
        emptyList(),
        listOf(MessageSchema("message", "message", listOf(ArgumentSchema("user", ArgumentType.Object)), properties.toList())),
    )

    private fun catalogValidationWrite(root: Path, name: String, contents: String) {
        val file = root.resolve(name)
        Files.createDirectories(file.parent)
        Files.writeString(file, contents)
    }

    private fun catalogValidationCatalog(block: (Path) -> Unit) {
        val root = Files.createTempDirectory("catalog-validation")
        try {
            block(root)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `custom nested tree snapshots inputs and validates messages`() {
        val leaves = linkedMapOf<String, CatalogNode>("entry" to CatalogNode.Message("{name}"))
        val children = linkedMapOf<String, CatalogNode>(
            "title" to CatalogNode.Message("Title"),
            "nested" to CatalogNode.Section(leaves),
        )
        val root = CatalogNode.Section(mapOf("test" to CatalogNode.Section(mapOf("example" to CatalogNode.Section(children)))))
        val locales = linkedMapOf(english to root)
        val catalog = CatalogLoader { TranslationCatalog(locales) }.load()
        leaves.clear()
        children.clear()
        locales.clear()
        CatalogValidator.validate(catalog, schema, english)
        assertEquals(CatalogNode.Message("{name}"), root.node("test.example.nested.entry"))
        assertEquals(emptySet(), CatalogValidator.propertyPaths(catalog, schema).getValue("entry"))
        assertNull(root.node("test.example.title.child"))
        assertNull(root.node("test.examples"))
        assertFailsWith<IllegalArgumentException> {
            TranslationCatalog(mapOf(DiscordLocale.UNKNOWN to CatalogNode.Section(emptyMap())))
        }
        assertFailsWith<IllegalArgumentException> {
            TranslationCatalog.Builder().section(DiscordLocale.UNKNOWN, "test.example")
        }
    }

    @Test
    fun `explicit empty bundles differ from absent and dotted sibling namespaces`() {
        fun builder() = TranslationCatalog.Builder()
            .put(english, "test.example.title", "Title")
            .put(english, "test.example.nested.entry", "{name}")
        val absent = builder().section(DiscordLocale.GERMAN, "test.examples").build()
        CatalogValidator.validate(absent, schema, english)
        assertNull(absent.locales.getValue(DiscordLocale.GERMAN).node("test.example"))
        val explicit = builder().section(DiscordLocale.GERMAN, "test.example").build()
        val section = explicit.locales.getValue(DiscordLocale.GERMAN).node("test.example") as CatalogNode.Section
        assertTrue(section.children.isEmpty())
        val error = assertFailsWith<LocalizationException> { CatalogValidator.validate(explicit, schema, english) }
        assertTrue(error.message.orEmpty().contains("Incomplete bundle 'test.example' for de"))
        val missing = assertFailsWith<LocalizationException> {
            CatalogValidator.validate(absent, schema, listOf(english, DiscordLocale.GERMAN))
        }
        assertTrue(missing.message.orEmpty().contains("Missing bundle 'test.example' for de"))
        val nested = builder().section(DiscordLocale.GERMAN, "test.example.nested").build()
        assertFailsWith<LocalizationException> { CatalogValidator.validate(nested, schema, english) }
    }

    @Test
    fun `tree builders reject duplicates conflicting shapes and invalid segments`() {
        assertFailsWith<IllegalArgumentException> {
            TranslationCatalog.Builder().put(english, "a", "A").put(english, "a", "B")
        }
        assertFailsWith<IllegalArgumentException> {
            TranslationCatalog.Builder().put(english, "a", "A").section(english, "a")
        }
        assertFailsWith<IllegalArgumentException> {
            TranslationCatalog.Builder().put(english, "a", "A").put(english, "a.b", "B")
        }
        assertFailsWith<IllegalArgumentException> {
            TranslationCatalog.Builder().section(english, "a").put(english, "a", "A")
        }
        for (path in listOf("", ".a", "a.", "a..b")) {
            assertFailsWith<IllegalArgumentException> { TranslationCatalog.Builder().section(english, path) }
            assertFailsWith<IllegalArgumentException> { TranslationCatalog.Builder().put(english, path, "A") }
        }
        for (name in listOf("", "a.b")) {
            assertFailsWith<IllegalArgumentException> { CatalogNode.Section(mapOf(name to CatalogNode.Message("A"))) }
        }
    }

    @Test
    fun `catalog views and loader context options are immutable snapshots`() {
        val builder = TranslationCatalog.Builder().put(english, "test.example.title", "Title")
            .section(english, "test.empty")
        val catalog = builder.build()
        builder.put(english, "test.example.other", "Later")
        val root = catalog.locales.getValue(english)
        assertEquals(CatalogNode.Message("Title"), root.node("test.example.title"))
        assertNull(root.node("test.example.other"))
        assertEquals(CatalogNode.Message("Later"), builder.build().locales.getValue(english).node("test.example.other"))
        assertFailsWith<UnsupportedOperationException> {
            (catalog.locales as MutableMap).clear()
        }
        for (section in listOf(root, root.node("test.example") as CatalogNode.Section, root.node("test.empty") as CatalogNode.Section)) {
            assertFailsWith<UnsupportedOperationException> { (section.children as MutableMap).clear() }
        }
        val options = linkedMapOf("source" to "original")
        val input = java.nio.file.Path.of("catalog, ü.json")
        val inputs = mutableListOf(input)
        val context = de.mineking.discord.localization.source.CatalogLoaderContext(options = options, inputs = inputs)
        inputs.clear()
        assertEquals(listOf(input), context.inputs)
        assertFailsWith<UnsupportedOperationException> { (context.inputs as MutableList).clear() }
        assertTrue(de.mineking.discord.localization.source.CatalogLoaderContext().inputs.isEmpty())
        options["source"] = "changed"
        assertEquals("original", context.options["source"])
        assertFailsWith<UnsupportedOperationException> { (context.options as MutableMap).clear() }
        assertFailsWith<IllegalArgumentException> {
            de.mineking.discord.localization.source.yaml.YamlCatalogLoaderFactory().create(context)
        }
    }

    @Test
    fun `custom loader constructs manager and rejects invalid reload without replacing bindings`() {
        // Seed the in-memory loader with the complete fixture catalog required by generated definitions.
        val original = YamlCatalogLoader.resources().load()
        var current = original
        val manager = TranslationManager(english, CatalogLoader { current })
        val bound = manager.bind<CommonText>(DiscordLocale.JAPANESE)
        assertEquals("Hello", bound.hello())
        current = TranslationCatalog(emptyMap())
        assertFailsWith<LocalizationException> { manager.reload() }
        assertEquals("Hello", manager.bind<CommonText>(english).hello())
        assertEquals("Hello", bound.hello())
        current = original
        manager.reload()
        assertEquals("Hello", bound.hello())
    }

    // ClasspathCatalogTest
    private val loader = LocalizationCatalogTest::class.java.classLoader

    @Test
    fun `translation manager loads catalogs from a JAR without directory entries`() = classpathCatalogTemporaryDirectory { root ->
        val paths = loader.getResources("localization/catalog.index").asSequence().flatMap { index ->
            index.openStream().bufferedReader(Charsets.UTF_8).use { it.readLines() }.asSequence()
        }.filter { it.isNotEmpty() }.toSortedSet()
        assertTrue(paths.isNotEmpty())
        val jar = root.resolve("catalogs with spaces.jar")
        JarOutputStream(Files.newOutputStream(jar)).use { output ->
            for (path in paths) {
                output.putNextEntry(JarEntry("bundled-localization/$path"))
                checkNotNull(loader.getResourceAsStream("localization/$path")).use { it.copyTo(output) }
                output.closeEntry()
            }
            output.putNextEntry(JarEntry("bundled-localization/catalog.index"))
            output.write(paths.joinToString("\n", postfix = "\n").toByteArray(Charsets.UTF_8))
            output.closeEntry()
        }
        URLClassLoader(arrayOf(jar.toUri().toURL()), loader).use { resources ->
            val manager = TranslationManager(english, YamlCatalogLoader.resources("bundled-localization", resources), classLoader = resources)
            assertEquals("Hello", manager.bind<CommonText>(english).hello())
            val texts = manager.bind<CounterText>(DiscordLocale.GERMAN) {
                count { 2 }
                userName { "Ada" }
            }
            assertEquals("Zähler von Ada", texts.title())
            assertEquals("2 Einträge", texts.valueLabel())
            manager.reload()
            assertEquals("Hello", manager.bind<CommonText>(DiscordLocale.JAPANESE).hello())
        }
    }

    @Test
    fun `resource indexes merge across classpath roots without loading the same path twice`() = classpathCatalogTemporaryDirectory { root ->
        val first = root.resolve("first")
        val second = root.resolve("second")
        classpathCatalogWrite(first, "catalogs/catalog.index", "en-US/test/example.yml\nen-US/test/example.yml\n")
        classpathCatalogWrite(first, "catalogs/en-US/test/example.yml", "title: Title\n")
        classpathCatalogWrite(second, "catalogs/catalog.index", "en-US/test/example/nested.yml\n")
        classpathCatalogWrite(second, "catalogs/en-US/test/example/nested.yml", "entry: Entry\n")
        val schema = BundleSchema(
            "test.example",
            emptyList(),
            listOf(MessageSchema("title", "title"), MessageSchema("entry", "nested.entry")),
        )
        URLClassLoader(arrayOf(first.toUri().toURL(), second.toUri().toURL()), loader).use { resources ->
            CatalogValidator.validate(YamlCatalogLoader.resources("catalogs", resources).load(), schema, english)
        }
    }

    @Test
    fun `same indexed YAML path merges disjoint keys from distinct classpath roots`() = classpathCatalogTemporaryDirectory { root ->
        val first = root.resolve("first")
        val second = root.resolve("second")
        for (directory in listOf(first, second)) {
            classpathCatalogWrite(directory, "catalogs/catalog.index", "en-US/test/example.yml\n")
        }
        classpathCatalogWrite(first, "catalogs/en-US/test/example.yml", "title: Title\n")
        classpathCatalogWrite(second, "catalogs/en-US/test/example.yml", "nested:\n  entry: '{name}'\n")
        for (directories in listOf(listOf(first, second), listOf(second, first))) {
            URLClassLoader(directories.map { it.toUri().toURL() }.toTypedArray(), loader).use { resources ->
                CatalogValidator.validate(YamlCatalogLoader.resources("catalogs", resources).load(), schema, english)
            }
        }
    }

    @Test
    fun `same indexed YAML path rejects conflicting keys from distinct classpath roots`() = classpathCatalogTemporaryDirectory { root ->
        val first = root.resolve("first")
        val second = root.resolve("second")
        for ((directory, title) in listOf(first to "First", second to "Second")) {
            classpathCatalogWrite(directory, "catalogs/catalog.index", "en-US/test/example.yml\n")
            classpathCatalogWrite(directory, "catalogs/en-US/test/example.yml", "title: $title\n")
        }
        val failures = listOf(listOf(first, second), listOf(second, first)).map { directories ->
            URLClassLoader(directories.map { it.toUri().toURL() }.toTypedArray(), loader).use { resources ->
                assertFailsWith<LocalizationException> { YamlCatalogLoader.resources("catalogs", resources).load() }
            }
        }
        assertTrue(checkNotNull(failures.first().message).contains("Duplicate localization key or conflicting shape 'test.example.title'"))
        assertEquals(failures.first().message, failures.last().message)
    }

    @Test
    fun `indexed files must exist in their own classpath root`() = classpathCatalogTemporaryDirectory { root ->
        val first = root.resolve("first")
        val second = root.resolve("second")
        classpathCatalogWrite(first, "catalogs/catalog.index", "en-US/test/example.yml\n")
        classpathCatalogWrite(second, "catalogs/en-US/test/example.yml", "title: Title\n")
        URLClassLoader(arrayOf(first.toUri().toURL(), second.toUri().toURL()), loader).use { resources ->
            val failure = assertFailsWith<LocalizationException> {
                YamlCatalogLoader.resources("catalogs", resources).load()
            }
            assertTrue(checkNotNull(failure.message).contains("Missing indexed localization resource"))
            classpathCatalogWrite(first, "catalogs/en-US/test/example.yml", "title: Indexed title\n")
            val catalog = YamlCatalogLoader.resources("catalogs", resources).load()
            val message = catalog.locales.getValue(english).node("test.example.title") as CatalogNode.Message
            assertEquals("Indexed title", message.value)
        }
    }

    @Test
    fun `missing resource indexes report the packaging requirement`() {
        val failure = assertFailsWith<IllegalArgumentException> {
            YamlCatalogLoader.resources("missing-localization-catalogs", loader).load()
        }
        assertTrue(checkNotNull(failure.message).contains("process resources"))
    }

    @Test
    fun `invalid indexed paths and missing resource files are rejected`() = classpathCatalogTemporaryDirectory { root ->
        URLClassLoader(arrayOf(root.toUri().toURL()), loader).use { resources ->
            for (path in listOf("../example.yml", "/en-US/test/example.yml", "en-US/../example.yml", "en-US/test/example.txt", "example.yml")) {
                classpathCatalogWrite(root, "catalogs/catalog.index", "$path\n")
                assertFailsWith<IllegalArgumentException>(path) { YamlCatalogLoader.resources("catalogs", resources).load() }
            }
            classpathCatalogWrite(root, "catalogs/catalog.index", "en-US/test/missing.yml\n")
            val failure = assertFailsWith<LocalizationException> { YamlCatalogLoader.resources("catalogs", resources).load() }
            assertTrue(checkNotNull(failure.message).contains("en-US/test/missing.yml"))
        }
    }

    private fun classpathCatalogWrite(root: Path, path: String, content: String) {
        val file = root.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    private fun classpathCatalogTemporaryDirectory(block: (Path) -> Unit) {
        val root = Files.createTempDirectory("classpath-catalog")
        try {
            block(root)
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
