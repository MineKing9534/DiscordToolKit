package de.mineking.discord.example

import de.mineking.discord.command.CommandRegistrationScope
import de.mineking.discord.command.option.required
import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.extensions.SwitchEmojis
import de.mineking.discord.extensions.components.neutralSwitch
import de.mineking.discord.extensions.installDiscordToolKit
import de.mineking.discord.extensions.localization.localizeForUser
import de.mineking.discord.extensions.localization.localizedWith
import de.mineking.discord.extensions.localization.translation
import de.mineking.discord.localization.LocalizationBundle
import de.mineking.discord.localization.runtime.TranslationManager
import de.mineking.discord.localization.source.yaml.YamlCatalogLoader
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.disabledIf
import de.mineking.discord.menu.components.onlyIf
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.MessageMenu
import de.mineking.discord.menu.message.components.MessageComponentScope
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.container
import de.mineking.discord.menu.message.components.modalButton
import de.mineking.discord.menu.modal.components.label
import de.mineking.discord.menu.modal.components.textInput
import de.mineking.discord.menu.modal.modalValue
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.MutableState
import de.mineking.discord.menu.state.ref
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import net.dv8tion.jda.api.JDABuilder
import net.dv8tion.jda.api.components.actionrow.ActionRowChildComponent
import net.dv8tion.jda.api.interactions.DiscordLocale

suspend fun main() {
    coroutineScope {
        val jda = JDABuilder.createDefault(System.getenv("TOKEN"))
            .build().awaitReady()

        installDiscordToolKit(jda, this) {
            translation(TranslationManager(DiscordLocale.ENGLISH_US, YamlCatalogLoader.resources()))

            emojis {
                register(SwitchEmojis)
            }

            val counterMenu = menus {
                counterMenu()
            }

            commands {
                global {
                    counterCommand(counterMenu)
                }

                autoSync()
            }
        }

        try {
            awaitCancellation()
        } finally {
            jda.shutdown()
        }
    }
}

context(_: DiscordToolKitContext<*>)
private fun CommandRegistrationScope.counterCommand(menu: MessageMenu<Int>) = localizedWith<CommandBundle> {
    slashCommand("counter", localized { description() }) {
        val initial = integerOption("test", localized { optionDescription() }, required())

        execute {
            replyMenu(menu, initial.value())
        }
    }
}

context(_: DiscordToolKitContext<*>)
private fun MenuRuntime.counterMenu() = registerMessageMenu<Int>("counter") {
    localizeForUser()

    val count by state(fromInput { input })
    val enabled by state(true)

    val localization = translation<MenuBundle> {
        count { count }
    }

    container {
        text {
            h1(localization.title())
            raw(localization.message())
        }

        actionRow {
            disabledIf(!enabled) {
                counter(count.ref)
            }

            neutralSwitch(enabled.ref)
        }
    }
}

context(_: DiscordToolKitContext<*>)
private fun MessageComponentScope<ActionRowChildComponent>.counter(state: MutableState<Int>) {
    var count by state
    val localization = translation<CounterBundle>()

    button(
        action("decrement") { count-- },
        label = localization.decrementLabel(),
        disabled = onlyIf(count <= 0),
    )

    modalButton("set", label = localization.modalOpenLabel()) {
        title(localization.modalTitle())
        val value = modalValue<String> {
            label(localization.modalFieldLabel()) {
                textInput(it.bind(), placeholder = "$count")
            }
        }

        onSubmit {
            count = value.value().toInt()
        }
    }

    button(action("increment") { count++ }, label = localization.incrementLabel())
}

@LocalizationBundle("counter")
interface CounterBundle {
    fun incrementLabel(): String
    fun decrementLabel(): String

    fun modalOpenLabel(): String
    fun modalTitle(): String
    fun modalFieldLabel(): String
}

@LocalizationBundle("command", ".test")
interface CommandBundle {
    fun description(): String
    fun optionDescription(): String
}

@LocalizationBundle("menu", ".test")
interface MenuBundle {
    val count: Int

    fun title(): String
    fun message(): String
}
