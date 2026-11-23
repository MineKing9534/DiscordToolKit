package de.mineking.discord.command.runtime

import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.internal.compiled.compileTarget
import de.mineking.discord.command.internal.compiled.metadata
import de.mineking.discord.command.internal.declaration.TargetDefinition
import de.mineking.discord.command.internal.declaration.frozenSet
import de.mineking.discord.command.internal.sync.AutoSyncConfiguration
import de.mineking.discord.command.internal.sync.startCommandAutoSync
import de.mineking.discord.command.internal.sync.synchronizeCommands
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.MessageContextInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.UserContextInteractionEvent
import net.dv8tion.jda.api.interactions.commands.build.CommandData
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

private val errorLogger = KotlinLogging.logger {}

/** Immutable registration snapshot. Startup synchronization is opt-in through the builder. */
class CommandManager internal constructor(
    internal val jda: JDA,
    definitions: List<TargetDefinition>,
    errorHandler: CommandErrorHandler,
    internal val autoSync: AutoSyncConfiguration? = null,
) {
    private val targets = definitions.map(::compileTarget).associateBy { it.definition.target }
    private val dispatcher = CommandDispatcher(
        targets.values.flatMap { it.mounts }.associateBy { it.target to it.route },
        errorHandler,
        errorLogger,
    )
    internal val synchronizationLocks = ConcurrentHashMap<CommandTarget, Mutex>()
    internal val autoSyncStarted = AtomicBoolean()
    internal val configuredTargets = frozenSet(targets.keys)

    init {
        // JDA also validates native payload constraints before any snapshot can be used for dispatch.
        targets.values.forEach { target -> target.metadata().forEach { it.toData() } }
    }

    /** Fresh mutable JDA objects; changing them never changes this manager's routes or definitions. */
    fun build(target: CommandTarget): List<CommandData> = targets[target]?.metadata().orEmpty()

    suspend fun synchronize(target: CommandTarget, mode: SyncMode = SyncMode.Auto): SyncReport = synchronizeCommands(this, target, mode)

    /** Starts the configured one-shot startup sync. CommandListener calls this automatically using its scope. */
    fun startAutoSync(scope: CoroutineScope) = startCommandAutoSync(this, scope)

    suspend fun handle(event: SlashCommandInteractionEvent): DispatchResult = dispatcher.handle(event)

    suspend fun handle(event: UserContextInteractionEvent): DispatchResult = dispatcher.handle(event)

    suspend fun handle(event: MessageContextInteractionEvent): DispatchResult = dispatcher.handle(event)

    suspend fun handle(event: CommandAutoCompleteInteractionEvent): DispatchResult = dispatcher.handle(event)
}

sealed interface DispatchResult {
    data object Handled : DispatchResult
    data object NotRegistered : DispatchResult
}
