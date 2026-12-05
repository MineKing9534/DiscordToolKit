package de.mineking.discord.test.extensions

import de.mineking.discord.extensions.components.requiredCheckbox
import de.mineking.discord.menu.modal.components.label
import de.mineking.discord.menu.modal.modalValue
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.test.menu.modalEvent
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.checkboxgroup.CheckboxGroup
import net.dv8tion.jda.api.components.tree.ComponentTree
import net.dv8tion.jda.api.interactions.modals.ModalMapping
import net.dv8tion.jda.api.utils.data.DataObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RequiredCheckboxTest {
    @Test
    fun `required checkbox routes a Boolean without presentation-time action declarations`() = runTest {
        var calls = 0
        val runtime = MenuRuntime()
        val menu = runtime.registerModalMenu("required-checkbox") {
            title("Terms")
            val accepted = modalValue<Boolean>()
            renderOnly {
                label("Terms") {
                    requiredCheckbox(action = accepted.bind(), label = "Accept", checked = true, description = "Required")
                }
            }
            onSubmit {
                assertTrue(accepted.isPresent())
                assertTrue(accepted.value())
                calls++
            }
        }
        val frame = runtime.create(menu, testMenuContext())
        val group = ComponentTree.of(frame.components).findAll(CheckboxGroup::class.java).single()
        assertEquals(1..1, group.minValues..group.maxValues)
        assertTrue(group.isRequired)
        assertTrue(group.options.single().isDefault)
        assertEquals("Required", group.options.single().description)
        fun incoming(values: List<String>) = frame.modalEvent(
            emptyMap(),
            fields = listOf(
                ModalMapping(
                    null,
                    DataObject.empty(),
                    DataObject.empty().put("id", 0).put("custom_id", checkNotNull(group.customId))
                        .put("type", Component.Type.CHECKBOX_GROUP.key)
                        .put("values", values),
                ),
            ),
        )
        runtime.handleModal(frame.id, testMenuContext(incoming(listOf(group.options.single().value))))
        assertEquals(1, calls)
    }
}
