package de.mineking.discord.test.menu

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.RenderedMessage
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.modalButton
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.MenuErrorContext
import de.mineking.discord.menu.runtime.MenuErrorHandler
import de.mineking.discord.menu.runtime.MenuErrorStage
import de.mineking.discord.menu.runtime.MenuListener
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import de.mineking.discord.test.replySharedText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.utils.messages.MessageEditData
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class MenuRuntimeTest {
    private fun RenderedMessage.menuRuntimeTexts() = MessageComponentTree.of(components)
        .findAll(TextDisplay::class.java).map { it.content }
    private fun RenderedMessage.menuRuntimeButtonId(label: String) = MessageComponentTree.of(components)
        .findAll(Button::class.java).single { it.label == label }.customId!!

    @Test
    fun `state restores in a completely new runtime without the original input`() = runTest {
        class Input(val start: Int, val unused: Any)
        var initializations = 0
        fun MenuRuntime.definition() = registerMessageMenu<Input>("counter") {
            var count by state(
                "count",
                fromInput {
                    initializations++
                    input.start
                },
            )
            val increment = action<ButtonInteractionEvent, Unit>("increment") { count++ }
            renderOnly {
                text("Count: $count")
                actionRow { button(increment, "+") }
            }
        }
        val runtime = MenuRuntime()
        val first = runtime.definition()
        val initial = runtime.create(first, Input(4, ByteArray(100_000)), testMenuContext())
        val restored = MenuRuntime()
        restored.definition()
        val result = assertIs<MenuResult.Updated>(restored.handle(initial.componentIds, initial.menuRuntimeButtonId("+"), testMenuContext()))
        assertEquals(listOf("Count: 5"), result.message.menuRuntimeTexts())
        assertEquals(1, initializations)
    }

    @Test
    fun `the body runs in two phases but the callback runs once and assignments batch`() = runTest {
        val phases = mutableListOf<MenuPhase>()
        var clicks = 0
        var presentations = 0
        val runtime = MenuRuntime()
        val menu = runtime.registerMessageMenu("phases") {
            phases += phase
            var count by state("count", 0)
            val increment = action<ButtonInteractionEvent, Unit>("increment") {
                delay(1.milliseconds)
                clicks++
                count++
                count++
            }
            renderOnly {
                presentations++
                text("$count")
                actionRow { button(increment, "+") }
            }
        }
        val initial = runtime.create(menu, testMenuContext())
        phases.clear()
        presentations = 0
        val updated = assertIs<MenuResult.Updated>(runtime.handle(initial.componentIds, initial.menuRuntimeButtonId("+"), testMenuContext()))
        assertEquals(listOf(MenuPhase.Handle, MenuPhase.Render), phases)
        assertEquals(1, clicks)
        assertEquals(1, presentations)
        assertEquals(listOf("2"), updated.message.menuRuntimeTexts())
    }

    @Test
    fun `cancellation is not wrapped or reported`() = runTest {
        val cancellation = CancellationException("Cancelled")
        val errors = mutableListOf<Throwable>()
        val runtime = MenuRuntime(errorHandler = { errors += exception })
        val menu = runtime.registerMessageMenu("cancelled") { throw cancellation }
        val failure = assertFailsWith<CancellationException> { runtime.create(menu, testMenuContext()) }
        assertSame(cancellation, failure)
        assertTrue(errors.isEmpty())
    }
}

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

class MenuListenerResponseTest {
    private fun MessageEditData.menuListenerModalReplyTexts() = MessageComponentTree.of(
        components,
    ).findAll(TextDisplay::class.java).map { it.content }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `modal replies precede webhook source updates for ordinary and ephemeral messages`() = runTest {
        for (ephemeral in listOf(false, true)) {
            for (changeState in listOf(false, true)) {
                val errors = mutableListOf<Throwable>()
                val runtime = MenuRuntime(errorHandler = { errors += exception })
                val form = runtime.registerModalMenu("updated-source-form") {
                    title("Edit")
                    text("Form")
                }
                val source = runtime.registerMessageMenu("modal-and-update") {
                    var count by state("count", 0)
                    val open = action<ButtonInteractionEvent, Unit>("open", defer = Defer.None) {
                        if (changeState) count++
                        replyModal(form)
                        if (!changeState) rerender()
                    }
                    text("$count")
                    actionRow { button(open, "Open") }
                }
                val original = runtime.create(source, testMenuContext())
                val acknowledgment = CompletableFuture<Void>()
                val transport = MenuListenerTransport(
                    original,
                    ephemeral = ephemeral,
                    componentId = original.customIds.single(),
                    modalAcknowledgment = acknowledgment,
                )

                MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
                runCurrent()
                assertEquals(listOf("replyModal"), transport.calls)
                assertTrue(transport.edits.isEmpty())
                acknowledgment.complete(null)
                coroutineContext.job.children.toList().joinAll()

                assertTrue(errors.isEmpty(), errors.toString())
                assertEquals(listOf("replyModal", "editMessageById"), transport.calls)
                assertEquals(listOf("456"), transport.editedMessageIds)
                assertEquals(listOf(if (changeState) "1" else "0"), transport.edits.single().menuListenerModalReplyTexts())
                assertEquals(1, transport.modals.size)
                assertTrue(transport.reads.isEmpty())
            }
        }
    }

    @Test
    fun `failed modal acknowledgment does not edit the source message`() = runTest {
        val errors = mutableListOf<Throwable>()
        val runtime = MenuRuntime(errorHandler = { errors += exception })
        val form = runtime.registerModalMenu("failed-ack-form") {
            title("Edit")
            text("Form")
        }
        val source = runtime.registerMessageMenu("failed-modal-ack") {
            val open = action<ButtonInteractionEvent, Unit>("open", defer = Defer.None) {
                replyModal(form)
                rerender()
            }
            actionRow { button(open, "Open") }
        }
        val original = runtime.create(source, testMenuContext())
        val failure = IllegalStateException("Modal acknowledgment failed")
        val transport = MenuListenerTransport(original, componentId = original.customIds.single(), modalFailure = failure)

        MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
        coroutineContext.job.children.toList().joinAll()

        assertSame(failure, errors.single())
        assertEquals(listOf("replyModal"), transport.calls)
        assertTrue(transport.edits.isEmpty())
    }

    @Test
    fun `suspending error handlers report native callback context and use initial replies or followups`() = runTest {
        for (menuHandler in listOf(false, true)) {
            for (defer in listOf(Defer.None, Defer.Edit)) {
                var captured: MenuErrorContext? = null
                var handledBy = ""
                val cause = IllegalArgumentException("Application failure")
                fun handler(source: String): MenuErrorHandler = MenuErrorHandler {
                    delay(1.milliseconds)
                    handledBy = source
                    captured = this
                    reply("Please try again")
                }
                val runtime = MenuRuntime(errorHandler = handler("runtime"))
                val menu = runtime.registerMessageMenu("errors", errorHandler = if (menuHandler) handler("menu") else null) {
                    val fail = action<ButtonInteractionEvent, Unit>("fail", defer = defer) { throw cause }
                    actionRow { button(fail, "Fail") }
                }
                val frame = runtime.create(menu, testMenuContext())
                val transport = MenuListenerTransport(frame, componentId = frame.customIds.single())
                val event = transport.componentEvent()
                MenuListener(runtime, this).onGenericComponentInteractionCreate(event)
                coroutineContext.job.children.toList().joinAll()
                val error = assertNotNull(captured)
                assertSame(cause, error.exception)
                assertSame(event, error.interaction)
                assertEquals(MenuErrorStage.Action, error.stage)
                assertEquals(MenuPhase.Handle, error.phase)
                assertEquals("fail", error.actionKey)
                assertEquals("errors", error.menuId)
                assertEquals(if (menuHandler) "menu" else "runtime", handledBy)
                assertEquals(listOf("Please try again"), transport.replies.map { it.content })
                assertEquals(
                    if (defer == Defer.Edit) listOf("deferEdit", "sendMessage") else listOf("reply"),
                    transport.calls,
                )
                assertTrue(transport.edits.isEmpty())
                assertTrue(transport.reads.isEmpty())
            }
        }
    }
}

class MenuDeferListenerTest {
    private fun MessageEditData.deferListenerTexts() = MessageComponentTree.of(
        components,
    ).findAll(TextDisplay::class.java).map { it.content }

    @Test
    fun `unused deferred replies remain untouched for unchanged updates and rejected replacements`() = runTest {
        for (ephemeral in listOf(false, true)) {
            for (mode in listOf("unchanged", "updated", "replacement")) {
                val errors = mutableListOf<Throwable>()
                val runtime = MenuRuntime(errorHandler = { errors += exception })
                val target = runtime.registerMessageMenu("deferred-target") {
                    text("Done")
                    actionRow { button(Action.None, "Keep") }
                }
                val menu = runtime.registerMessageMenu("deferred-source") {
                    val run = action<ButtonInteractionEvent, Unit>("run", Defer.Reply(ephemeral)) {
                        when (mode) {
                            "updated" -> rerender()
                            "replacement" -> replaceMenu(target)
                        }
                    }
                    text("Source")
                    actionRow { button(run, "Run") }
                }
                val initial = runtime.create(menu, testMenuContext())
                val transport = MenuListenerTransport(initial, ephemeral = ephemeral, componentId = initial.customIds.single())
                MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
                coroutineContext.job.children.toList().joinAll()
                if (mode == "replacement") {
                    val failure = errors.single()
                    assertTrue(failure is IllegalStateException)
                    assertEquals("Replacing a menu requires Defer.None or Defer.Edit", failure.message)
                } else {
                    assertTrue(errors.isEmpty(), errors.toString())
                }
                assertEquals(
                    if (mode == "updated") {
                        listOf("deferReply", "editMessageById")
                    } else {
                        listOf("deferReply")
                    },
                    transport.calls,
                )
                assertEquals(if (mode == "updated") listOf("456") else emptyList(), transport.editedMessageIds)
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `streamed source updates keep the deferred reply while preparation is pending`() = runTest {
        for (cancel in listOf(false, true)) {
            val gate = CompletableDeferred<Unit>()
            val errors = mutableListOf<Throwable>()
            val runtime = MenuRuntime(errorHandler = { errors += exception })
            val target = runtime.registerMessageMenu("pending-target") {
                gate.await()
                text("Done")
                actionRow { button(Action.None, "Keep") }
            }
            val source = runtime.registerMessageMenu("pending-source") {
                val run = action<ButtonInteractionEvent, Unit>("run", Defer.Reply(true)) {
                    async { replyMenu(target) }
                    rerender()
                }
                text("Source")
                actionRow { button(run, "Run") }
            }
            val initial = runtime.create(source, testMenuContext())
            val transport = MenuListenerTransport(initial, ephemeral = true, componentId = initial.customIds.single())
            MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
            runCurrent()
            assertEquals(listOf("deferReply", "editMessageById"), transport.calls)
            if (cancel) {
                coroutineContext.job.children.toList().forEach { it.cancelAndJoin() }
                assertEquals(listOf("deferReply", "editMessageById"), transport.calls)
            } else {
                gate.complete(Unit)
                coroutineContext.job.children.toList().joinAll()
                assertEquals(listOf("deferReply", "editMessageById", "editOriginal"), transport.calls)
            }
            assertTrue(errors.isEmpty(), errors.toString())
            assertEquals(listOf("456"), transport.editedMessageIds)
        }
    }

    @Test
    fun `all four deferral modes acknowledge before the handler and route new replies`() = runTest {
        for (defer in listOf(Defer.None, Defer.Edit, Defer.Reply(false), Defer.Reply(true))) {
            for (explicit in listOf(false, true)) {
                val errors = mutableListOf<Throwable>()
                val runtime = MenuRuntime(errorHandler = { errors += exception })
                val target = runtime.registerMessageMenu("mode-target") {
                    text("Done")
                    actionRow { button(Action.None, "Keep") }
                }
                var acknowledged: Boolean? = null
                val source = runtime.registerMessageMenu("mode-source") {
                    var count by state("count", 0)
                    val run = action<ButtonInteractionEvent, Unit>("run", defer = defer) {
                        acknowledged = interaction.isAcknowledged
                        count++
                        replyMenu(target, ephemeral = if (explicit) (defer as? Defer.Reply)?.ephemeral ?: true else null)
                    }
                    text("$count")
                    actionRow { button(run, "Run") }
                }
                val original = runtime.create(source, testMenuContext())
                val transport = MenuListenerTransport(original, componentId = original.customIds.single())
                MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
                coroutineContext.job.children.toList().joinAll()
                assertTrue(errors.isEmpty(), errors.toString())
                assertEquals(defer != Defer.None, acknowledged)
                assertEquals(
                    when (defer) {
                        Defer.None -> listOf("editMessage", "sendMessage")
                        Defer.Edit -> listOf("deferEdit", "editOriginal", "sendMessage")
                        is Defer.Reply -> listOf("deferReply", "editMessageById", "editOriginal")
                    },
                    transport.calls,
                )
                if (defer is Defer.Reply) {
                    assertEquals(listOf(defer.ephemeral), transport.deferredReplyModes)
                    assertEquals(listOf("1"), transport.edits.first().deferListenerTexts())
                    assertEquals(listOf("Done"), transport.edits.last().deferListenerTexts())
                    assertTrue(transport.replies.isEmpty())
                } else {
                    assertEquals(listOf("1"), transport.edits.single().deferListenerTexts())
                    assertEquals(listOf(explicit), transport.replyModes)
                    assertEquals(1, transport.replies.size)
                }
                assertTrue(transport.reads.isEmpty())
            }
        }
    }

    @Test
    fun `shared text reply scope follows action deferral routing`() = runTest {
        for ((index, defer) in listOf(Defer.None, Defer.Edit, Defer.Reply(false), Defer.Reply(true)).withIndex()) {
            val errors = mutableListOf<Throwable>()
            val runtime = MenuRuntime(errorHandler = { errors += exception })
            val menu = runtime.registerMessageMenu("text-response-$index") {
                var count by state("count", 0)
                text("$count")
                actionRow {
                    button(
                        action<ButtonInteractionEvent, Unit>("respond", defer) {
                            count++
                            replySharedText("Submitted")
                        },
                        "Respond",
                    )
                }
            }
            val initial = runtime.create(menu, testMenuContext())
            val transport = MenuListenerTransport(initial, componentId = initial.customIds.single())
            MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
            coroutineContext.job.children.toList().joinAll()
            assertTrue(errors.isEmpty(), errors.toString())
            when (defer) {
                Defer.None -> {
                    assertEquals(listOf("editMessage", "sendMessage"), transport.calls)
                    assertEquals(listOf("1"), transport.edits.single().deferListenerTexts())
                    assertEquals("Submitted", transport.replies.single().content)
                    assertEquals(listOf(false), transport.replyModes)
                }
                Defer.Edit -> {
                    assertEquals(listOf("deferEdit", "editOriginal", "sendMessage"), transport.calls)
                    assertEquals(listOf("1"), transport.edits.single().deferListenerTexts())
                    assertEquals("Submitted", transport.replies.single().content)
                    assertEquals(listOf(false), transport.replyModes)
                }
                is Defer.Reply -> {
                    assertEquals(listOf("deferReply", "editMessageById", "editOriginal"), transport.calls)
                    assertEquals(defer.ephemeral, transport.deferredReplyModes.single())
                    assertEquals(listOf("1"), transport.edits.first().deferListenerTexts())
                    assertEquals("Submitted", transport.edits.last().content)
                }
            }
        }
    }

    @Test
    fun `modal button submission refreshes the origin even after automatic deferral`() = runTest {
        var acknowledged: Boolean? = null
        var hadReply: Boolean? = null
        val errors = mutableListOf<Throwable>()
        val runtime = MenuRuntime(errorHandler = { errors += exception })
        val menu = runtime.registerMessageMenu("inline-form") {
            var count by state("count", 0)
            text("$count")
            actionRow {
                modalButton("edit", "Edit") {
                    title("Edit")
                    text("Form")
                    onSubmit {
                        acknowledged = interaction.isAcknowledged
                        hadReply = hasReply
                        count++
                    }
                }
            }
        }
        val initial = runtime.create(menu, testMenuContext())
        val opening = MenuListenerTransport(initial, componentId = initial.customIds.single())
        val listener = MenuListener(runtime, this)
        listener.onGenericComponentInteractionCreate(opening.componentEvent())
        coroutineContext.job.children.toList().joinAll()
        assertEquals(listOf("replyModal"), opening.calls)
        val submission = MenuListenerTransport(initial, modalId = opening.modals.single().id)
        listener.onModalInteraction(submission.modalEvent())
        coroutineContext.job.children.toList().joinAll()
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals(true, acknowledged)
        assertEquals(false, hadReply)
        assertEquals(listOf("deferEdit", "editOriginal"), submission.calls)
        assertEquals(listOf("1"), submission.edits.single().deferListenerTexts())
        assertTrue(submission.replies.isEmpty())
        assertTrue(submission.reads.isEmpty())
    }
}
