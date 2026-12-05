package de.mineking.discord.test.menu.components

import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
