package de.mineking.discord.gradle.localization

import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.URLClassLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalizationDslTest {
    @TempDir
    lateinit var projectDirectory: File

    @Test
    fun `custom factory inherits default directory and forwards options and inputs`() {
        fixture(
            """
            discordToolKit {
                localization {
                    loader {
                        factoryClass = 'example.SeparateArtifactFactory'
                        options.put('format', 'json')
                        inputs.from(layout.projectDirectory.file('z catalog, ü.json'), layout.projectDirectory.file('catalog.json'))
                    }
                }
            }
            gradle.projectsEvaluated {
                assert tasks.getByName('prepareLocalizationResources').directory.get().asFile == file('localization')
                assert tasks.findByName('prepareTestLocalizationResources') == null
                ['kspKotlin', 'kspTestKotlin'].each { name ->
                    def task = tasks.getByName(name)
                    def options = task.kspConfig.processorOptions.get()
                    assert options['discord.localization.loaderFactory'] == 'example.SeparateArtifactFactory'
                    assert options['discord.localization.loaderOption.format'] == 'json'
                    assert options['discord.localization.inputs'].split(',').collect {
                        new String(java.util.Base64.decoder.decode(it), java.nio.charset.StandardCharsets.UTF_8)
                    } == [file('catalog.json').absolutePath, file('z catalog, ü.json').absolutePath]
                    assert options['discord.localization.directory'] == file('localization').absolutePath
                    assert task.inputs.properties['localization.loaderOptions'] == [format: 'json']
                    assert task.inputs.hasInputs
                }
            }
            """,
        )
        File(projectDirectory, "catalog.json").writeText("{}")
        File(projectDirectory, "z catalog, ü.json").writeText("{}")
        val result = runner().build()
        assertTrue(result.output.contains("BUILD SUCCESSFUL"))
        assertTrue(runner().build().output.contains("Reusing configuration cache"))
    }

    @Test
    fun `YAML remains the default loader and packages the default directory`() {
        fixture(
            """
            discordToolKit { localization {} }
            gradle.projectsEvaluated {
                assert tasks.findByName('prepareLocalizationResources') != null
                assert tasks.findByName('prepareTestLocalizationResources') == null
                def options = tasks.getByName('kspKotlin').kspConfig.processorOptions.get()
                assert options['discord.localization.loaderFactory'] ==
                    'de.mineking.discord.localization.source.yaml.YamlCatalogLoaderFactory'
                assert options['discord.localization.directory'] == file('localization').absolutePath
                assert options['discord.localization.inputs'] == ''
            }
            """,
        )
        File(projectDirectory, "localization/en-US.yaml").apply {
            parentFile.mkdirs()
            writeText("greeting: Hello")
        }
        assertTrue(runner().withArguments("processResources").build().output.contains("BUILD SUCCESSFUL"))
    }

    @Test
    fun `resource packaging is independent of loader factory and directory`() {
        listOf(LocalizationLoader.YAML_FACTORY, "example.Factory").forEach { factory ->
            fixture(
                """
                discordToolKit {
                    localization {
                        loader {
                            factoryClass = '$factory'
                            directory = layout.projectDirectory.dir('loader-input')
                            options.put('variant', 'public')
                        }
                        resources { directory = layout.projectDirectory.dir('packaged-catalogs') }
                    }
                }
                gradle.projectsEvaluated {
                    assert tasks.getByName('prepareLocalizationResources').directory.get().asFile == file('packaged-catalogs')
                    assert tasks.findByName('prepareTestLocalizationResources') == null
                    def options = tasks.getByName('kspKotlin').kspConfig.processorOptions.get()
                    assert options['discord.localization.loaderFactory'] == '$factory'
                    assert options['discord.localization.directory'] == file('loader-input').absolutePath
                    assert options['discord.localization.loaderOption.variant'] == 'public'
                }
                """,
            )
            assertTrue(runner().build().output.contains("BUILD SUCCESSFUL"))
        }
    }

    @Test
    fun `test classpath inherits catalogs from main without a second copy`() {
        fixture(
            """
            discordToolKit {
                localization {
                    resources { directory = layout.projectDirectory.dir('packaged-catalogs') }
                }
            }
            """,
        )
        File(projectDirectory, "packaged-catalogs/en-US.yaml").apply {
            parentFile.mkdirs()
            writeText("greeting: Hello")
        }
        val result = runner().withArguments("processResources", "processTestResources").build()
        assertTrue(result.output.contains("BUILD SUCCESSFUL"))
        val resourceDirectory = File(projectDirectory, "build/resources/main")
        URLClassLoader(arrayOf(resourceDirectory.toURI().toURL()), null).use { loader ->
            assertEquals(1, loader.getResources("localization/catalog.index").toList().size)
            assertEquals(1, loader.getResources("localization/en-US.yaml").toList().size)
        }
        assertFalse(File(projectDirectory, "build/resources/test/localization/catalog.index").exists())
        assertTrue(
            runner().withArguments("processResources", "processTestResources").build().output.contains("BUILD SUCCESSFUL"),
        )
    }

    @Test
    fun `resource directory does not become a custom loader directory`() {
        fixture(
            """
            discordToolKit {
                localization {
                    resources { directory = layout.projectDirectory.dir('packaged-catalogs') }
                    loader { factoryClass = 'example.Factory' }
                }
            }
            gradle.projectsEvaluated {
                assert tasks.findByName('prepareLocalizationResources') != null
                def options = tasks.getByName('kspKotlin').kspConfig.processorOptions.get()
                assert options['discord.localization.directory'] == file('localization').absolutePath
            }
            """,
        )
        assertTrue(runner().build().output.contains("BUILD SUCCESSFUL"))
    }

    @Test
    fun `resources inherits the loader directory when left unset`() {
        fixture(
            """
            discordToolKit {
                localization {
                    resources {}
                }
            }
            """,
        )
        File(projectDirectory, "localization/en-US.yaml").apply {
            parentFile.mkdirs()
            writeText("greeting: Hello")
        }
        assertTrue(runner().withArguments("processResources").build().output.contains("BUILD SUCCESSFUL"))
        assertTrue(File(projectDirectory, "build/resources/main/localization/catalog.index").exists())
    }

    @Test
    fun `provider backed loader inputs retain task dependencies and expose resolved paths`() {
        fixture(
            """
            def generated = tasks.register('generateCatalog', Copy) {
                from('seed')
                into(layout.buildDirectory.dir('catalog-output'))
            }
            discordToolKit {
                localization {
                    loader {
                        factoryClass = 'example.Factory'
                        inputs.from(generated)
                    }
                }
            }
            tasks.register('verifyLoaderInputs') {
                inputs.property('processorOptions', tasks.named('kspKotlin').get().kspConfig.processorOptions)
                inputs.property('expectedPath', layout.buildDirectory.dir('catalog-output').map { it.asFile.absolutePath })
                doLast {
                    def encoded = inputs.properties['processorOptions']['discord.localization.inputs']
                    def path = new String(java.util.Base64.decoder.decode(encoded), java.nio.charset.StandardCharsets.UTF_8)
                    assert path == inputs.properties['expectedPath']
                    assert new File(path, 'catalog.json').text == '{}'
                }
            }
            """,
        )
        File(projectDirectory, "seed/catalog.json").apply {
            parentFile.mkdirs()
            writeText("{}")
        }
        val arguments = listOf("verifyLoaderInputs", "--configuration-cache", "--stacktrace")
        val result = runner().withArguments(arguments).build()
        assertTrue(result.task(":generateCatalog") != null, result.output)
        assertTrue(runner().withArguments(arguments).build().output.contains("Reusing configuration cache"))
    }

    @Test
    fun `loader rejects blank factory names`() {
        fixture("discordToolKit { localization { loader { factoryClass = '' } } }")
        assertTrue(runner().buildAndFail().output.contains("Localization loader.factoryClass must be configured"))
    }

    private fun fixture(configuration: String) {
        File(projectDirectory, "settings.gradle").writeText("rootProject.name = 'localization-dsl-test'")
        File(projectDirectory, "build.gradle").writeText(
            """
            plugins { id 'dev.mineking.discord.toolkit' }
            $configuration
            """.trimIndent(),
        )
    }

    private fun runner(): GradleRunner = GradleRunner.create()
        .withProjectDir(projectDirectory)
        .withPluginClasspath()
        .withArguments("help", "--configuration-cache", "--stacktrace")
}
