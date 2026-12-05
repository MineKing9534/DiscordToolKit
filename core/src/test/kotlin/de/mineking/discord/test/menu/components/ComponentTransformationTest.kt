package de.mineking.discord.test.menu.components

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.components.ComponentTransformationMode
import de.mineking.discord.menu.components.withComponentTransformer
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.container
import de.mineking.discord.menu.runtime.MenuExecutionException
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.tree.ComponentTree
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class ComponentTransformationTest {
    @Test
    fun `native children transform once before a replacement parent and siblings keep their scope`() = runTest {
        val visited = mutableListOf<String>()
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("native-transform") {
            withComponentTransformer({ component ->
                when (component) {
                    is Button -> {
                        visited += component.label
                        component.withLabel(component.label + " transformed")
                    }
                    is ActionRow -> {
                        visited += ComponentTree.of(listOf(component)).findAll(Button::class.java).single().label
                        component.withComponents(component.components)
                    }
                    else -> component
                }
            }, ComponentTransformationMode.Replace) {
                component(ActionRow.of(Button.link("https://example.com", "Native")))
                actionRow { button(Action.None, "DSL") }
            }
            actionRow { button(Action.None, "Outside") }
        }
        val message = runtime.create(menu, testMenuContext())
        assertEquals(listOf("Native", "Native transformed", "DSL", "DSL transformed"), visited)
        assertEquals(
            listOf("Native transformed", "DSL transformed", "Outside"),
            MessageComponentTree.of(message.components).findAll(Button::class.java).map { it.label },
        )
    }

    @Test
    fun `transformers cannot replace numeric or custom IDs`() = runTest {
        for (numeric in listOf(false, true)) {
            val runtime = MenuRuntime()
            val menu = runtime.registerMessageMenu("readonly-ids") {
                withComponentTransformer({ component ->
                    if (component is Button) {
                        if (numeric) component.withUniqueId(component.uniqueId + 1) else component.withCustomId("changed")
                    } else {
                        component
                    }
                }, ComponentTransformationMode.Replace) {
                    actionRow { button(Action.None, "Bound") }
                }
            }
            val error = assertFailsWith<MenuExecutionException> { runtime.create(menu, testMenuContext()) }
            assertEquals(
                if (numeric) "Component transformations must preserve numeric IDs" else "Component transformations must preserve custom IDs",
                assertIs<IllegalArgumentException>(error.cause).message,
            )
        }
    }

    @Test
    fun `composition modes select parent first local first or replacement and siblings restore`() = runTest {
        val parentInputs = mutableListOf<String>()
        val childInputs = mutableListOf<String>()
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("transform-composition") {
            withComponentTransformer({ component ->
                if (component is Button) {
                    parentInputs += component.label
                    component.withLabel(component.label + "P")
                } else {
                    component
                }
            }, mode = ComponentTransformationMode.ParentFirst) {
                container {
                    actionRow {
                        button(Action.None, "Parent")
                        withComponentTransformer({ component ->
                            if (component is Button) {
                                childInputs += component.label
                                component.withLabel(component.label + "C")
                            } else {
                                component
                            }
                        }, mode = ComponentTransformationMode.ParentFirst) { button(Action.None, "Nested") }
                        withComponentTransformer({ component ->
                            if (component is Button) component.withLabel(component.label + "C") else component
                        }, mode = ComponentTransformationMode.LocalFirst) { button(Action.None, "Local") }
                        withComponentTransformer({ component ->
                            if (component is Button) component.withLabel(component.label + "R") else component
                        }, mode = ComponentTransformationMode.Replace) { button(Action.None, "Replace") }
                        button(Action.None, "Restored")
                    }
                }
            }
            actionRow { button(Action.None, "Outside") }
        }
        val message = runtime.create(menu, testMenuContext())
        val labels = ComponentTree.of(message.components).findAll(Button::class.java).map { it.label }
        assertEquals(listOf("ParentP", "NestedPC", "LocalCP", "ReplaceR", "RestoredP", "Outside"), labels)
        assertEquals(listOf("Parent", "Nested", "LocalC", "Restored"), parentInputs)
        assertEquals(listOf("NestedP"), childInputs)
    }
}
