package de.mineking.discord.command.runtime

import de.mineking.discord.command.CommandRoute
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.interaction.InteractionReplyScope
import io.github.oshai.kotlinlogging.KotlinLogging
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import net.dv8tion.jda.api.utils.messages.MessageCreateBuilder
import net.dv8tion.jda.api.utils.messages.MessageCreateData

private val errorLogger = KotlinLogging.logger {}

class CommandDecodingException(val optionName: String, cause: Throwable) :
    IllegalArgumentException("Could not decode command option '$optionName'", cause)

class CommandTransportException(cause: Throwable) : RuntimeException("Command interaction transport failed", cause)

enum class CommandErrorStage {
    Decoding,
    Handler,
    Autocomplete,
    Transport,
}

data class CommandErrorContext(
    val exception: Throwable,
    override val interaction: GenericInteractionCreateEvent,
    val target: CommandTarget,
    val logicalPath: String,
    val route: CommandRoute,
    val stage: CommandErrorStage,
    private val responseScope: CommandScope? = null,
) : InteractionReplyScope<GenericInteractionCreateEvent> {
    override val jda = interaction.jda
    val logger = errorLogger

    /** Autocomplete interactions cannot send message replies. */
    val canRespond: Boolean get() = responseScope != null

    /** Replies privately by default; pending deferrals retain their original visibility. */
    override suspend fun reply(content: String, ephemeral: Boolean?) = reply(
        MessageCreateBuilder().setContent(content).setAllowedMentions(emptyList()).build(),
        ephemeral,
    )

    /** Completes a pending deferral once; otherwise sends an initial reply or a follow-up. */
    override suspend fun reply(message: MessageCreateData, ephemeral: Boolean?) {
        message.use {
            checkNotNull(responseScope) { "This command error context does not support message replies" }
                .respondToError(it, ephemeral)
        }
    }
}

fun interface CommandErrorHandler {
    suspend fun CommandErrorContext.handle()

    object Default : CommandErrorHandler {
        override suspend fun CommandErrorContext.handle() {
            logger.error(exception) { "Command $logicalPath failed" }
            if (canRespond) reply("The command could not be completed.")
        }
    }
}
