package de.mineking.discord.gradle.localization

import de.mineking.discord.gradle.GradleFixture
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class LocalizationDslTest {
    @TempDir
    lateinit var projectDirectory: File

    private val project get() = GradleFixture(projectDirectory.toPath())

    @Test
    fun `custom loader forwards options and inputs without inheriting the resource directory`() {
        fixture(
            """
            discordToolKit {
                localization {
                    loader {
                        factoryClass = 'example.SeparateArtifactFactory'
                        options.put('format', 'json')
                        inputs.from(layout.projectDirectory.file('z catalog, ü.json'), layout.projectDirectory.file('catalog.json'))
                    }
                    resources { directory = layout.projectDirectory.dir('packaged-catalogs') }
                }
            }
            gradle.projectsEvaluated {
                assert tasks.getByName('prepareLocalizationResources').directory.get().asFile == file('packaged-catalogs')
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
    fun `YAML loader and resource directories can be overridden independently`() {
        fixture(
            """
            discordToolKit {
                localization {
                    loader {
                        directory = layout.projectDirectory.dir('loader-input')
                    }
                    resources { directory = layout.projectDirectory.dir('packaged-catalogs') }
                }
            }
            gradle.projectsEvaluated {
                assert tasks.getByName('prepareLocalizationResources').directory.get().asFile == file('packaged-catalogs')
                def options = tasks.getByName('kspKotlin').kspConfig.processorOptions.get()
                assert options['discord.localization.loaderFactory'] == '${LocalizationLoader.YAML_FACTORY}'
                assert options['discord.localization.directory'] == file('loader-input').absolutePath
            }
            """,
        )
        assertTrue(runner().build().output.contains("BUILD SUCCESSFUL"))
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
        val result = runner("verifyLoaderInputs").build()
        assertTrue(result.task(":generateCatalog") != null, result.output)
        assertTrue(runner("verifyLoaderInputs").build().output.contains("Reusing configuration cache"))
    }

    private fun fixture(configuration: String) {
        project.write("settings.gradle", "rootProject.name = 'localization-dsl-test'")
        project.write(
            "build.gradle",
            """
            plugins { id 'dev.mineking.discord.toolkit' }
            $configuration
            """.trimIndent(),
        )
    }

    private fun runner(task: String = "help", vararg otherTasks: String): GradleRunner =
        project.runner(task, *otherTasks, "--configuration-cache", "--stacktrace")
}
