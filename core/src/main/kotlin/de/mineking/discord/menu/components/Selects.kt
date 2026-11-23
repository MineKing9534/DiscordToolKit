package de.mineking.discord.menu.components

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.Action
import de.mineking.discord.menu.MenuDsl
import de.mineking.discord.menu.execution
import de.mineking.discord.menu.internal.ActionSource
import de.mineking.discord.menu.internal.ComponentAction
import de.mineking.discord.menu.modal.ModalRenderPass
import de.mineking.discord.menu.modal.modalActionComponent
import de.mineking.discord.menu.runtime.MenuPhase
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.selections.EntitySelectMenu
import net.dv8tion.jda.api.components.selections.EntitySelectMenu.SelectTarget
import net.dv8tion.jda.api.components.selections.SelectMenu
import net.dv8tion.jda.api.components.selections.SelectOption
import net.dv8tion.jda.api.components.selections.StringSelectMenu
import net.dv8tion.jda.api.entities.IMentionable
import net.dv8tion.jda.api.entities.Role
import net.dv8tion.jda.api.entities.User
import net.dv8tion.jda.api.entities.channel.ChannelType
import net.dv8tion.jda.api.entities.channel.unions.GuildChannelUnion
import net.dv8tion.jda.api.entities.emoji.Emoji
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent

interface SelectComponentScope<in C : Component, out SE : GenericInteractionCreateEvent, out EE : GenericInteractionCreateEvent> : ComponentScope<C>
typealias StringSelectComponentScope<E> = SelectComponentScope<StringSelectMenu, E, *>
typealias EntitySelectComponentScope<E> = SelectComponentScope<EntitySelectMenu, *, E>

/** Supplies the selected values from the native select event or modal field as the remaining input. */
suspend fun <E : GenericInteractionCreateEvent> StringSelectComponentScope<E>.stringSelect(
    action: Action<E, List<String>>,
    placeholder: String? = null,
    range: ClosedRange<Int> = 1..1,
    disabled: Boolean? = null,
    required: Boolean = true,
    content: suspend StringSelectScope.() -> Unit,
) = stringSelectComponent(action.component(ActionSource.Strings), placeholder, range, disabled, content, required)

@OptIn(InternalDiscordToolKitApi::class)
private suspend fun ComponentScope<StringSelectMenu>.stringSelectComponent(
    action: ComponentAction,
    placeholder: String?,
    range: ClosedRange<Int>,
    disabled: Boolean?,
    content: suspend StringSelectScope.() -> Unit,
    required: Boolean = true,
) {
    val modal = execution().pass is ModalRenderPass
    if (modal && phase != MenuPhase.Render) return
    val resolvedDisabled = effectiveDisabled(disabled)
    val scope = StringSelectScope()
    content(scope)
    val options = scope.build()
    val empty = options.isEmpty()
    val resolved = if (empty && !modal) {
        1..1
    } else {
        range.resolveCountRange(if (modal && required) 1 else 0, minOf(options.size, SelectMenu.OPTIONS_MAX_AMOUNT))
    }
    val build: (String) -> StringSelectMenu = { id ->
        StringSelectMenu.create(id)
            .addOptions(if (modal) options else options.ifEmpty { listOf(SelectOption.of("---", "---")) })
            .setPlaceholder(placeholder)
            .setRequiredRange(resolved.first, resolved.last)
            .apply { if (modal) setRequired(required) else setDisabled(empty || resolvedDisabled) }
            .build()
    }
    if (modal) {
        modalActionComponent(
            action,
            build,
        )
    } else {
        actionComponent(action, build)
    }
}

fun <E : GenericInteractionCreateEvent, P> EntitySelectComponentScope<E>.entitySelect(
    action: Action<E, P>,
    type: EntitySelectType<P>,
    placeholder: String? = null,
    range: ClosedRange<Int> = 1..1,
    channelTypes: Set<ChannelType> = emptySet(),
    disabled: Boolean? = null,
    required: Boolean = true,
) = entitySelectComponent(action.component(type.source), type.targets, placeholder, range, channelTypes, disabled, required)

@OptIn(InternalDiscordToolKitApi::class)
private fun ComponentScope<EntitySelectMenu>.entitySelectComponent(
    action: ComponentAction,
    targets: Set<EntitySelectMenu.SelectTarget>,
    placeholder: String?,
    range: ClosedRange<Int>,
    channelTypes: Set<ChannelType>,
    disabled: Boolean?,
    required: Boolean = true,
) {
    val modal = execution().pass is ModalRenderPass
    if (modal && phase != MenuPhase.Render) return
    val resolvedDisabled = effectiveDisabled(disabled)
    val resolved = range.resolveCountRange(if (modal && required) 1 else 0, SelectMenu.OPTIONS_MAX_AMOUNT)
    val build: (String) -> EntitySelectMenu = { id ->
        EntitySelectMenu.create(id, targets).setPlaceholder(placeholder)
            .setRequiredRange(resolved.first, resolved.last)
            .apply {
                if (modal) setRequired(required) else setDisabled(resolvedDisabled)
                if (channelTypes.isNotEmpty()) setChannelTypes(channelTypes)
            }.build()
    }
    if (modal) {
        modalActionComponent(
            action,
            build,
        )
    } else {
        actionComponent(action, build)
    }
}

fun <E : GenericInteractionCreateEvent> EntitySelectComponentScope<E>.userSelect(
    action: Action<E, List<User>>,
    placeholder: String? = null,
    range: ClosedRange<Int> = 1..1,
    disabled: Boolean? = null,
    required: Boolean = true,
) = entitySelect(
    action,
    EntitySelectType.Users,
    placeholder,
    range,
    disabled = disabled,
    required = required,
)

fun <E : GenericInteractionCreateEvent> EntitySelectComponentScope<E>.roleSelect(
    action: Action<E, List<Role>>,
    placeholder: String? = null,
    range: ClosedRange<Int> = 1..1,
    disabled: Boolean? = null,
    required: Boolean = true,
) = entitySelect(
    action,
    EntitySelectType.Roles,
    placeholder,
    range,
    disabled = disabled,
    required = required,
)

fun <E : GenericInteractionCreateEvent> EntitySelectComponentScope<E>.mentionableSelect(
    action: Action<E, List<IMentionable>>,
    placeholder: String? = null,
    range: ClosedRange<Int> = 1..1,
    disabled: Boolean? = null,
    required: Boolean = true,
) = entitySelect(
    action,
    EntitySelectType.Mentionables,
    placeholder,
    range,
    disabled = disabled,
    required = required,
)

fun <E : GenericInteractionCreateEvent> EntitySelectComponentScope<E>.channelSelect(
    action: Action<E, List<GuildChannelUnion>>,
    placeholder: String? = null,
    channelTypes: Set<ChannelType> = emptySet(),
    range: ClosedRange<Int> = 1..1,
    disabled: Boolean? = null,
    required: Boolean = true,
) = entitySelect(
    action,
    EntitySelectType.Channels,
    placeholder,
    range,
    channelTypes = channelTypes,
    disabled = disabled,
    required = required,
)

/** Ordered options for a message select or a modal select field. */
@MenuDsl
class StringSelectScope internal constructor() {
    private val options = mutableListOf<SelectOption>()

    /** Adds an option with an explicit submitted value and display label. */
    fun option(
        value: String,
        label: String,
        description: String? = null,
        emoji: Emoji? = null,
        default: Boolean = false,
    ) {
        var option = SelectOption.of(label, value).withDefault(default)
        if (description != null) option = option.withDescription(description)
        if (emoji != null) option = option.withEmoji(emoji)
        option(option)
    }

    /** Adds an existing immutable JDA option, for example from a reusable collection. */
    fun option(option: SelectOption) {
        options += option
    }

    internal fun build(): List<SelectOption> = options.toList()
}

/** Couples native select targets to their dispatch input type. */
sealed class EntitySelectType<P> private constructor(
    internal val source: ActionSource,
    internal val targets: Set<SelectTarget>,
) {
    data object Users : EntitySelectType<List<User>>(ActionSource.Users, setOf(SelectTarget.USER))
    data object Roles : EntitySelectType<List<Role>>(ActionSource.Roles, setOf(SelectTarget.ROLE))
    data object Mentionables : EntitySelectType<List<IMentionable>>(
        ActionSource.Mentionables,
        setOf(SelectTarget.USER, SelectTarget.ROLE),
    )
    data object Channels : EntitySelectType<List<GuildChannelUnion>>(ActionSource.Channels, setOf(SelectTarget.CHANNEL))

    class Mixed(targets: Set<SelectTarget>) : EntitySelectType<List<IMentionable>>(ActionSource.Entities, targets.toSet()) {
        init {
            require(this.targets.size == 1 || this.targets == setOf(SelectTarget.USER, SelectTarget.ROLE)) {
                "Entity selects support one target or USER and ROLE together"
            }
        }
    }
}
