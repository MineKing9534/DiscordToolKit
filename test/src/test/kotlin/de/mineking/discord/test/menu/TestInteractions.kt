package de.mineking.discord.test.menu

import de.mineking.discord.menu.components.ComponentId
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.selections.EntitySelectMenu
import net.dv8tion.jda.api.components.selections.StringSelectMenu
import net.dv8tion.jda.api.entities.IMentionable
import net.dv8tion.jda.api.entities.User
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.EntitySelectInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent
import net.dv8tion.jda.api.interactions.DiscordLocale
import net.dv8tion.jda.api.interactions.components.buttons.ButtonInteraction
import net.dv8tion.jda.api.interactions.components.selections.EntitySelectInteraction
import net.dv8tion.jda.api.interactions.components.selections.StringSelectInteraction
import net.dv8tion.jda.api.interactions.modals.ModalInteraction
import net.dv8tion.jda.api.interactions.modals.ModalMapping
import net.dv8tion.jda.api.modals.Modal
import net.dv8tion.jda.api.utils.data.DataObject
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy

/** Native event wrappers with only interaction payload data; these doubles never perform REST requests. */
internal fun buttonEvent(locale: DiscordLocale = DiscordLocale.ENGLISH_US): ButtonInteractionEvent =
    ButtonInteractionEvent(testJda(), 0, payload(ButtonInteraction::class.java, emptyList<Any>(), locale))

internal fun stringSelectEvent(values: List<String>): StringSelectInteractionEvent =
    StringSelectInteractionEvent(testJda(), 0, payload(StringSelectInteraction::class.java, values))

internal fun entitySelectEvent(values: List<IMentionable>): EntitySelectInteractionEvent =
    EntitySelectInteractionEvent(testJda(), 0, payload(EntitySelectInteraction::class.java, values))

internal fun testUser(): User = payload(User::class.java, emptyList<Any>())

internal fun Modal.fieldIds(): List<ComponentId> = componentTree.findAll(ICustomId::class.java).mapNotNull {
    it.customId?.let { id -> ComponentId((it as Component).uniqueId, id) }
}

internal fun Modal.modalEvent(
    values: Map<String, String>,
    selections: Map<String, List<String>> = emptyMap(),
    fields: List<ModalMapping> = emptyList(),
): ModalInteractionEvent = modalEvent(values, selections, fields, fieldIds(), id)

internal fun modalEvent(
    values: Map<String, String>,
    selections: Map<String, List<String>> = emptyMap(),
    fields: List<ModalMapping> = emptyList(),
    ids: List<ComponentId> = emptyList(),
    modalId: String = "modal",
): ModalInteractionEvent {
    fun numericId(id: String) = ids.singleOrNull { it.customId == id }?.uniqueId ?: 0
    val mappings = values.map { (key, value) ->
        ModalMapping(
            null,
            DataObject.empty(),
            DataObject.empty().put("id", numericId(key)).put("type", 4)
                .put("custom_id", key).put("value", value),
        )
    }
    val selects = selections.map { (key, selected) ->
        ModalMapping(
            null,
            DataObject.empty(),
            DataObject.empty().put(
                "id",
                numericId(key),
            ).put("type", Component.Type.STRING_SELECT.key)
                .put("custom_id", key).put("values", selected),
        )
    }
    val numbered = fields.map { field ->
        object : ModalMapping(
            null,
            DataObject.empty(),
            DataObject.empty().put("id", numericId(field.customId)).put("custom_id", field.customId).put("type", field.type.key),
        ) {
            override fun getUniqueId() = numericId(field.customId)
            override fun getCustomId() = field.customId
            override fun getType() = field.type
            override fun getAsString() = field.asString
            override fun getAsOptionalString() = field.asOptionalString
            override fun getAsBoolean() = field.asBoolean
            override fun getAsStringList() = field.asStringList
            override fun getAsLongList() = field.asLongList
            override fun getAsMentions() = field.asMentions
            override fun getAsAttachmentList() = field.asAttachmentList
        }
    }
    return ModalInteractionEvent(testJda(), 0, payload(ModalInteraction::class.java, mappings + selects + numbered, modalId = modalId))
}

private fun testJda(): JDA = payload(JDA::class.java, emptyList<Any>())

@Suppress("UNCHECKED_CAST")
private fun <T> payload(type: Class<T>, values: List<*>, locale: DiscordLocale = DiscordLocale.ENGLISH_US, modalId: String = "modal"): T =
    Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { self, method, args ->
        when (method.name) {
            "toString" -> "Test${type.simpleName}"
            "hashCode" -> System.identityHashCode(self)
            "equals" -> self === args?.firstOrNull()
            "getIdLong" -> 42L
            "getChannelIdLong" -> 123L
            "getMessageIdLong" -> 456L
            "getComponentId" -> "control"
            "getModalId" -> modalId
            "getComponentType" -> when (type) {
                ButtonInteraction::class.java -> Component.Type.BUTTON
                StringSelectInteraction::class.java -> Component.Type.STRING_SELECT
                else -> Component.Type.USER_SELECT
            }
            "getComponent", "getButton", "getSelectMenu" -> when (type) {
                ButtonInteraction::class.java -> Button.secondary("control", "Button")
                StringSelectInteraction::class.java -> StringSelectMenu.create(
                    "control",
                ).addOption("One", "one").build()
                else -> EntitySelectMenu.create("control", EntitySelectMenu.SelectTarget.USER).build()
            }
            "getValues" -> values
            "getUserLocale" -> locale
            "isAcknowledged" -> false
            else -> {
                check(method.isDefault) { "Unexpected test interaction call: ${method.name}" }
                InvocationHandler.invokeDefault(self, method, *(args ?: emptyArray()))
            }
        }
    } as T
