package de.mineking.discord.test.menu

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.globalAction
import de.mineking.discord.menu.message.RenderedMessage
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.plus
import de.mineking.discord.menu.runtime.MenuListener
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MenuGlobalActionTest {
    private fun RenderedMessage.globalActionButtonId(label: String) = MessageComponentTree.of(components)
        .findAll(Button::class.java).single { it.label == label }.customId!!

    @Test
    fun `mixed local and global stream survives restart and nonprefixed clicks with large captures`() = runTest {
        val globalBytes = Random(42).nextBytes(150)
        val localBytes = Random(43).nextBytes(60)
        val received = mutableListOf<ByteArray>()
        var declarations = 0
        fun MenuRuntime.definition(): de.mineking.discord.menu.message.MessageMenu<Unit> {
            val global = globalAction<ButtonInteractionEvent, ByteArray>("large-global") { received += it }
            val ping = globalAction<ButtonInteractionEvent>("ping") {}
            return registerMessageMenu("mixed-stream") {
                declarations++
                var count by state("count", 7)
                val local = action<ButtonInteractionEvent, ByteArray>("local") {
                    received += it
                    count++
                }
                text("$count")
                actionRow {
                    button(local.bind(localBytes), "Local")
                    button(global.bind(globalBytes), "Global")
                    button(ping, "Ping")
                    button(Action.None, "None")
                    button(Action.None, "More capacity")
                }
            }
        }
        val first = MenuRuntime()
        val original = first.create(first.definition(), testMenuContext())
        assertEquals(1, original.customIds.count { it.startsWith("dk.") })
        assertEquals(original.customIds.size, original.customIds.distinct().size)
        assertFalse(original.globalActionButtonId("Global").startsWith("dk."))
        assertTrue(original.customIds.all { it.length <= 100 })
        val errors = mutableListOf<Throwable>()
        val restarted = MenuRuntime(errorHandler = { errors += exception })
        restarted.definition()
        val before = declarations
        val transport = MenuListenerTransport(original, componentId = original.globalActionButtonId("Global"))
        MenuListener(restarted, this).onGenericComponentInteractionCreate(transport.componentEvent())
        coroutineContext.job.children.toList().joinAll()
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals(listOf("deferEdit"), transport.calls)
        assertContentEquals(globalBytes, received.single())
        assertEquals(before, declarations, "Global routing must not reconstruct the local menu")
        assertEquals(Defer.Edit, restarted.deferral(original.componentIds.reversed(), original.globalActionButtonId("Local")))
        assertIs<MenuResult.Updated>(restarted.handle(original.componentIds.reversed(), original.globalActionButtonId("Local"), testMenuContext()))
        assertContentEquals(localBytes, received.last())
        assertEquals(MenuResult.Unchanged, restarted.handle(original.componentIds, original.globalActionButtonId("None"), testMenuContext()))
    }
}
