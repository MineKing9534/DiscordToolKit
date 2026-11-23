package de.mineking.discord.test.menu.components

import de.mineking.discord.test.compileConsumer
import org.intellij.lang.annotations.Language
import org.jetbrains.kotlin.cli.common.ExitCode

/** Compiles isolated consumers against the test runtime to verify public DSL capabilities. */
internal fun compileMenuConsumer(
    @Language("kotlin") body: String,
    @Language("kotlin") preamble: String = "",
    compilerPlugin: Boolean = false,
): Pair<ExitCode, String> {
    return compileConsumer(
        """
        import de.mineking.discord.markdown.*
        import de.mineking.discord.menu.*
        import de.mineking.discord.menu.state.*
        import de.mineking.discord.menu.runtime.*
        import de.mineking.discord.menu.components.*
        import de.mineking.discord.menu.message.*
        import de.mineking.discord.menu.message.components.*
        import de.mineking.discord.menu.modal.*
        import de.mineking.discord.menu.modal.components.*
        import net.dv8tion.jda.api.components.actionrow.ActionRow
        import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
        import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
        import net.dv8tion.jda.api.events.interaction.component.*
        import net.dv8tion.jda.api.components.buttons.Button
        $preamble
        suspend fun MessageRenderScope<Unit>.consumer(runtime: MenuRuntime = MenuRuntime()) {
            val click = action<ButtonInteractionEvent, Unit>("click") { }
            val pick = action<StringSelectInteractionEvent, List<String>>("pick") { }
            $body
        }
        """.trimIndent(),
        compilerPlugin = compilerPlugin,
    )
}
