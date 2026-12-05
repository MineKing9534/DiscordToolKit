package de.mineking.discord.test.menu

import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.ref
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

class StateReferencesTest {
    @Test
    fun `inferred state references and delegated aliases survive a runtime restart`() = runTest {
        var initialized = 0
        fun MenuRuntime.definition() = registerMessageMenu("state-refs") {
            val count by state {
                initialized++
                1
            }
            val reference = count.ref
            assertEquals("count", reference.key.path)
            var alias by count.ref
            val increment = action("increment") {
                yield()
                assertSame(reference, count.ref)
                count.ref.value++
                alias++
            }
            text("$count/$alias")
            actionRow { button(increment, "Increment") }
        }
        val original = MenuRuntime()
        val before = original.definition()
        val initial = original.create(before, testMenuContext())
        val restarted = MenuRuntime()
        restarted.definition()
        val updated = assertIs<MenuResult.Updated>(
            restarted.handle(initial.componentIds, initial.customIds.single(), testMenuContext()),
        ).message
        assertEquals("3/3", MessageComponentTree.of(updated.components).findAll(TextDisplay::class.java).single().content)
        assertEquals(1, initialized)
    }
}
