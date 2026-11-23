package de.mineking.discord.extensions.components

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.MenuDsl
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.StringSelectComponentScope
import de.mineking.discord.menu.components.StringSelectScope
import de.mineking.discord.menu.components.stringSelect
import de.mineking.discord.menu.modal.components.GroupOptionScope
import de.mineking.discord.menu.modal.components.checkboxGroup
import de.mineking.discord.menu.modal.components.optionalRadioGroup
import de.mineking.discord.menu.modal.components.radioGroup
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.decodeFromHexString
import kotlinx.serialization.encodeToHexString
import net.dv8tion.jda.api.components.checkboxgroup.CheckboxGroup
import net.dv8tion.jda.api.components.radiogroup.RadioGroup
import net.dv8tion.jda.api.entities.emoji.Emoji
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import kotlin.enums.enumEntries
import kotlin.reflect.KClass

@MenuDsl
class TypedStringSelectScope<T> @PublishedApi internal constructor(
    val delegate: StringSelectScope,
    private val encode: (T) -> String,
) {
    fun option(
        value: T,
        label: String,
        description: String? = null,
        emoji: Emoji? = null,
        default: Boolean = false,
    ) {
        delegate.option(encode(value), label, description, emoji, default)
    }
}

@OptIn(ExperimentalSerializationApi::class)
suspend inline fun <E : GenericInteractionCreateEvent, reified T> StringSelectComponentScope<E>.stringSelect(
    action: Action<E, List<T>>,
    placeholder: String? = null,
    range: ClosedRange<Int> = 1..1,
    disabled: Boolean? = null,
    required: Boolean = true,
    crossinline content: suspend TypedStringSelectScope<T>.() -> Unit,
) {
    stringSelect(
        action = action.map { values -> values.map { Cbor.decodeFromHexString<T>(it) } },
        placeholder = placeholder,
        range = range,
        disabled = disabled,
        required = required,
    ) {
        val scope = TypedStringSelectScope<T>(this) {
            Cbor.encodeToHexString(it)
        }

        scope.content()
    }
}

@MenuDsl
class EnumSelectOptionBuilder @PublishedApi internal constructor(value: Enum<*>) {
    var label = value.name
    var description: String? = null
    var emoji: Emoji? = null
    var default: Boolean = false
}

suspend inline fun <E : GenericInteractionCreateEvent, reified T : Enum<T>> StringSelectComponentScope<E>.enumSelect(
    action: Action<E, List<T>>,
    placeholder: String? = null,
    range: ClosedRange<Int> = 1..1,
    disabled: Boolean? = null,
    required: Boolean = true,
    crossinline option: suspend EnumSelectOptionBuilder.(T) -> Unit,
) {
    stringSelect<E, T>(
        action = action,
        placeholder = placeholder,
        range = range,
        disabled = disabled,
        required = required,
    ) {
        enumEntries<T>().forEach {
            val builder = EnumSelectOptionBuilder(it)
            builder.option(it)

            option(
                label = builder.label,
                value = it,
                description = builder.description,
                emoji = builder.emoji,
                default = builder.default,
            )
        }
    }
}

@MenuDsl
class EnumCheckboxOptionBuilder(value: Enum<*>) {
    var label = value.name
    var description: String? = null
    var default: Boolean = false
}

suspend inline fun <reified E : Enum<E>> ComponentScope<RadioGroup>.enumRadioGroup(
    action: Action<ModalInteractionEvent, E>,
    noinline option: suspend EnumCheckboxOptionBuilder.(E) -> Unit,
) {
    radioGroup(action.map { enumValueOf<E>(it) }) {
        configureEnum(E::class, option)
    }
}

suspend inline fun <reified E : Enum<E>> ComponentScope<RadioGroup>.optionalEnumRadioGroup(
    action: Action<ModalInteractionEvent, E?>,
    noinline option: suspend EnumCheckboxOptionBuilder.(E) -> Unit,
) {
    optionalRadioGroup(action.map { value -> value?.let { enumValueOf<E>(it) } }) {
        configureEnum(E::class, option)
    }
}

suspend inline fun <reified E : Enum<E>> ComponentScope<CheckboxGroup>.enumCheckboxGroup(
    action: Action<ModalInteractionEvent, List<E>>,
    noinline option: suspend EnumCheckboxOptionBuilder.(E) -> Unit,
) {
    checkboxGroup(action.map { values -> values.map { enumValueOf<E>(it) } }) {
        configureEnum(E::class, option)
    }
}

@PublishedApi
internal suspend fun <E : Enum<E>> GroupOptionScope.configureEnum(
    type: KClass<E>,
    option: suspend EnumCheckboxOptionBuilder.(E) -> Unit,
) {
    type.java.enumConstants.forEach {
        val builder = EnumCheckboxOptionBuilder(it)
        builder.option(it)

        option(
            label = builder.label,
            value = it.name,
            description = builder.description,
            default = builder.default,
        )
    }
}
