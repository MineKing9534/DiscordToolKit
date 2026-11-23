package de.mineking.discord.test.command

import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.components.MessageTopLevelComponent
import net.dv8tion.jda.api.entities.Guild
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.interactions.AutoCompleteQuery
import net.dv8tion.jda.api.interactions.DiscordLocale
import net.dv8tion.jda.api.interactions.commands.Command
import net.dv8tion.jda.api.interactions.commands.CommandAutoCompleteInteraction
import net.dv8tion.jda.api.interactions.commands.OptionMapping
import net.dv8tion.jda.api.interactions.commands.SlashCommandInteraction
import net.dv8tion.jda.api.interactions.commands.build.CommandData
import net.dv8tion.jda.api.interactions.commands.localization.LocalizationMap
import net.dv8tion.jda.api.modals.Modal
import net.dv8tion.jda.api.utils.messages.MessageCreateData
import net.dv8tion.jda.api.utils.messages.MessageData
import net.dv8tion.jda.api.utils.messages.MessageEditData
import java.lang.reflect.Proxy
import java.util.EnumSet
import java.util.concurrent.CompletableFuture

internal data class CommandReply(
    val operation: String,
    val content: String,
    var ephemeral: Boolean,
    val components: List<MessageTopLevelComponent> = emptyList(),
    val componentsV2: Boolean = false,
)

/** Strict, local native-event and REST doubles. No JDA implementation classes are used. */
internal class CommandTransport {
    var name = "audit"
    var status = JDA.Status.CONNECTED
    var onListenerAdded: (() -> Unit)? = null
    val listeners = mutableListOf<Any>()
    val syncReceivers = mutableListOf<String>()
    val requestedGuilds = mutableListOf<Long>()
    var group: String? = null
    var subcommand: String? = null
    var guildId: Long? = null
    var guildCommand = false
    var acknowledged = false
    var options: List<OptionMapping> = emptyList()
    var focused: AutoCompleteQuery? = null
    var failure: Throwable? = null
    var responseCompletion: CompletableFuture<Any?>? = null
    var remote: List<Command> = emptyList()
    val calls = mutableListOf<String>()
    val replies = mutableListOf<CommandReply>()
    val modals = mutableListOf<Modal>()
    private var deferredEphemeral = false
    val writes = mutableListOf<CommandData>()
    val completions = mutableListOf<List<Command.Choice>>()
    val jda: JDA by lazy { proxy(JDA::class.java) }
    private val guild: Guild by lazy { proxy(Guild::class.java) }

    fun slash(): SlashCommandInteractionEvent {
        val interaction = proxy(SlashCommandInteraction::class.java)
        return object : SlashCommandInteractionEvent(jda, 1, interaction) {
            // The default implementation casts deferReply() to JDA's concrete REST action.
            override fun reply(data: MessageCreateData) = interaction.reply(data)
        }
    }
    fun autocomplete() = CommandAutoCompleteInteractionEvent(jda, 1, proxy(CommandAutoCompleteInteraction::class.java))

    fun remote(data: CommandData): Command = proxy(Command::class.java) { method, _ ->
        when (method) {
            "getName" -> data.name
            "getType" -> data.type
            "getDescription" -> (data as net.dv8tion.jda.api.interactions.commands.build.SlashCommandData).description
            "getNameLocalizations" -> LocalizationMap { }.apply { setTranslations(data.nameLocalizations.toMap()) }
            "getDescriptionLocalizations" -> LocalizationMap { }.apply {
                (data as? net.dv8tion.jda.api.interactions.commands.build.SlashCommandData)
                    ?.descriptionLocalizations?.toMap()?.let(::setTranslations)
            }
            "getDefaultPermissions" -> data.defaultPermissions
            "getContexts" -> EnumSet.copyOf(data.contexts)
            "getIntegrationTypes" -> EnumSet.copyOf(data.integrationTypes)
            "isNSFW" -> data.isNSFW
            "getOptions", "getSubcommands", "getSubcommandGroups" -> emptyList<Any>()
            else -> error("Unexpected remote command method $method")
        }
    }

    private fun <T> proxy(
        type: Class<T>,
        response: CommandReply? = null,
        custom: ((String, Array<out Any?>?) -> Any?)? = null,
    ): T {
        @Suppress("UNCHECKED_CAST")
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { self, method, args ->
            when (method.name) {
                "equals" -> self === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(self)
                "toString" -> "Test${type.simpleName}"
                else -> if (custom != null) {
                    custom(method.name, args)
                } else {
                    when (method.name) {
                        "getJDA" -> jda
                        "getStatus" -> status
                        "getResponseTotal" -> 1L
                        "addEventListener" -> {
                            listeners.addAll((args!![0] as Array<*>).filterNotNull())
                            onListenerAdded?.invoke()
                            null
                        }
                        "removeEventListener" -> {
                            listeners.removeAll((args!![0] as Array<*>).filterNotNull().toSet())
                            null
                        }
                        "getChannelIdLong" -> 123L
                        "getName" -> name
                        "getCommandType" -> Command.Type.SLASH
                        "getType" -> net.dv8tion.jda.api.interactions.InteractionType.COMMAND
                        "getIdLong", "getCommandIdLong" -> guildId ?: 1L
                        "getSubcommandGroup" -> group
                        "getSubcommandName" -> subcommand
                        "getGuild" -> guildId?.let { guild }
                        "getGuildById" -> guild.also { requestedGuilds += args!![0] as Long }
                        "isGuildCommand" -> guildCommand
                        "isAcknowledged" -> acknowledged
                        "getOptions" -> options
                        "getOption" -> options.find { it.name == args!![0] }
                        "getFocusedOption" -> requireNotNull(focused)
                        "getUserLocale", "getGuildLocale" -> DiscordLocale.ENGLISH_US
                        "getHook" -> proxy(method.returnType)
                        "deferReply", "reply", "replyChoices" -> {
                            acknowledged = true
                            calls += method.name
                            if (method.name == "reply") {
                                val message = args!![0] as MessageCreateData
                                val reply = CommandReply(method.name, message.content, false, message.components, message.isUsingComponentsV2)
                                replies += reply
                                return@newProxyInstance proxy(method.returnType, response = reply)
                            }
                            if (method.name == "replyChoices") {
                                @Suppress("UNCHECKED_CAST")
                                completions += args!![0] as List<Command.Choice>
                            }
                            proxy(method.returnType)
                        }
                        "replyModal" -> {
                            acknowledged = true
                            calls += method.name
                            modals += args!![0] as Modal
                            proxy(method.returnType)
                        }
                        "editOriginal", "sendMessage" -> {
                            calls += method.name
                            val message = args!![0]
                            val content = when (message) {
                                is MessageCreateData -> message.content
                                is MessageEditData -> checkNotNull(message.content)
                                else -> error("Unexpected reply data $message")
                            }
                            val components = when (message) {
                                is MessageCreateData -> message.components
                                is MessageEditData -> message.components
                                else -> emptyList()
                            }
                            val componentsV2 = (message as? MessageData)?.isUsingComponentsV2 ?: false
                            val reply = CommandReply(
                                method.name,
                                content,
                                method.name == "editOriginal" && deferredEphemeral,
                                components,
                                componentsV2,
                            )
                            replies += reply
                            proxy(method.returnType, response = reply)
                        }
                        "retrieveCommands" -> {
                            syncReceivers += type.simpleName
                            calls += method.name
                            proxy(method.returnType)
                        }
                        "upsertCommand" -> {
                            syncReceivers += type.simpleName
                            calls += method.name
                            writes += args!![0] as CommandData
                            proxy(method.returnType)
                        }
                        "updateCommands" -> {
                            syncReceivers += type.simpleName
                            calls += method.name
                            proxy(method.returnType)
                        }
                        "addCommands" -> {
                            @Suppress("UNCHECKED_CAST")
                            writes += args!![0] as Collection<CommandData>
                            self
                        }
                        "setEphemeral" -> {
                            val ephemeral = args!![0] as Boolean
                            if (response == null) deferredEphemeral = ephemeral else response.ephemeral = ephemeral
                            self
                        }
                        "submit" -> failure?.let { CompletableFuture.failedFuture<Any>(it) }
                            ?: responseCompletion?.takeIf { response != null }
                            ?: CompletableFuture.completedFuture(if (calls.lastOrNull() == "retrieveCommands") remote else null)
                        else -> error("Unexpected ${type.simpleName}.${method.name}")
                    }
                }
            }
        } as T
    }
}
