package de.mineking.discord.test.menu

import de.mineking.discord.menu.DeferredValue
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.lazy
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.CacheKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.time.Duration.Companion.milliseconds

class DeferredValueTest {
    @Test
    fun `handler reconstruction gets default while action and render share provider result`() = runTest {
        val runtime = MenuRuntime()
        val key = CacheKey<DeferredValue<String>>()
        var providerCalls = 0
        var reconstructionReads = 0
        var actionValue: String? = null
        var retained: DeferredValue<String>? = null
        val menu = runtime.registerMessageMenu("deferred-value") {
            val deferred = cache(key) {
                lazy("default") {
                    delay(1.milliseconds)
                    "provided-${++providerCalls}"
                }
            }
            retained = deferred
            if (phase == MenuPhase.Handle) {
                assertEquals("default", deferred.await())
                reconstructionReads++
            }
            val read = action("read") {
                actionValue = deferred.await()
                rerender() // Exercise reuse in the final render of this transaction.
            }
            if (phase == MenuPhase.Render) {
                text(deferred.await(), raw = true)
            }
            actionRow { button(read, "Read") }
        }

        val initial = runtime.create(menu, testMenuContext())
        assertEquals(1, providerCalls)
        val staleRead = try {
            checkNotNull(retained).await()
            null
        } catch (failure: IllegalStateException) {
            failure
        }
        assertEquals(
            "Deferred values may only be awaited during their declaring interaction",
            staleRead?.message,
        )
        val buttonId = checkNotNull(
            MessageComponentTree.of(initial.components).findAll(Button::class.java).single().customId,
        )
        val updated = assertIs<MenuResult.Updated>(
            runtime.handle(initial.componentIds, buttonId, testMenuContext()),
        ).message

        assertEquals(1, reconstructionReads)
        assertEquals("provided-2", actionValue)
        assertEquals(2, providerCalls)
        assertEquals(
            "provided-2",
            MessageComponentTree.of(updated.components).findAll(TextDisplay::class.java).single().content,
        )
    }

    @Test
    fun `failed provider result is cached for subsequent awaits`() = runTest {
        val runtime = MenuRuntime()
        val key = CacheKey<DeferredValue<String>>()
        val expectedFailure = IllegalStateException("provider failed")
        val failures = mutableListOf<Throwable>()
        var providerCalls = 0
        val menu = runtime.registerMessageMenu("deferred-failure") {
            val deferred = cache(key) {
                lazy("default") {
                    providerCalls++
                    throw expectedFailure
                }
            }
            val read = action("read") {
                repeat(2) {
                    try {
                        deferred.await()
                    } catch (failure: IllegalStateException) {
                        failures += failure
                    }
                }
            }
            actionRow { button(read, "Read") }
        }

        val initial = runtime.create(menu, testMenuContext())
        val buttonId = checkNotNull(
            MessageComponentTree.of(initial.components).findAll(Button::class.java).single().customId,
        )

        assertEquals(
            MenuResult.Unchanged,
            runtime.handle(initial.componentIds, buttonId, testMenuContext()),
        )
        assertEquals(1, providerCalls)
        assertEquals(2, failures.size)
        assertSame(expectedFailure, failures[0])
        assertSame(failures[0], failures[1])
    }
}
