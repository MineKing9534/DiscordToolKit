package de.mineking.discord.command

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.internal.declaration.CommandSettingsBuilder
import de.mineking.discord.command.internal.declaration.ContextDefinition
import de.mineking.discord.command.runtime.MessageCommandScope
import de.mineking.discord.command.runtime.UserCommandScope
import net.dv8tion.jda.api.interactions.commands.Command

@CommandDsl
class UserCommandBuilder internal constructor(
    private val settings: CommandSettingsBuilder = CommandSettingsBuilder(),
) : CommandSettingsScope by settings {
    private val lifetime = settings.lifetime
    private var mode: ReplyMode = ReplyMode.Manual
    private var handler: (suspend UserCommandScope.() -> Unit)? = null

    fun execute(replyMode: ReplyMode = ReplyMode.Manual, handler: suspend UserCommandScope.() -> Unit) {
        lifetime.checkOpen()
        check(this.handler == null) { "A user command must have exactly one handler" }
        mode = replyMode
        this.handler = handler
    }

    internal fun finish(name: LocalizedString): ContextDefinition {
        lifetime.close()
        return ContextDefinition(
            name,
            Command.Type.USER,
            mode,
            settings.snapshot(),
            userHandler = requireNotNull(handler) { "Command '$name' has no handler" },
        )
    }
}

@CommandDsl
class MessageCommandBuilder internal constructor(
    private val settings: CommandSettingsBuilder = CommandSettingsBuilder(),
) : CommandSettingsScope by settings {
    private val lifetime = settings.lifetime
    private var mode: ReplyMode = ReplyMode.Manual
    private var handler: (suspend MessageCommandScope.() -> Unit)? = null

    fun execute(replyMode: ReplyMode = ReplyMode.Manual, handler: suspend MessageCommandScope.() -> Unit) {
        lifetime.checkOpen()
        check(this.handler == null) { "A message command must have exactly one handler" }
        mode = replyMode
        this.handler = handler
    }

    internal fun finish(name: LocalizedString): ContextDefinition {
        lifetime.close()
        return ContextDefinition(
            name,
            Command.Type.MESSAGE,
            mode,
            settings.snapshot(),
            messageHandler = requireNotNull(handler) { "Command '$name' has no handler" },
        )
    }
}
