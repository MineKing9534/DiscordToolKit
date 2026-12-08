package de.mineking.discord.test.menu

import de.mineking.discord.menu.message.RenderedMessage
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.MessageTopLevelComponent
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.entities.MessageEmbed
import net.dv8tion.jda.api.entities.MessageType
import net.dv8tion.jda.api.entities.SelfUser
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.interactions.DiscordLocale
import net.dv8tion.jda.api.interactions.components.buttons.ButtonInteraction
import net.dv8tion.jda.api.interactions.modals.ModalInteraction
import net.dv8tion.jda.api.modals.Modal
import net.dv8tion.jda.api.requests.restaction.interactions.MessageEditCallbackAction
import net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction
import net.dv8tion.jda.api.utils.messages.MessageCreateData
import net.dv8tion.jda.api.utils.messages.MessageEditData
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture

/** Event and transport doubles; any message retrieval is an explicit test failure. */
internal class MenuListenerTransport(
    private val snapshot: RenderedMessage?,
    private val ephemeral: Boolean = false,
    private val componentId: String? = null,
    private val modalId: String? = null,
    private val interactionValues: List<*> = emptyList<Any>(),
    private val modalFailure: Throwable? = null,
    private val webhookEditFailure: Throwable? = null,
    private val webhookEditFailureCall: Int? = null,
    private val firstWebhookEditCompletion: CompletableFuture<*>? = null,
    private val modalAcknowledgment: CompletableFuture<*>? = null,
    private val components: List<MessageTopLevelComponent>? = snapshot?.components,
    private val attachments: List<Message.Attachment> = emptyList(),
) {
    val reads = mutableListOf<String>()
    val calls = mutableListOf<String>()
    val edits = mutableListOf<MessageEditData>()
    val editedMessageIds = mutableListOf<String>()
    val replies = mutableListOf<MessageCreateData>()
    val modals = mutableListOf<Modal>()
    val replyModes = mutableListOf<Boolean>()
    val deferredReplyModes = mutableListOf<Boolean>()
    var webhookEditCalls = 0
    private var acknowledged = false
    val jda: JDA by lazy { proxy(JDA::class.java) as JDA }
    private val bot: SelfUser by lazy { proxy(SelfUser::class.java) as SelfUser }
    private val channel: MessageChannelUnion by lazy {
        proxy(
            MessageChannelUnion::class.java,
        ) as MessageChannelUnion
    }
    private val message: Message? by lazy { components?.let { proxy(Message::class.java) as Message } }

    private fun initialReply(data: MessageCreateData): ReplyCallbackAction {
        acknowledged = true
        calls += "reply"
        replies += data
        return proxy(ReplyCallbackAction::class.java) as ReplyCallbackAction
    }

    private fun initialEdit(data: MessageEditData): MessageEditCallbackAction {
        acknowledged = true
        calls += "editMessage"
        edits += data
        return proxy(MessageEditCallbackAction::class.java) as MessageEditCallbackAction
    }

    fun componentEvent() = object : ButtonInteractionEvent(
        jda,
        1,
        proxy(ButtonInteraction::class.java) as ButtonInteraction,
    ) {
        override fun reply(data: MessageCreateData) = initialReply(data)
        override fun editMessage(data: MessageEditData) = initialEdit(data)
    }
    fun modalEvent() = object : ModalInteractionEvent(
        jda,
        1,
        proxy(ModalInteraction::class.java) as ModalInteraction,
    ) {
        override fun reply(data: MessageCreateData) = initialReply(data)
        override fun editMessage(data: MessageEditData) = initialEdit(data)
    }

    private fun proxy(
        type: Class<*>,
        deferredReplyIndex: Int? = null,
        failure: Throwable? = null,
        completion: CompletableFuture<*>? = null,
    ): Any = Proxy.newProxyInstance(
        type.classLoader,
        arrayOf(type),
    ) { self, method, args ->
        when (method.name) {
            "toString" -> "Test${type.simpleName}"
            "hashCode" -> System.identityHashCode(self)
            "equals" -> self === args?.firstOrNull()
            "getJDA" -> jda
            "getSelfUser", "getAuthor", "getUser" -> bot
            "getMessage" -> message
            "getChannel", "getMessageChannel" -> channel
            "getIdLong" -> {
                when (type) {
                    SelfUser::class.java -> 1L
                    Message::class.java -> 456L
                    MessageChannelUnion::class.java -> 123L
                    else -> 789L
                }
            }

            "getChannelIdLong" -> 123L
            "getMessageIdLong" -> 456L
            "getComponentTree" -> MessageComponentTree.of(requireNotNull(components))
            "getComponents" -> requireNotNull(components)
            "getType" -> MessageType.DEFAULT
            "getEmbeds" -> emptyList<MessageEmbed>()
            "getAttachments" -> attachments
            "getContentRaw" -> ""
            "isUsingComponentsV2" -> true
            "isSuppressedEmbeds" -> false
            "getComponentId" -> requireNotNull(componentId)
            "getComponentType" -> Component.Type.BUTTON
            "getModalId" -> requireNotNull(modalId)
            "getValues" -> interactionValues
            "getUserLocale" -> DiscordLocale.ENGLISH_US
            "isEphemeral" -> ephemeral
            "isAcknowledged" -> acknowledged
            "getHook" -> proxy(method.returnType)

            "retrieveMessageById", "retrieveOriginal" -> {
                reads += method.name
                error("The listener must not fetch a message")
            }

            "replyModal" -> {
                acknowledged = true
                calls += method.name
                modals += args!![0] as Modal
                proxy(method.returnType, failure = modalFailure, completion = modalAcknowledgment)
            }

            "deferEdit", "deferReply" -> {
                acknowledged = true
                calls += method.name
                if (method.name == "deferReply") {
                    val index = deferredReplyModes.size
                    deferredReplyModes += args?.firstOrNull() as? Boolean ?: false
                    proxy(method.returnType, deferredReplyIndex = index)
                } else {
                    proxy(method.returnType)
                }
            }

            "deleteOriginal" -> {
                check(acknowledged) { "Deleting a response requires acknowledgment" }
                calls += method.name
                proxy(method.returnType)
            }

            "editMessage" -> {
                check(!ephemeral) { "Ephemeral sources require the interaction webhook" }
                calls += "editSource"
                edits += args!![0] as MessageEditData
                proxy(method.returnType)
            }

            "editMessageById" -> {
                check(acknowledged) { "Webhook edits must follow acknowledgment" }
                calls += method.name
                webhookEditCalls++
                editedMessageIds += args!![0].toString()
                edits += args[1] as MessageEditData
                val editFailure = if (webhookEditFailureCall == null || webhookEditFailureCall == webhookEditCalls) webhookEditFailure else null
                proxy(
                    method.returnType,
                    failure = editFailure,
                    completion = if (webhookEditCalls == 1) firstWebhookEditCompletion else null,
                )
            }

            "editOriginal" -> {
                calls += method.name
                if (args!![0] is MessageEditData) edits += args[0] as MessageEditData
                proxy(method.returnType)
            }

            "reply", "sendMessage" -> {
                calls += method.name
                replies += args!![0] as MessageCreateData
                proxy(method.returnType)
            }

            "applyData" -> {
                when (val data = args!![0]) {
                    is MessageEditData -> {
                        edits += data
                    }

                    is MessageCreateData -> {
                        replies += data
                    }
                }
                self
            }

            "setEphemeral" -> {
                val value = args!![0] as Boolean
                if (deferredReplyIndex != null) {
                    deferredReplyModes[deferredReplyIndex] = value
                } else {
                    replyModes += value
                }
                self
            }

            "submit" -> {
                completion ?: if (failure == null) CompletableFuture.completedFuture(null) else CompletableFuture.failedFuture<Any?>(failure)
            }

            else -> {
                error("Unexpected transport call: ${type.simpleName}.${method.name}")
            }
        }
    }
}
