package de.mineking.discord.test.menu.modal

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.modal.components.label
import de.mineking.discord.menu.modal.components.textInput
import de.mineking.discord.menu.modal.modalValue
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import de.mineking.discord.test.menu.fieldIds
import de.mineking.discord.test.menu.modalEvent
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.modals.Modal
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModalFragmentationTest {
    private fun modalFragmentationPayload(size: Int): String {
        val random = Random(42)
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        return buildString { repeat(size * 3) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }

    private fun Modal.modalFragmentationInputIds() = componentTree.findAll(ICustomId::class.java).mapNotNull { it.customId }

    @Test
    fun `modal snapshots use input IDs and restore after restart with shuffled fields`() = runTest {
        val stored = modalFragmentationPayload(120)
        var received: List<String>? = null
        fun MenuRuntime.form() = registerModalMenu("fragmented") {
            title("Form")
            val data by state("data", stored)
            val first = modalValue<String> { label("First") { textInput(it.bind()) } }
            val second = modalValue<String> { label("Second") { textInput(it.bind()) } }
            onSubmit { received = listOf(data, first.value(), second.value()) }
        }
        val firstRuntime = MenuRuntime()
        val frame = firstRuntime.create(firstRuntime.form(), testMenuContext())
        val ids = frame.modalFragmentationInputIds()
        assertTrue(frame.id.startsWith("dm."))
        assertEquals(100, frame.id.length)
        assertTrue((ids + frame.id).all { it.length <= 100 })
        val restored = MenuRuntime().also { it.form() }
        assertEquals(Defer.Reply(false), restored.deferral(frame.id, frame.fieldIds().reversed()))

        restored.handleModal(frame.id, testMenuContext(frame.modalEvent(linkedMapOf(ids[1] to "Two", ids[0] to "One"))))

        assertEquals(listOf(stored, "One", "Two"), received)
    }
}
