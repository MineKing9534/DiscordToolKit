package de.mineking.discord.command.runtime

import de.mineking.discord.await
import de.mineking.discord.command.CommandDsl
import de.mineking.discord.command.CommandRoute
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.ReplyMode
import de.mineking.discord.command.internal.compiled.CompiledCommand
import de.mineking.discord.command.internal.compiled.transport
import de.mineking.discord.command.internal.compiled.validateMapping
import de.mineking.discord.command.option.CommandOption
import de.mineking.discord.interaction.InteractionReplyScope
import de.mineking.discord.menu.message.MessageMenu
import de.mineking.discord.menu.modal.ModalMenu
import de.mineking.discord.menu.runtime.MenuContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.dv8tion.jda.api.events.interaction.command.MessageContextInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.UserContextInteractionEvent
import net.dv8tion.jda.api.interactions.Interaction
import net.dv8tion.jda.api.interactions.callbacks.IModalCallback
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback
import net.dv8tion.jda.api.utils.messages.MessageCreateData
import net.dv8tion.jda.api.utils.messages.MessageEditData
import java.util.IdentityHashMap

/** Invocation-bound execution and responses; no registration or declaration capabilities are inherited. */
@CommandDsl
sealed class CommandScope(
    override val interaction: IReplyCallback,
    override val target: CommandTarget,
    override val logicalPath: String,
    override val route: CommandRoute,
) : CommandContextScope, InteractionReplyScope<Interaction> {
    override val jda get() = interaction.jda
    internal var active = true
    private var pendingDeferral: ReplyMode.Defer? = null
    private var responded = false
    private val responseLock = Mutex()

    internal suspend fun acknowledge(mode: ReplyMode) {
        if (mode is ReplyMode.Defer) {
            interaction.deferReply(mode.ephemeral).await()
            pendingDeferral = mode
        }
    }

    /** Completes this manager's deferral once; subsequent replies are follow-ups. */
    override suspend fun reply(content: String, ephemeral: Boolean?) =
        reply(MessageCreateData.fromContent(content), ephemeral)

    /** Sends the payload and closes it when the response completes. */
    override suspend fun reply(message: MessageCreateData, ephemeral: Boolean?) =
        message.use { sendReply(it, ephemeral, defaultEphemeral = false) }

    /** Renders a menu and sends it through the same deferral and follow-up path as [reply]. */
    suspend fun <I> replyMenu(menu: MessageMenu<I>, input: I, ephemeral: Boolean? = null) {
        checkActive()
        val rendered = menu.runtime.create(menu, input, MenuContext(interaction, jda))
        reply(rendered.toCreateData(), ephemeral)
    }

    suspend fun replyMenu(menu: MessageMenu<Unit>, ephemeral: Boolean? = null) = replyMenu(menu, Unit, ephemeral)

    /** Opens a modal as the initial response. Deferred and already answered commands cannot open modals. */
    suspend fun <I> replyModal(menu: ModalMenu<I>, input: I) {
        responseLock.withLock {
            checkActive()
            check(pendingDeferral == null && !responded && !interaction.isAcknowledged) {
                "Opening a modal must be the initial interaction response"
            }
            val callback = checkNotNull(interaction as? IModalCallback) { "This command interaction does not support modals" }
            val rendered = menu.runtime.create(menu, input, MenuContext(interaction, jda))
            transport { callback.replyModal(rendered).await() }
            responded = true
        }
    }

    suspend fun replyModal(menu: ModalMenu<Unit>) = replyModal(menu, Unit)

    internal suspend fun respondToError(message: MessageCreateData, ephemeral: Boolean?) =
        sendReply(message, ephemeral, defaultEphemeral = true, skipDeferredVisibilityCheck = true)

    private suspend fun sendReply(
        message: MessageCreateData,
        ephemeral: Boolean?,
        defaultEphemeral: Boolean,
        skipDeferredVisibilityCheck: Boolean = false,
    ) {
        responseLock.withLock {
            checkActive()
            val defer = pendingDeferral
            when {
                defer != null -> {
                    if (!skipDeferredVisibilityCheck) {
                        require(ephemeral == null || ephemeral == defer.ephemeral) {
                            "Cannot change a deferred reply's ephemeral status"
                        }
                    }
                    transport { interaction.hook.editOriginal(MessageEditData.fromCreateData(message)).await() }
                    pendingDeferral = null
                }
                responded || interaction.isAcknowledged -> transport {
                    interaction.hook.sendMessage(message).setEphemeral(ephemeral ?: defaultEphemeral).await()
                }
                else -> transport { interaction.reply(message).setEphemeral(ephemeral ?: defaultEphemeral).await() }
            }
            responded = true
        }
    }

    internal fun checkActive() {
        check(active) { "This command invocation is no longer active" }
    }
}

class SlashCommandScope internal constructor(
    override val interaction: SlashCommandInteractionEvent,
    mount: CompiledCommand,
) : CommandScope(interaction, mount.target, mount.logicalPath, mount.route), CommandOptionScope {
    private val definition = requireNotNull(mount.slash)
    private val values = IdentityHashMap<CommandOption<*>, Any?>()

    internal fun validateInput() {
        for (option in definition.options) {
            try {
                val mapping = interaction.getOption(option.name)
                require(mapping != null || !option.required) { "Required option '${option.name}' is missing" }
                mapping?.let { validateMapping(option, it) }
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                throw CommandDecodingException(option.name, cause)
            }
        }
    }

    internal suspend fun <T> read(option: CommandOption<T>): T {
        checkActive()
        require(option.owner === definition.owner) { "Option '${option.definition.name}' belongs to another command" }
        @Suppress("UNCHECKED_CAST")
        if (values.containsKey(option)) return values[option] as T
        val mapping = interaction.getOption(option.definition.name)
        try {
            mapping?.let { validateMapping(option.definition, it) }
            val value = option.decode(this, mapping)
            values[option] = value
            return value
        } catch (cause: CancellationException) {
            throw cause
        } catch (cause: Exception) {
            throw CommandDecodingException(option.definition.name, cause)
        }
    }
}

class UserCommandScope internal constructor(
    override val interaction: UserContextInteractionEvent,
    mount: CompiledCommand,
) : CommandScope(interaction, mount.target, mount.logicalPath, mount.route)

class MessageCommandScope internal constructor(
    override val interaction: MessageContextInteractionEvent,
    mount: CompiledCommand,
) : CommandScope(interaction, mount.target, mount.logicalPath, mount.route)
