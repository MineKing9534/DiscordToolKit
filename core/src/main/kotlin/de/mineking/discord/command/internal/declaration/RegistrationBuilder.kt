package de.mineking.discord.command.internal.declaration

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.CommandRegistrationScope
import de.mineking.discord.command.CommandSettingsScope
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.MessageCommandBuilder
import de.mineking.discord.command.RootCommandRegistrationScope
import de.mineking.discord.command.SlashCommandBuilder
import de.mineking.discord.command.SlashCommandGroupScope
import de.mineking.discord.command.UserCommandBuilder
import net.dv8tion.jda.api.entities.Guild
import net.dv8tion.jda.api.interactions.IntegrationType
import net.dv8tion.jda.api.interactions.InteractionContextType
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions

internal open class RegistrationBuilder(protected val lifetime: DeclarationLifetime = DeclarationLifetime()) : CommandRegistrationScope {
    protected val children = mutableListOf<SlashNode>()

    override fun slashCommand(name: String, description: LocalizedString, configure: SlashCommandBuilder.() -> Unit) {
        lifetime.checkOpen()
        val builder = SlashCommandBuilder()
        builder.configure()
        add(builder.finish(name, description))
    }

    override fun slashCommandGroup(name: String, description: LocalizedString, configure: SlashCommandGroupScope.() -> Unit) {
        lifetime.checkOpen()
        val builder = GroupRegistrationBuilder()
        try {
            builder.configure()
            add(builder.finishGroup(name, description))
        } finally {
            builder.lifetime.close()
        }
    }

    private fun add(node: SlashNode) {
        lifetime.checkOpen()
        require(children.none { it.name == node.name }) { "Duplicate logical sibling '${node.name}'" }
        children += node
    }

    internal fun finish(): List<SlashNode> {
        lifetime.close()
        require(children.isNotEmpty()) { "Slash command groups must not be empty" }
        return frozen(children)
    }
}

internal class GroupRegistrationBuilder(
    private val settings: CommandSettingsBuilder = CommandSettingsBuilder(),
) : RegistrationBuilder(settings.lifetime), SlashCommandGroupScope, CommandSettingsScope by settings {
    fun finishGroup(name: String, description: LocalizedString): SlashGroup =
        SlashGroup(name, description, finish(), settings.snapshot())
}

internal class RootRegistrationBuilder(target: CommandTarget) : RegistrationBuilder(), RootCommandRegistrationScope {
    private val contextCommands = mutableListOf<ContextDefinition>()

    override var defaultPermissions: DefaultMemberPermissions = DefaultMemberPermissions.ENABLED
        set(value) {
            lifetime.checkOpen()
            field = value
        }

    override var interactionContexts: Set<InteractionContextType> = if (target is CommandTarget.Guild) {
        setOf(InteractionContextType.GUILD)
    } else {
        setOf(InteractionContextType.GUILD, InteractionContextType.BOT_DM)
    }
        set(value) {
            lifetime.checkOpen()
            field = frozenSet(value)
        }

    override var integrationTypes: Set<IntegrationType> = setOf(IntegrationType.GUILD_INSTALL)
        set(value) {
            lifetime.checkOpen()
            field = frozenSet(value)
        }

    override var nsfw: Boolean = false
        set(value) {
            lifetime.checkOpen()
            field = value
        }

    override fun userCommand(name: LocalizedString, configure: UserCommandBuilder.() -> Unit) {
        lifetime.checkOpen()
        val builder = UserCommandBuilder()
        builder.configure()
        addContext(builder.finish(name))
    }

    override fun messageCommand(name: LocalizedString, configure: MessageCommandBuilder.() -> Unit) {
        lifetime.checkOpen()
        val builder = MessageCommandBuilder()
        builder.configure()
        addContext(builder.finish(name))
    }

    private fun addContext(command: ContextDefinition) {
        require(contextCommands.none { it.name == command.name && it.type == command.type }) { "Duplicate context command '${command.name}'" }
        contextCommands += command
    }

    fun finishTarget(target: CommandTarget): TargetDefinition {
        lifetime.close()
        val settings = RootSettings(defaultPermissions, frozenSet(interactionContexts), frozenSet(integrationTypes), nsfw)
        validateSettings(settings, target)
        return TargetDefinition(
            target,
            settings,
            frozen(children),
            frozen(contextCommands),
        )
    }
}
