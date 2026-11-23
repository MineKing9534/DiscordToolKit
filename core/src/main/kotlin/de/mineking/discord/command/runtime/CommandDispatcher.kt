package de.mineking.discord.command.runtime

import de.mineking.discord.await
import de.mineking.discord.command.CommandRoute
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.ReplyMode
import de.mineking.discord.command.internal.compiled.CompiledCommand
import de.mineking.discord.command.internal.compiled.choiceData
import de.mineking.discord.command.internal.compiled.transport
import de.mineking.discord.command.internal.declaration.validateOptionChoices
import de.mineking.discord.command.option.CommandChoice
import io.github.oshai.kotlinlogging.KLogger
import kotlinx.coroutines.CancellationException
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.MessageContextInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.UserContextInteractionEvent
import net.dv8tion.jda.api.interactions.commands.Command

/** Routes interactions and owns their execution, scope lifetime, and error reporting. */
internal class CommandDispatcher(
    private val mounts: Map<Pair<CommandTarget, CommandRoute>, CompiledCommand>,
    private val errorHandler: CommandErrorHandler,
    private val errorLogger: KLogger,
) {
    suspend fun handle(event: SlashCommandInteractionEvent): DispatchResult {
        val target = target(event.isGuildCommand, event.guild?.idLong) ?: return DispatchResult.NotRegistered
        val mount = mounts[target to CommandRoute(Command.Type.SLASH, event.name, event.subcommandGroup, event.subcommandName)]
            ?: return DispatchResult.NotRegistered
        val scope = SlashCommandScope(event, mount)
        return execute(event, mount, scope, requireNotNull(mount.slash).replyMode) { requireNotNull(mount.slash).execute(scope) }
    }

    suspend fun handle(event: UserContextInteractionEvent): DispatchResult {
        val target = target(event.isGuildCommand, event.guild?.idLong) ?: return DispatchResult.NotRegistered
        val mount = mounts[target to CommandRoute(Command.Type.USER, event.name)] ?: return DispatchResult.NotRegistered
        val scope = UserCommandScope(event, mount)
        val definition = requireNotNull(mount.context)
        return execute(event, mount, scope, definition.replyMode) { requireNotNull(definition.userHandler)(scope) }
    }

    suspend fun handle(event: MessageContextInteractionEvent): DispatchResult {
        val target = target(event.isGuildCommand, event.guild?.idLong) ?: return DispatchResult.NotRegistered
        val mount = mounts[target to CommandRoute(Command.Type.MESSAGE, event.name)] ?: return DispatchResult.NotRegistered
        val scope = MessageCommandScope(event, mount)
        val definition = requireNotNull(mount.context)
        return execute(event, mount, scope, definition.replyMode) { requireNotNull(definition.messageHandler)(scope) }
    }

    suspend fun handle(event: CommandAutoCompleteInteractionEvent): DispatchResult {
        val target = target(event.isGuildCommand, event.guild?.idLong) ?: return DispatchResult.NotRegistered
        val mount = mounts[target to CommandRoute(Command.Type.SLASH, event.name, event.subcommandGroup, event.subcommandName)]
            ?: return DispatchResult.NotRegistered
        val option = requireNotNull(mount.slash).options.find { it.name == event.focusedOption.name && it.autocomplete != null }
            ?: return DispatchResult.NotRegistered
        val scope = AutocompleteScope(event, mount)
        try {
            val choices = requireNotNull(option.autocomplete)(scope)
            validateOptionChoices(option, choices)
            val localized = choices.map { choiceData(CommandChoice(it.value, it.label[event.userLocale])) }
            transport { event.replyChoices(localized).await() }
        } catch (cause: CancellationException) {
            throw cause
        } catch (cause: CommandTransportException) {
            reportAutocompleteFailure(cause, event, mount, CommandErrorStage.Transport)
        } catch (cause: Exception) {
            reportAutocompleteFailure(cause, event, mount, CommandErrorStage.Autocomplete)
        } finally {
            scope.active = false
        }
        return DispatchResult.Handled
    }

    private suspend fun reportAutocompleteFailure(
        cause: Exception,
        event: CommandAutoCompleteInteractionEvent,
        mount: CompiledCommand,
        stage: CommandErrorStage,
    ) {
        if (!event.isAcknowledged) {
            try {
                transport { event.replyChoices(emptyList<Command.Choice>()).await() }
            } catch (resolution: CancellationException) {
                throw resolution
            } catch (resolution: Exception) {
                cause.addSuppressed(resolution)
            }
        }
        report(cause, event, mount, stage)
    }

    private suspend fun execute(
        event: GenericInteractionCreateEvent,
        mount: CompiledCommand,
        scope: CommandScope,
        mode: ReplyMode,
        handler: suspend () -> Unit,
    ): DispatchResult {
        try {
            transport { scope.acknowledge(mode) }
            if (scope is SlashCommandScope) scope.validateInput()
            handler()
        } catch (cause: CancellationException) {
            throw cause
        } catch (cause: Exception) {
            val stage = when (cause) {
                is CommandDecodingException -> CommandErrorStage.Decoding
                is CommandTransportException -> CommandErrorStage.Transport
                else -> CommandErrorStage.Handler
            }
            report(cause, event, mount, stage, scope)
        } finally {
            scope.active = false
        }
        return DispatchResult.Handled
    }

    private suspend fun report(
        cause: Throwable,
        event: GenericInteractionCreateEvent,
        mount: CompiledCommand,
        stage: CommandErrorStage,
        scope: CommandScope? = null,
    ) {
        try {
            errorHandler.run {
                CommandErrorContext(cause, event, mount.target, mount.logicalPath, mount.route, stage, scope).handle()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (reportFailure: Exception) {
            if (reportFailure !== cause) cause.addSuppressed(reportFailure)
            errorLogger.warn(reportFailure) { "Command error handler failed" }
        }
    }

    private fun target(guildCommand: Boolean, guild: Long?): CommandTarget? =
        if (guildCommand) guild?.let { CommandTarget.Guild(it) } else CommandTarget.Global
}
