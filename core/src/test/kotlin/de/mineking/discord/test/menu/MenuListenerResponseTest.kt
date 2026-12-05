package de.mineking.discord.test.menu

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuErrorContext
import de.mineking.discord.menu.runtime.MenuErrorHandler
import de.mineking.discord.menu.runtime.MenuErrorStage
import de.mineking.discord.menu.runtime.MenuListener
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.utils.messages.MessageEditData
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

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
