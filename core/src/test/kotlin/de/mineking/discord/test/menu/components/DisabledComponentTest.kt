package de.mineking.discord.test.menu.components

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.components.ComponentTransformationMode
import de.mineking.discord.menu.components.disabledIf
import de.mineking.discord.menu.components.withComponentTransformer
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import kotlin.test.Test
import kotlin.test.assertEquals

class DisabledComponentTest {
    @Test
    fun `disabled scopes compose with presentation transforms and allow explicit overrides`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("disabled-transforms") {
            withComponentTransformer({ component ->
                if (component is Button) component.withLabel(component.label + "!") else component
            }, ComponentTransformationMode.ParentFirst) {
                disabledIf(true) {
                    actionRow {
                        button(Action.None, "Inherited")
                        withComponentTransformer({ component ->
                            if (component is Button) component.withDisabled(false) else component
                        }, ComponentTransformationMode.ParentFirst) { button(Action.None, "Override") }
                        withComponentTransformer({ it }, ComponentTransformationMode.Replace) {
                            button(Action.None, "Replace")
                        }
                        button(Action.None, "Restored")
                    }
                }
                actionRow { button(Action.None, "Outside") }
            }
        }
        val message = runtime.create(menu, testMenuContext())
        val flags = MessageComponentTree.of(message.components).findAll(Button::class.java)
            .associate { it.label to it.isDisabled }
        assertEquals(
            mapOf("Inherited!" to true, "Override!" to false, "Replace" to false, "Restored!" to true, "Outside!" to false),
            flags,
        )
    }
}
