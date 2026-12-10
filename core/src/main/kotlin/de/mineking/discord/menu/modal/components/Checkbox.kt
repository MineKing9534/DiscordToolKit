package de.mineking.discord.menu.modal.components

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.Action
import de.mineking.discord.menu.DeclarationScope
import de.mineking.discord.menu.MenuDsl
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.actionComponent
import de.mineking.discord.menu.components.resolveCountRange
import de.mineking.discord.menu.internal.ActionSource
import de.mineking.discord.menu.internal.ComponentAction
import de.mineking.discord.menu.runtime.MenuPhase
import net.dv8tion.jda.api.components.checkbox.Checkbox
import net.dv8tion.jda.api.components.checkboxgroup.CheckboxGroup
import net.dv8tion.jda.api.components.checkboxgroup.CheckboxGroupOption
import net.dv8tion.jda.api.components.radiogroup.RadioGroup
import net.dv8tion.jda.api.components.radiogroup.RadioGroupOption
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent

/** Ordered options shared by modal checkbox and radio groups. */
@MenuDsl
class GroupOptionScope internal constructor(parent: DeclarationScope) : DeclarationScope by parent {
    private data class Option(
        val label: String,
        val value: String,
        val description: String?,
        val default: Boolean,
    )

    private val options = mutableListOf<Option>()

    fun option(value: String, label: String, description: String? = null, default: Boolean = false) {
        options += Option(label, value, description, default)
    }

    fun option(option: CheckboxGroupOption) {
        options += Option(option.label, option.value, option.description, option.isDefault)
    }

    fun option(option: RadioGroupOption) {
        options += Option(option.label, option.value, option.description, option.isDefault)
    }

    internal fun buildCheckboxOptions(): List<CheckboxGroupOption> = options.map {
        CheckboxGroupOption.of(it.label, it.value, it.description, it.default)
    }

    internal fun buildRadioOptions(): List<RadioGroupOption> = options.map {
        RadioGroupOption.of(it.label, it.value, it.description, it.default)
    }
}

fun ComponentScope<Checkbox>.checkbox(action: Action<ModalInteractionEvent, Boolean>, checked: Boolean = false) {
    actionComponent(action.component(ActionSource.Boolean)) { id, uniqueId ->
        Checkbox.of(id, checked).withUniqueId(uniqueId)
    }
}

suspend fun ComponentScope<CheckboxGroup>.checkboxGroup(
    action: Action<ModalInteractionEvent, List<String>>,
    range: ClosedRange<Int> = 1..1,
    required: Boolean = true,
    content: suspend GroupOptionScope.() -> Unit,
) = actionCheckboxGroup(action.component(ActionSource.Strings), range, required, content)

private suspend fun ComponentScope<CheckboxGroup>.actionCheckboxGroup(
    action: ComponentAction,
    range: ClosedRange<Int>,
    required: Boolean,
    content: suspend GroupOptionScope.() -> Unit,
) {
    if (phase != MenuPhase.Render) return

    val scope = GroupOptionScope(this)
    content(scope)

    appendCheckboxGroup(action, scope.buildCheckboxOptions(), range, required)
}

/** Native single-option groups can supply a Boolean without declaring a presentation-time adapter. */
@InternalDiscordToolKitApi
fun ComponentScope<CheckboxGroup>.checkboxField(
    action: Action<ModalInteractionEvent, Boolean>,
    options: List<CheckboxGroupOption>,
    range: ClosedRange<Int>,
    required: Boolean,
) = appendCheckboxGroup(action.component(ActionSource.Boolean), options, range, required)

private fun ComponentScope<CheckboxGroup>.appendCheckboxGroup(
    action: ComponentAction,
    options: List<CheckboxGroupOption>,
    range: ClosedRange<Int>,
    required: Boolean,
) {
    if (phase != MenuPhase.Render) return
    val resolved = range.resolveCountRange(if (required) 1 else 0, minOf(options.size, CheckboxGroup.OPTIONS_MAX_AMOUNT))

    actionComponent(action) { id, uniqueId ->
        CheckboxGroup.create(id)
            .setUniqueId(uniqueId)
            .addOptions(options)
            .setRequiredRange(resolved.first, resolved.last)
            .setRequired(required)
            .build()
    }
}

suspend fun ComponentScope<RadioGroup>.radioGroup(
    action: Action<ModalInteractionEvent, String>,
    content: suspend GroupOptionScope.() -> Unit,
) = actionRadioGroup(action.component(ActionSource.Text), true, content)

suspend fun ComponentScope<RadioGroup>.optionalRadioGroup(
    action: Action<ModalInteractionEvent, String?>,
    required: Boolean = false,
    content: suspend GroupOptionScope.() -> Unit,
) = actionRadioGroup(action.component(ActionSource.OptionalText), required, content)

private suspend fun ComponentScope<RadioGroup>.actionRadioGroup(
    action: ComponentAction,
    required: Boolean,
    content: suspend GroupOptionScope.() -> Unit,
) {
    if (phase != MenuPhase.Render) return

    val scope = GroupOptionScope(this)
    content(scope)
    val options = scope.buildRadioOptions()

    actionComponent(action) { id, uniqueId ->
        RadioGroup.create(id)
            .setUniqueId(uniqueId)
            .addOptions(options)
            .setRequired(required)
            .build()
    }
}
