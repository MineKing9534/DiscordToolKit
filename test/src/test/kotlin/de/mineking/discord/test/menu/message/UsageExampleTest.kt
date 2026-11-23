package de.mineking.discord.test.menu.message

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.container
import de.mineking.discord.menu.modal.ModalMenu
import de.mineking.discord.menu.modal.components.label
import de.mineking.discord.menu.modal.components.textInput
import de.mineking.discord.menu.modal.modalValue
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.MenuResult
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import de.mineking.discord.test.menu.modalEvent
import de.mineking.discord.test.menu.testMenuContext
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertIs

class UsageExampleTest {
    private data class CounterInput(val count: Int = 0, val label: String = "Counter")

    @Test
    fun `message and modal menus initialize and navigate independently`() = runTest {
        val runtime = MenuRuntime()
        lateinit var rename: ModalMenu<CounterInput>
        val counter = runtime.registerMessageMenu<CounterInput>("counter") {
            var count by state("count", fromInput { input.count })
            val label by state("label", fromInput { input.label })
            val increment = action<ButtonInteractionEvent, Unit>("increment") { count++ }
            val edit = action<ButtonInteractionEvent, Unit>(
                "rename",
                defer = Defer.None,
            ) { replyModal(rename, CounterInput(count, label)) }
            renderOnly {
                container {
                    text("**$label:** $count")
                    actionRow {
                        button(increment, "+")
                        button(edit, "Rename")
                    }
                }
            }
        }
        rename = runtime.registerModalMenu<CounterInput>("rename") {
            val count by state("count", fromInput { input.count })
            val oldLabel by state("oldLabel", fromInput { input.label })
            title("Rename counter")
            val name = modalValue<String>("name")
            label("Name") { textInput(action = name.bind(), value = oldLabel, maxLength = 30) }
            onSubmit {
                replyMenu(
                    counter,
                    CounterInput(count, name.value()),
                )
            }
        }
        val modal = runtime.create(rename, CounterInput(5), testMenuContext())
        val nameId = modal.componentTree.findAll(ICustomId::class.java).single().customId!!
        val reply = assertIs<MenuResult.ReplyMenu>(
            runtime.handleModal(modal.id, testMenuContext(modal.modalEvent(mapOf(nameId to "New")))),
        )
        assertFalse(reply.replace)
    }
}
