package de.mineking.discord.menu.internal

import de.mineking.discord.DiscordColor
import de.mineking.discord.menu.runtime.InvalidMenuState
import de.mineking.discord.test.menu.entitySelectEvent
import de.mineking.discord.test.menu.stringSelectEvent
import de.mineking.discord.test.menu.testUser
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.entities.IMentionable
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.entities.Role
import net.dv8tion.jda.api.entities.User
import net.dv8tion.jda.api.entities.channel.unions.GuildChannelUnion
import net.dv8tion.jda.api.interactions.modals.ModalMapping
import net.dv8tion.jda.api.utils.data.DataObject
import kotlin.reflect.typeOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ActionSourceTest {
    @Test
    fun `every source is registered for its input type in routing order`() {
        assertEquals(listOf(ActionSource.Unit), ActionSource.forType(typeOf<Unit>()))
        assertEquals(listOf(ActionSource.Text), ActionSource.forType(typeOf<String>()))
        assertEquals(listOf(ActionSource.Text), ActionSource.forType(typeOf<String?>()))
        assertEquals(listOf(ActionSource.Boolean), ActionSource.forType(typeOf<Boolean>()))
        assertEquals(listOf(ActionSource.Strings), ActionSource.forType(typeOf<List<String>>()))
        assertEquals(listOf(ActionSource.Attachments), ActionSource.forType(typeOf<List<Message.Attachment>>()))
        assertEquals(listOf(ActionSource.Users), ActionSource.forType(typeOf<List<User>>()))
        assertEquals(listOf(ActionSource.Roles), ActionSource.forType(typeOf<List<Role>>()))
        assertEquals(listOf(ActionSource.Channels), ActionSource.forType(typeOf<List<GuildChannelUnion>>()))
        assertEquals(listOf(ActionSource.Color), ActionSource.forType(typeOf<DiscordColor>()))
        assertEquals(listOf(ActionSource.Color), ActionSource.forType(typeOf<DiscordColor?>()))
        assertEquals(listOf(ActionSource.Mentionables, ActionSource.Entities), ActionSource.forType(typeOf<List<IMentionable>>()))
        assertEquals(emptyList(), ActionSource.forType(typeOf<Int>()))
        assertEquals(listOf(ActionSource.Boolean), ActionSource.forType(typeOf<Boolean?>()))
        assertEquals(emptyList(), ActionSource.forType(typeOf<List<String?>>()))
        assertEquals(listOf(ActionSource.Strings), ActionSource.forType(typeOf<List<String>?>()))
    }

    @Test
    fun `modal-only sources reject interaction input`() {
        val modalSources = listOf(
            ActionSource.Text,
            ActionSource.Boolean,
            ActionSource.Color,
            ActionSource.Attachments,
        )
        modalSources.forEach { source ->
            val error = assertFailsWith<InvalidMenuState> { source.read(null) }
            assertEquals("This action input requires a modal field", error.message)
        }
        assertEquals(Unit, ActionSource.Unit.read(null))
    }

    @Test
    fun `select sources read and validate interaction values`() {
        assertEquals(listOf("one", "two"), ActionSource.Strings.read(stringSelectEvent(listOf("one", "two"))))
        val user = testUser()
        val event = entitySelectEvent(listOf(user))
        for (source in listOf(ActionSource.Users, ActionSource.Mentionables, ActionSource.Entities)) {
            assertEquals(listOf(user), source.read(event))
        }
        assertFailsWith<InvalidMenuState> { ActionSource.Roles.read(event) }
        assertFailsWith<InvalidMenuState> { ActionSource.Channels.read(event) }
        assertFailsWith<InvalidMenuState> { ActionSource.Strings.read(event) }
        assertFailsWith<InvalidMenuState> { ActionSource.Users.read(null) }
    }

    @Test
    fun `modal readers preserve text and color nullability`() {
        val filled = mapping("#12ab34")
        assertEquals("#12ab34", ActionSource.Text.readModal(filled))
        assertEquals(DiscordColor(0x12ab34), ActionSource.Color.readModal(filled))
        assertEquals(DiscordColor(0), ActionSource.Color.readModal(mapping("000000")))
        assertNull(ActionSource.Text.readModal(mapping(null)))
        assertNull(ActionSource.Color.readModal(mapping(null)))
        assertEquals(Unit, ActionSource.Unit.readModal(filled))
    }

    @Test
    fun `boolean reader supports checkboxes and single-option groups`() {
        assertEquals(true, ActionSource.Boolean.readModal(mapping(null, checked = true)))
        assertEquals(false, ActionSource.Boolean.readModal(mapping(null)))
        assertEquals(true, ActionSource.Boolean.readModal(mapping(null, Component.Type.CHECKBOX_GROUP, listOf("checked"))))
        assertEquals(false, ActionSource.Boolean.readModal(mapping(null, Component.Type.CHECKBOX_GROUP)))
        assertEquals(listOf("one"), ActionSource.Strings.readModal(mapping(null, selections = listOf("one"))))
    }

    private fun mapping(
        value: String?,
        type: Component.Type = Component.Type.TEXT_INPUT,
        selections: List<String> = emptyList(),
        checked: Boolean = false,
    ): ModalMapping = object : ModalMapping(
        null,
        DataObject.empty(),
        DataObject.empty().put("id", 1).put("custom_id", "field").put("type", type.key),
    ) {
        override fun getAsString(): String = checkNotNull(value)
        override fun getAsOptionalString(): String? = value
        override fun getAsStringList(): List<String> = selections
        override fun getAsBoolean(): Boolean = checked
    }
}
