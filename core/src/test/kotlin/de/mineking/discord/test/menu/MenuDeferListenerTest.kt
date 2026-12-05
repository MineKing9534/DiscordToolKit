package de.mineking.discord.test.menu

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.modalButton
import de.mineking.discord.menu.runtime.MenuListener
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import de.mineking.discord.test.replySharedText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.utils.messages.MessageEditData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
