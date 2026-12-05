package de.mineking.discord.test.menu

import de.mineking.discord.menu.action
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.plus
import de.mineking.discord.menu.runtime.MenuListener
import de.mineking.discord.menu.runtime.MenuRuntime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MenuActionConcurrencyTest {
    @Test
    fun `child failure is reported once cancels siblings and does not roll back source`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val errors = mutableListOf<Throwable>()
        var siblingCancelled = false
        val runtime = MenuRuntime(errorHandler = { errors += exception })
        val details = runtime.registerMessageMenu("details") {
            gate.await()
            error("Details failed")
        }
        val source = runtime.registerMessageMenu("source") {
            val open = action("open") {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        siblingCancelled = true
                    }
                }
                async { replyMenu(details) }
                rerender()
            }
            actionRow { button(open, "Open") }
        }
        val initial = runtime.create(source, testMenuContext())
        val transport = MenuListenerTransport(initial, componentId = initial.customIds.single())
        MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
        runCurrent()
        assertEquals(1, transport.edits.size)
        gate.complete(Unit)
        coroutineContext.job.children.toList().joinAll()
        assertTrue(siblingCancelled)
        assertEquals("Details failed", errors.single().message)
        assertEquals(1, transport.edits.size)
        assertTrue(transport.replies.isEmpty())
    }

    @Test
    fun `caller cancellation cancels reply preparation and siblings without reporting an error`() = runTest {
        var cleaned = false
        var siblingCancelled = false
        val runtime = MenuRuntime()
        val details = runtime.registerMessageMenu("details") {
            try {
                awaitCancellation()
            } finally {
                cleaned = true
            }
        }
        val source = runtime.registerMessageMenu("source") {
            val open = action("open") {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        siblingCancelled = true
                    }
                }
                async { replyMenu(details) }
            }
            actionRow { button(open, "Open") }
        }
        val initial = runtime.create(source, testMenuContext())
        val handling = launch { runtime.handle(initial.componentIds, initial.customIds.single(), testMenuContext()) }
        runCurrent()
        handling.cancelAndJoin()
        assertTrue(cleaned)
        assertTrue(siblingCancelled)
    }
}
