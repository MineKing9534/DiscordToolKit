package de.mineking.discord.test.menu.components

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.ComponentTransformationMode
import de.mineking.discord.menu.components.stringSelect
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.components.withComponentTransformer
import de.mineking.discord.menu.components.disabledIf
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.container
import de.mineking.discord.menu.runtime.MenuExecutionException
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.selections.StringSelectMenu
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.ComponentTree
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class ComponentContextTest {
    @Test
    fun `disabled scopes compose and false does not reenable controls`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("disabled") {
            val noop = action<GenericInteractionCreateEvent, Unit>("noop") { }
            disabledIf(true) {
                container {
                    actionRow {
                        button(noop, "Inherited")
                        disabledIf(true) { button(noop, "Still inherited") }
                        disabledIf(false) { button(noop, "False scope") }
                        button(noop, "False flag", disabled = false)
                        button(noop, "Restored parent")
                    }
                    actionRow { stringSelect(action<List<String>>("select") { }) { option("one", "One") } }
                    component(ActionRow.of(Button.link("https://example.com", "Raw")))
                }
            }
            disabledIf(false) { actionRow { button(noop, "Outside") } }
        }
        val message = runtime.create(menu, testMenuContext())
        val tree = MessageComponentTree.of(message.components)
        val flags = tree.findAll(Button::class.java).associate { it.label to it.isDisabled }
        assertEquals(
            mapOf(
                "Inherited" to true,
                "Still inherited" to true,
                "False scope" to true,
                "False flag" to true,
                "Restored parent" to true,
                "Raw" to true,
                "Outside" to false,
            ),
            flags,
        )
        assertTrue(tree.findAll(StringSelectMenu::class.java).single().isDisabled)
    }
}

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

    @Test
    fun `disabled flags are recalculated from state after an action`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("dynamic-disabled") {
            var count by state("count", 0)
            val increment = action("increment") { count++ }
            actionRow {
                button(increment, "Increment")
                button(Action.None, "Availability", disabled = count == 0)
            }
        }
        val initial = runtime.create(menu, testMenuContext())
        val before = MessageComponentTree.of(initial.components).findAll(Button::class.java)
        assertTrue(before.single { it.label == "Availability" }.isDisabled)
        val updated = assertIs<MenuResult.Updated>(
            runtime.handle(initial.componentIds, checkNotNull(before.single { it.label == "Increment" }.customId), testMenuContext()),
        ).message
        val after = MessageComponentTree.of(updated.components).findAll(Button::class.java)
        assertFalse(after.single { it.label == "Availability" }.isDisabled)
    }
}

class MarkdownTextTest {
    @Test
    fun `component text escapes markdown by default and supports raw content`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("component-text-raw") {
            text("**escaped**")
            text("**raw**", raw = true)
        }

        val message = runtime.create(menu, testMenuContext())
        assertEquals(
            listOf("\\*\\*escaped\\*\\*", "**raw**"),
            MessageComponentTree.of(message.components).findAll(TextDisplay::class.java).map { it.content },
        )
    }

    @Test
    fun `markdown text renders one component and updates with persistent state`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("markdown-counter") {
            var count by state("count", 0)
            val increment = action<ButtonInteractionEvent, Unit>("increment") { count++ }
            text {
                heading("Counter")
                paragraph {
                    bold {
                        delay(1.milliseconds)
                        +"Count: $count"
                    }
                }
            }
            actionRow { button(increment, "Increment") }
        }
        val initial = runtime.create(menu, testMenuContext())
        assertEquals(
            listOf("# Counter\n**Count: 0**\n\n"),
            MessageComponentTree.of(initial.components).findAll(TextDisplay::class.java).map { it.content },
        )
        val updated = assertIs<MenuResult.Updated>(
            runtime.handle(initial.componentIds, initial.customIds.single(), testMenuContext()),
        ).message
        assertEquals(
            listOf("# Counter\n**Count: 1**\n\n"),
            MessageComponentTree.of(updated.components).findAll(TextDisplay::class.java).map { it.content },
        )
        assertEquals(1, updated.componentIds.size)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SelectsTest {
    @Test
    fun `empty selects have a disabled dummy option even in an enabled context`() = runTest {
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("empty-selects") {
            val noop = action<List<String>>("noop") { }
            actionRow { stringSelect(noop) { } }
            disabledIf(true) {
                disabledIf(false) {
                    actionRow { stringSelect(noop, "Nothing to choose", range = 2..5) { } }
                }
            }
        }
        val message = runtime.create(menu, testMenuContext())
        val selects = MessageComponentTree.of(message.components).findAll(StringSelectMenu::class.java)
        assertEquals(2, selects.size)
        selects.forEach {
            assertTrue(it.isDisabled)
            assertEquals(1, it.options.size)
            assertTrue(it.options.single().label.isNotBlank())
            assertTrue(it.options.single().value.isNotBlank())
            assertEquals(1, it.minValues)
            assertEquals(1, it.maxValues)
        }
        assertEquals("Nothing to choose", selects.last().placeholder)
    }
}
