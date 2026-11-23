package de.mineking.discord.example

import de.mineking.discord.extensions.installDiscordToolKit
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.globalAction
import de.mineking.discord.menu.message.MessageMenu
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.modal.components.label
import de.mineking.discord.menu.modal.components.textInput
import de.mineking.discord.menu.modal.modalValue
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import net.dv8tion.jda.api.JDABuilder
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.components.tree.ComponentTree
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import java.security.MessageDigest
import java.util.Locale
import kotlin.random.Random

/** Manual Discord/JDA round-trip probe; never run by the offline tests. */
suspend fun main(): Unit = coroutineScope {
    val jda = JDABuilder.createDefault(System.getenv("TOKEN")).build().awaitReady()
    installDiscordToolKit(jda, this) {
        val menu = menus { unicodeWireEdgeMenu() }
        commands {
            global {
                slashCommand("wire-edge", "Verify Unicode custom IDs and numeric modal routes") {
                    execute { replyMenu(menu, 0) }
                }
            }
            autoSync()
        }
    }
    awaitCancellation()
}

private fun noise(size: Int): String = Random(32768).let { random ->
    buildString { repeat(size) { append((33 + random.nextInt(90)).toChar()) } }
}

private fun digest(value: Any): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toString().toByteArray()).take(8).joinToString("") { "%02x".format(Locale.ROOT, it) }

private fun fields(components: List<Component>) = ComponentTree.of(components)
    .findAll(Component::class.java).filterIsInstance<ICustomId>()
    .map { (it as Component).uniqueId to checkNotNull(it.customId) }

fun MenuRuntime.unicodeWireEdgeMenu(): MessageMenu<Int> {
    val runtime = this
    val forms = listOf("Small modal dm." to 16, "Fragmented modal dm." to 360).map { (title, size) ->
        lateinit var form: de.mineking.discord.menu.modal.ModalMenu<Unit>
        form = registerModalMenu("wire-form-$size", defer = Defer.Reply(true)) {
            title(title)
            val payload by state("payload", noise(size))
            val first = modalValue<String>("first")
            val second = modalValue<String>("second")
            label("Enter wire ✓") { textInput(first.bind()) }
            label("Enter 終") { textInput(second.bind()) }
            onSubmit {
                check(payload == noise(size))
                check(first.value() == "wire ✓" && second.value() == "終")
                val expected = runtime.create(form, context)
                check(interaction.modalId == expected.id)
                check(interaction.values.map { it.uniqueId to it.customId }.sortedBy { it.first } == fields(expected.components).sortedBy { it.first })
                reply("PASS modal $size ${digest(fields(expected.components))}", true)
            }
        }
        title to form
    }
    var globals = 0
    lateinit var menu: MessageMenu<Int>
    val global = globalAction<ButtonInteractionEvent, String>("wire-global") { capture ->
        check(capture == noise(40))
        val expected = runtime.create(menu, 0, context)
        check(fields(interaction.message.components) == expected.componentIds.map { it.uniqueId to it.customId })
        globals++
        reply("PASS global $globals ${digest(interaction.message.components)}", true)
    }
    menu = registerMessageMenu<Int>("wire-edge") {
        val count by state("count", fromInput { input })
        val payload by state("payload", noise(360))
        val local = action<ButtonInteractionEvent, String>("wire-local") { capture ->
            check(payload == noise(360) && capture == noise(40))
            val expected = runtime.create(menu, count, context)
            val returned = fields(interaction.message.components)
            check(returned == expected.componentIds.map { it.uniqueId to it.customId })
            reply("PASS local $count ${digest(returned)}", true)
        }
        actionRow {
            button(local.bind(noise(40)), "Local")
            button(global.bind(noise(40)), "Global")
            button(local.bind(noise(40)), "Local continuation")
            for ((title, form) in forms) button(action("open-$title", defer = Defer.None) { replyModal(form) }, title)
        }
    }
    return menu
}
