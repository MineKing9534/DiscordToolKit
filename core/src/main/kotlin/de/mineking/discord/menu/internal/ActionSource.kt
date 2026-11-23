package de.mineking.discord.menu.internal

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

internal enum class ActionSource {
    Unit,
    Strings,
    Text,
    OptionalText,
    Boolean,
    Attachments,
    Users,
    Roles,
    Mentionables,
    Channels,
    Entities,
    ;

    fun read(interaction: Interaction?): Any = when (this) {
        Text, OptionalText, Boolean, Attachments -> throw InvalidMenuState("This action input requires a modal field")
        Unit -> kotlin.Unit
        Strings -> {
            val event = interaction as? StringSelectInteractionEvent
                ?: throw InvalidMenuState("String select values require a StringSelectInteractionEvent")

            event.values.toList()
        }
        else -> {
            val event = interaction as? EntitySelectInteractionEvent
                ?: throw InvalidMenuState("Entity select values require an EntitySelectInteractionEvent")

            val entities = event.values
                .map { if (it is Member) it.user else it }

            when (this) {
                Users -> entities.map { requireEntity<User>(it) }
                Roles -> entities.map { requireEntity<Role>(it) }
                Channels -> entities.map { requireEntity<GuildChannelUnion>(it) }
                Mentionables -> entities.onEach {
                    if (it !is User && it !is Role) {
                        throw InvalidMenuState("Expected a user or role in mentionable select values")
                    }
                }
                else -> entities.map { requireEntity<IMentionable>(it) }
            }
        }
    }

    fun readModal(mapping: ModalMapping): Any? = when (this) {
        Unit -> kotlin.Unit
        Text -> mapping.asString
        OptionalText -> mapping.asOptionalString
        Boolean -> {
            if (mapping.type == Component.Type.CHECKBOX_GROUP) {
                mapping.asStringList.isNotEmpty()
            } else {
                mapping.asBoolean
            }
        }
        Attachments -> mapping.asAttachmentList.toList()
        Strings -> mapping.asStringList.toList()
        else -> {
            val mentions = mapping.asMentions
            val resolved = (mentions.users + mentions.members.map { it.user } + mentions.roles + mentions.channels).associateBy { it.idLong }
            val values = mapping.asLongList.map { resolved[it] ?: throw InvalidMenuState("Unresolved modal entity") }
            when (this) {
                Users -> values.map { requireEntity<User>(it) }
                Roles -> values.map { requireEntity<Role>(it) }
                Channels -> values.map { requireEntity<GuildChannelUnion>(it) }
                Mentionables -> values.onEach {
                    if (it !is User && it !is Role) throw InvalidMenuState("Expected a user or role")
                }
                else -> values.map { requireEntity<IMentionable>(it) }
            }
        }
    }

    companion object {
        fun forType(type: KType): List<ActionSource> = when (type) {
            typeOf<kotlin.Unit>() -> listOf(Unit)
            typeOf<String>() -> listOf(Text)
            typeOf<String?>() -> listOf(OptionalText)
            typeOf<kotlin.Boolean>() -> listOf(Boolean)
            typeOf<List<Message.Attachment>>() -> listOf(Attachments)
            typeOf<List<String>>() -> listOf(Strings)
            typeOf<List<User>>() -> listOf(Users)
            typeOf<List<Role>>() -> listOf(Roles)
            typeOf<List<GuildChannelUnion>>() -> listOf(Channels)
            typeOf<List<IMentionable>>() -> listOf(Mentionables, Entities)
            else -> emptyList()
        }
    }
}

private inline fun <reified T> requireEntity(value: Any): T = value as? T
    ?: throw InvalidMenuState("Expected ${T::class.java.simpleName} in entity select values")
