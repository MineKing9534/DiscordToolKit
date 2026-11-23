package de.mineking.discord.menu.modal

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.Action
import de.mineking.discord.menu.ActionScope
import de.mineking.discord.menu.action
import de.mineking.discord.menu.execution
import de.mineking.discord.menu.modal.components.ModalComponentScope
import de.mineking.discord.menu.state.StateTransaction
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent

/** An execution-local value populated by a rendered field before submission handlers run. */
class ModalValue<T> internal constructor(
    private val owner: StateTransaction,
    private val default: (() -> T)?,
) {
    private var assigned = false
    private var submitted: Any? = null
    private lateinit var reference: Action<ModalInteractionEvent, T>

    fun bind() = reference

    context(scope: ActionScope<ModalInteractionEvent>)
    fun value(): T {
        checkOwner(scope)
        @Suppress("UNCHECKED_CAST")
        return if (assigned) submitted as T else checkNotNull(default) { "This modal value was not submitted and has no default" }()
    }

    /** False for an absent field even when value has a default. Empty submitted values are present. */
    context(scope: ActionScope<ModalInteractionEvent>)
    fun isPresent(): Boolean {
        checkOwner(scope)
        return assigned
    }

    @PublishedApi
    internal fun initialize(action: Action<ModalInteractionEvent, T>) {
        reference = action
    }

    @PublishedApi
    internal fun assign(value: T) {
        check(!assigned) { "A modal value cannot be assigned by multiple fields" }
        assigned = true
        submitted = value
    }

    private fun checkOwner(scope: ActionScope<ModalInteractionEvent>) {
        check(scope.transaction === owner && owner.executingAction) { "Modal values can only be read during their submission" }
    }
}

/** Declare unconditionally. Automatic keys follow value declarations, not rendered controls. */
inline fun <reified T> ModalComponentScope<*>.modalValue(key: String? = null): ModalValue<T> =
    createModalValue(key, null)

inline fun <reified T> ModalComponentScope<*>.modalValue(key: String? = null, default: T): ModalValue<T> =
    createModalValue(key) { default }

/** Declares the value before building its controls. The block also runs during submission reconstruction. */
suspend inline fun <reified T> ModalComponentScope<*>.modalValue(
    key: String? = null,
    crossinline content: suspend (ModalValue<T>) -> Unit,
): ModalValue<T> {
    val value = modalValue<T>(key)
    content(value)
    return value
}

suspend inline fun <reified T> ModalComponentScope<*>.modalValue(
    key: String? = null,
    default: T,
    crossinline content: suspend (ModalValue<T>) -> Unit,
): ModalValue<T> {
    val value = modalValue<T>(key, default)
    content(value)
    return value
}

@PublishedApi
internal inline fun <reified T> ModalComponentScope<*>.createModalValue(key: String?, noinline default: (() -> T)?): ModalValue<T> {
    val (identity, value) = newModalValue(key, default)
    value.initialize(action<ModalInteractionEvent, T>(identity) { value.assign(it) })
    return value
}

@PublishedApi
@OptIn(InternalDiscordToolKitApi::class)
internal fun <T> ModalComponentScope<*>.newModalValue(key: String?, default: (() -> T)?): Pair<String, ModalValue<T>> {
    val scope = execution()
    val pass = checkNotNull(scope.pass as? ModalRenderPass) { "Declare modal values in a modal body" }
    check(pass.presentationDepth == 0 && !scope.transaction.executingAction) { "Declare modal values unconditionally outside renderOnly" }
    require(key == null || key.isNotBlank()) { "Modal value keys cannot be blank" }
    val identity = if (key == null) "auto-${pass.valueIndex++}" else "key-$key"
    return $$"$modal-value-$$identity" to ModalValue(scope.transaction, default)
}
