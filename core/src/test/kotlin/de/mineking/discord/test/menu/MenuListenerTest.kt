package de.mineking.discord.test.menu

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.MenuListener
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.utils.messages.MessageEditData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class MenuListenerTest {
    private fun MessageEditData.menuListenerTexts() = MessageComponentTree.of(
        components,
    ).findAll(TextDisplay::class.java).map { it.content }

    @Test
    fun `ordinary and ephemeral component interactions update only the event snapshot`() = runTest {
        for (ephemeral in listOf(false, true)) {
            val errors = mutableListOf<Throwable>()
            val runtime = MenuRuntime(errorHandler = { errors += exception })
            val menu = runtime.registerMessageMenu("event-message") {
                var count by state("count", 7)
                val increment = action<ButtonInteractionEvent, Unit>("increment") { count++ }
                text("$count")
                actionRow { button(increment, "+") }
            }
            val initial = runtime.create(menu, testMenuContext())
            val transport = MenuListenerTransport(initial, ephemeral, componentId = initial.customIds.single())
            MenuListener(
                runtime,
                this,
            ).onGenericComponentInteractionCreate(transport.componentEvent())
            coroutineContext.job.children.toList().joinAll()
            assertTrue(errors.isEmpty(), errors.toString())
            assertTrue(transport.reads.isEmpty())
            assertEquals(listOf("deferEdit", "editOriginal"), transport.calls)
            assertEquals(listOf("8"), transport.edits.single().menuListenerTexts())
        }
    }

    @Test
    fun `parameter dispatch uses event bindings rather than newly rendered data`() = runTest {
        var offeredId = 42
        val received = mutableListOf<Int>()
        val errors = mutableListOf<Throwable>()
        val runtime = MenuRuntime(errorHandler = { errors += exception })
        val menu = runtime.registerMessageMenu("event-binding") {
            val choose = action<ButtonInteractionEvent, Int>("choose") { id -> received += id }
            renderOnly { actionRow { button(choose.bind(offeredId), "Choose") } }
        }
        val eventSnapshot = runtime.create(menu, testMenuContext())
        offeredId = 73
        runtime.create(menu, testMenuContext()) // A different rendering does not replace the event's supplied snapshot.
        val transport = MenuListenerTransport(eventSnapshot, componentId = eventSnapshot.customIds.single())
        MenuListener(
            runtime,
            this,
        ).onGenericComponentInteractionCreate(transport.componentEvent())
        coroutineContext.job.children.toList().joinAll()
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals(listOf(42), received)
        assertEquals(listOf("deferEdit"), transport.calls)
        assertTrue(transport.reads.isEmpty())
    }

    @Test
    fun `save only modal submission leaves its deferred reply for the developer to complete`() = runTest {
        var saved = false
        val errors = mutableListOf<Throwable>()
        val runtime = MenuRuntime(errorHandler = { errors += exception })
        val modal = runtime.registerModalMenu("save-only") {
            title("Save")
            text("Form")
            onSubmit {
                delay(1.milliseconds)
                saved = true
            }
        }
        val rendered = runtime.create(modal, testMenuContext())
        val transport = MenuListenerTransport(null, modalId = rendered.id)
        MenuListener(runtime, this).onModalInteraction(transport.modalEvent())
        coroutineContext.job.children.toList().joinAll()
        assertTrue(saved)
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals(listOf("deferReply"), transport.calls)
        assertTrue(transport.edits.isEmpty())
    }

    @Test
    fun `standalone modal submissions work with or without an origin message and never fetch`() = runTest {
        for (sourceKind in listOf("none", "ordinary", "ephemeral")) {
            val errors = mutableListOf<Throwable>()
            val runtime = MenuRuntime(errorHandler = { errors += exception })
            val output = runtime.registerMessageMenu<Int>("modal-output") {
                val count by state("count", fromInput { input })
                text("$count")
                actionRow { button(Action.None, "Value") }
            }
            val modal = runtime.registerModalMenu(
                "event-modal",
                defer = if (sourceKind == "none") Defer.Reply(false) else Defer.Edit,
            ) {
                val count by state("count", 10)
                title("Edit")
                onSubmit {
                    if (sourceKind == "none") replyMenu(output, count + 1) else replaceMenu(output, count + 1)
                }
                text("Form")
            }
            val rendered = runtime.create(modal, testMenuContext())
            val origin = if (sourceKind == "none") {
                null
            } else {
                runtime.create(output, 99, testMenuContext())
            }
            val transport = MenuListenerTransport(origin, sourceKind == "ephemeral", modalId = rendered.id)
            MenuListener(runtime, this).onModalInteraction(transport.modalEvent())
            coroutineContext.job.children.toList().joinAll()
            assertTrue(errors.isEmpty(), errors.toString())
            assertTrue(transport.reads.isEmpty())
            assertEquals(
                listOf(
                    if (origin == null) {
                        "deferReply"
                    } else {
                        "deferEdit"
                    },
                    "editOriginal",
                ),
                transport.calls,
            )
            assertEquals(listOf("11"), transport.edits.single().menuListenerTexts())
        }
    }
}
