package de.mineking.discord.test.command

import de.mineking.discord.test.compileConsumer
import org.intellij.lang.annotations.Language
import org.jetbrains.kotlin.cli.common.ExitCode

fun compileCommandConsumer(@Language("kotlin") source: String): Pair<ExitCode, String> = compileConsumer(
    """
    import de.mineking.discord.command.*
    import de.mineking.discord.command.option.*
    import de.mineking.discord.command.runtime.*
    import net.dv8tion.jda.api.events.interaction.command.*
    $source
    """.trimIndent(),
)
