package de.mineking.discord.command

import de.mineking.discord.command.internal.declaration.DeclarationLifetime
import de.mineking.discord.command.internal.declaration.RootRegistrationBuilder
import de.mineking.discord.command.internal.declaration.frozenSet
import de.mineking.discord.command.internal.sync.AutoSyncConfiguration
import de.mineking.discord.command.runtime.CommandErrorHandler
import de.mineking.discord.command.runtime.CommandManager
import de.mineking.discord.command.runtime.SyncMode
import net.dv8tion.jda.api.JDA

/** Accumulates registrations until [build] seals the builder and creates an immutable manager. */
@CommandDsl
class CommandManagerBuilder(
    private val jda: JDA,
    private val errorHandler: CommandErrorHandler = CommandErrorHandler.Default,
) {
    private val lifetime = DeclarationLifetime()
    private val targets = linkedMapOf<CommandTarget, RootRegistrationBuilder>()
    private var autoSync: AutoSyncConfiguration? = null

    /** Enables one startup sync when the command listener starts; null targets selects every configured target. */
    fun autoSync(mode: SyncMode = SyncMode.Auto, targets: Set<CommandTarget>? = null) {
        lifetime.checkOpen()
        autoSync = AutoSyncConfiguration(mode, targets?.let(::frozenSet))
    }

    fun global(configure: RootCommandRegistrationScope.() -> Unit) = register(CommandTarget.Global, configure)

    fun guild(id: Long, configure: RootCommandRegistrationScope.() -> Unit) = register(CommandTarget.Guild(id), configure)

    fun register(target: CommandTarget, configure: RootCommandRegistrationScope.() -> Unit) {
        lifetime.checkOpen()
        targets.getOrPut(target) { RootRegistrationBuilder(target) }.configure()
    }

    fun build(): CommandManager {
        lifetime.checkOpen()
        lifetime.close()
        val definitions = targets.map { (target, builder) -> builder.finishTarget(target) }
        return CommandManager(jda, definitions, errorHandler, autoSync)
    }
}

/** Builds an immutable command manager from a single configuration block, without synchronizing Discord. */
fun commandManager(
    jda: JDA,
    errorHandler: CommandErrorHandler = CommandErrorHandler.Default,
    configure: CommandManagerBuilder.() -> Unit,
): CommandManager = CommandManagerBuilder(jda, errorHandler).apply(configure).build()
