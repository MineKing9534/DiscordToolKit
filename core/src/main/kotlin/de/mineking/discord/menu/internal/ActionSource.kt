package de.mineking.discord.menu.internal

import de.mineking.discord.DiscordColor
import de.mineking.discord.menu.runtime.InvalidMenuState
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.entities.IMentionable
import net.dv8tion.jda.api.entities.Member
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.entities.Role
import net.dv8tion.jda.api.entities.User
import net.dv8tion.jda.api.entities.channel.unions.GuildChannelUnion
import net.dv8tion.jda.api.events.interaction.component.EntitySelectInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent
import net.dv8tion.jda.api.interactions.Interaction
import net.dv8tion.jda.api.interactions.modals.ModalMapping
import kotlin.reflect.KType
import kotlin.reflect.typeOf

internal enum class ActionSource(private val inputType: KType) {
    Unit(typeOf<kotlin.Unit>()) {
        override fun read(interaction: Interaction?) = kotlin.Unit
        override fun readModal(mapping: ModalMapping) = kotlin.Unit
    },
    Strings(typeOf<List<String>>()) {
        override fun read(interaction: Interaction?): List<String> {
            val event = interaction as? StringSelectInteractionEvent
                ?: throw InvalidMenuState("String select values require a StringSelectInteractionEvent")
            return event.values.toList()
        }

        override fun readModal(mapping: ModalMapping) = mapping.asStringList.toList()
    },
    Text(typeOf<String>()) {
        override fun readModal(mapping: ModalMapping) = mapping.asOptionalString
    },
    Boolean(typeOf<kotlin.Boolean>()) {
        override fun readModal(mapping: ModalMapping) =
            if (mapping.type == Component.Type.CHECKBOX_GROUP) mapping.asStringList.isNotEmpty() else mapping.asBoolean
    },
    Color(typeOf<DiscordColor>()) {
        override fun readModal(mapping: ModalMapping) = mapping.asOptionalString?.let {
            DiscordColor(it.removePrefix("#").toInt(16))
        }
    },
    Attachments(typeOf<List<Message.Attachment>>()) {
        override fun readModal(mapping: ModalMapping) = mapping.asAttachmentList.toList()
    },
    Users(typeOf<List<User>>()) {
        override fun read(interaction: Interaction?) = interaction.readEntities { requireEntity<User>(it) }
        override fun readModal(mapping: ModalMapping) = mapping.readEntities { requireEntity<User>(it) }
    },
    Roles(typeOf<List<Role>>()) {
        override fun read(interaction: Interaction?) = interaction.readEntities { requireEntity<Role>(it) }
        override fun readModal(mapping: ModalMapping) = mapping.readEntities { requireEntity<Role>(it) }
    },
    Mentionables(typeOf<List<IMentionable>>()) {
        override fun read(interaction: Interaction?) = interaction.readEntities {
            requireMentionable(it, "Expected a user or role in mentionable select values")
        }

        override fun readModal(mapping: ModalMapping) = mapping.readEntities {
            requireMentionable(it, "Expected a user or role")
        }
    },
    Channels(typeOf<List<GuildChannelUnion>>()) {
        override fun read(interaction: Interaction?) = interaction.readEntities { requireEntity<GuildChannelUnion>(it) }
        override fun readModal(mapping: ModalMapping) = mapping.readEntities { requireEntity<GuildChannelUnion>(it) }
    },
    Entities(typeOf<List<IMentionable>>()) {
        override fun read(interaction: Interaction?) = interaction.readEntities { requireEntity<IMentionable>(it) }
        override fun readModal(mapping: ModalMapping) = mapping.readEntities { requireEntity<IMentionable>(it) }
    },
    ;

    open fun read(interaction: Interaction?): Any = throw InvalidMenuState("This action input requires a modal field")
    abstract fun readModal(mapping: ModalMapping): Any?

    companion object {
        fun forType(type: KType): List<ActionSource> = entries.filter {
            // Ignore only top-level nullability; nullable list elements remain a distinct type.
            it.inputType.classifier == type.classifier && it.inputType.arguments == type.arguments
        }
    }
}

private fun <T> Interaction?.readEntities(convert: (Any) -> T): List<T> {
    val event = this as? EntitySelectInteractionEvent
        ?: throw InvalidMenuState("Entity select values require an EntitySelectInteractionEvent")
    return event.values.map { convert(if (it is Member) it.user else it) }
}

private fun <T> ModalMapping.readEntities(convert: (Any) -> T): List<T> {
    val mentions = asMentions
    val resolved = buildList {
        addAll(mentions.users)
        mentions.members.mapTo(this) { it.user }
        addAll(mentions.roles)
        addAll(mentions.channels)
    }
        .associateBy { it.idLong }
    val values = asLongList.map { resolved[it] ?: throw InvalidMenuState("Unresolved modal entity") }
    return values.map(convert)
}

private fun requireMentionable(value: Any, message: String): IMentionable = when (value) {
    is User -> value
    is Role -> value
    else -> throw InvalidMenuState(message)
}

private inline fun <reified T> requireEntity(value: Any): T = value as? T
    ?: throw InvalidMenuState("Expected ${T::class.java.simpleName} in entity select values")
