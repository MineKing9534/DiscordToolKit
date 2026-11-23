package de.mineking.discord.menu

import de.mineking.discord.interaction.InteractionReplyScope
import de.mineking.discord.menu.internal.ActionPlan
import de.mineking.discord.menu.internal.ActionSource
import de.mineking.discord.menu.internal.ComponentAction
import de.mineking.discord.menu.internal.PartialPlan
import de.mineking.discord.menu.internal.bindAction
import de.mineking.discord.menu.internal.combineActionPlans
import de.mineking.discord.menu.internal.mapAction
import de.mineking.discord.menu.internal.partialAction
import de.mineking.discord.menu.internal.reconstructing
import de.mineking.discord.menu.message.MessageMenu
import de.mineking.discord.menu.modal.ModalMenu
import de.mineking.discord.menu.runtime.ActionExecution
import de.mineking.discord.menu.runtime.BodyPermit
import de.mineking.discord.menu.runtime.MenuContext
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.runtime.MenuReply
import de.mineking.discord.menu.state.StateTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import net.dv8tion.jda.api.interactions.Interaction
import net.dv8tion.jda.api.interactions.callbacks.IModalCallback
import net.dv8tion.jda.api.utils.messages.MessageCreateData
import kotlin.coroutines.CoroutineContext
import kotlin.reflect.KType
import kotlin.reflect.typeOf

/** A callback with no remaining input. */
@JvmName("unitAction")
fun ActionDeclarationScope.action(
    key: String,
    defer: Defer = Defer.Edit,
    block: suspend ActionScope<GenericInteractionCreateEvent>.() -> Unit,
): Action<GenericInteractionCreateEvent, Unit> = action<Unit>(key, defer) { block() }

/** Declares an action; serializers are resolved only when input is captured. */
@JvmName("genericAction")
inline fun <reified P> ActionDeclarationScope.action(
    key: String,
    defer: Defer = Defer.Edit,
    noinline block: suspend ActionScope<GenericInteractionCreateEvent>.(P) -> Unit,
): Action<GenericInteractionCreateEvent, P> =
    createAction(key, GenericInteractionCreateEvent::class.java, typeOf<P>(), { serializer<P>() }, defer, block)

inline fun <reified E : GenericInteractionCreateEvent, reified P> ActionDeclarationScope.action(
    key: String,
    defer: Defer = Defer.Edit,
    noinline block: suspend ActionScope<E>.(P) -> Unit,
): Action<E, P> = createAction(key, E::class.java, typeOf<P>(), { serializer<P>() }, defer, block)

@JvmName("genericActionWithSerializer")
inline fun <reified P> ActionDeclarationScope.actionWithSerializer(
    key: String,
    serializer: KSerializer<P>,
    defer: Defer = Defer.Edit,
    noinline block: suspend ActionScope<GenericInteractionCreateEvent>.(P) -> Unit,
): Action<GenericInteractionCreateEvent, P> =
    createAction(key, GenericInteractionCreateEvent::class.java, typeOf<P>(), { serializer }, defer, block)

inline fun <reified E : GenericInteractionCreateEvent, reified P> ActionDeclarationScope.actionWithSerializer(
    key: String,
    serializer: KSerializer<P>,
    defer: Defer = Defer.Edit,
    noinline block: suspend ActionScope<E>.(P) -> Unit,
): Action<E, P> = createAction(key, E::class.java, typeOf<P>(), { serializer }, defer, block)

/** Immutable invocation plan plus component-specific captures. P is the input still required. */
class Action<in E : GenericInteractionCreateEvent, P> internal constructor(
    private val plan: ActionPlan?,
    private val captures: List<ByteArray> = emptyList(),
) {
    val key: String get() = plan?.key ?: "<none>"
    val defer: Defer get() = plan?.defer ?: Defer.Edit

    @PublishedApi
    internal fun <Q> plusWithInput(
        declaration: ActionDeclarationScope,
        other: Action<*, *>,
        inputType: KType,
        codec: () -> KSerializer<Q>,
    ): Action<E, Q> {
        val (combinedPlan, combinedCaptures) = combineActionPlans(
            declaration = declaration,
            left = plan,
            leftCaptures = captures,
            right = other.plan,
            rightCaptures = other.captures,
            inputType = inputType,
            codec = codec,
        )
        return Action(combinedPlan, combinedCaptures)
    }

    /** Serializes input now; subsequent mutations cannot change this binding. */
    fun bind(value: P): Action<E, Unit> = Action(plan?.bound, bindAction(plan, captures, value))

    /** Converts new input to the parent's input during dispatch. */
    context(declaration: ActionDeclarationScope)
    inline fun <reified Q> map(key: String? = null, noinline transform: suspend (Q) -> P): Action<E, Q> =
        mapWithType(declaration, key, typeOf<Q>(), { serializer<Q>() }, transform)

    @PublishedApi
    internal fun <Q> mapWithType(
        declaration: ActionDeclarationScope,
        key: String?,
        inputType: KType,
        codec: () -> KSerializer<Q>,
        transform: suspend (Q) -> P,
    ): Action<E, Q> {
        return Action(plan?.let { mapAction(it, declaration, key, inputType, codec, transform) }, captures)
    }

    /** Declares combining code once, then binds different captures with PartialAction.bindPartial. */
    context(declaration: ActionDeclarationScope)
    inline fun <reified C, reified L> partial(
        key: String? = null,
        noinline combine: (C, L) -> P,
    ): PartialAction<E, C, L> = partialWithTypes(declaration, key, typeOf<C>(), typeOf<L>(), { serializer<C>() }, { serializer<L>() }, combine)

    /** Declares a partial capture with an explicit codec, without serializing the assembled input. */
    context(declaration: ActionDeclarationScope)
    inline fun <reified C, reified L> partialWithSerializer(
        captureSerializer: KSerializer<C>,
        key: String? = null,
        noinline combine: (C, L) -> P,
    ): PartialAction<E, C, L> = partialWithTypes(
        declaration,
        key,
        typeOf<C>(),
        typeOf<L>(),
        { captureSerializer },
        { serializer<L>() },
        combine,
    )

    @PublishedApi
    internal fun <C, L> partialWithTypes(
        declaration: ActionDeclarationScope,
        key: String?,
        captureType: KType,
        inputType: KType,
        captureCodec: () -> KSerializer<C>,
        inputCodec: () -> KSerializer<L>,
        combine: (C, L) -> P,
    ): PartialAction<E, C, L> = PartialAction(
        plan?.let { partialAction(it, declaration, key, captureType, inputType, captureCodec, inputCodec, combine) },
        captures,
    )

    /** Convenience declaration and capture; declare outside renderOnly. */
    context(_: ActionDeclarationScope)
    inline fun <reified C, reified L> bindPartial(
        value: C,
        key: String? = null,
        noinline combine: (C, L) -> P,
    ): Action<E, L> = partial<C, L>(key, combine).bindPartial(value)

    internal fun component(source: ActionSource = ActionSource.Unit): ComponentAction = ComponentAction(
        plan?.let { it.definitions[source] ?: error("Action '$key' cannot accept $source input") },
        captures,
    )

    companion object {
        /** Inert state carrier: no handler lookup or execution. */
        val None: Action<GenericInteractionCreateEvent, Unit> = Action(null)
        fun <P> none(): Action<GenericInteractionCreateEvent, P> = Action(null)
    }
}

/** Combines actions with the same input type and runs the left handler before the right handler. */
@JvmName("plusSameInputActions")
context(declaration: ActionDeclarationScope)
inline operator fun <E : GenericInteractionCreateEvent, reified P> Action<E, P>.plus(
    other: Action<E, P>,
): Action<E, P> = plusWithInput(declaration, other, typeOf<P>()) { serializer<P>() }

/** A narrower right-hand input is accepted by both actions. */
@JvmName("plusRightSubtypeAction")
context(declaration: ActionDeclarationScope)
inline operator fun <E : GenericInteractionCreateEvent, reified P, reified Q> Action<E, P>.plus(
    other: Action<E, Q>,
): Action<E, Q> where Q : P = plusWithInput(declaration, other, typeOf<Q>()) { serializer<Q>() }

/** A narrower left-hand input is accepted by both actions. */
@JvmName("plusLeftSubtypeAction")
context(declaration: ActionDeclarationScope)
inline operator fun <E : GenericInteractionCreateEvent, reified P, reified Q> Action<E, Q>.plus(
    other: Action<E, P>,
): Action<E, Q> where Q : P = plusWithInput(declaration, other, typeOf<Q>()) { serializer<Q>() }

/** A Unit-input action does not constrain the combined action's input. */
@JvmName("plusUnitLeftAction")
context(declaration: ActionDeclarationScope)
inline operator fun <E : GenericInteractionCreateEvent, reified P> Action<E, Unit>.plus(
    other: Action<E, P>,
): Action<E, P> = plusWithInput(declaration, other, typeOf<P>()) { serializer<P>() }

/** A Unit-input action does not constrain the combined action's input. */
@JvmName("plusUnitRightAction")
context(declaration: ActionDeclarationScope)
inline operator fun <E : GenericInteractionCreateEvent, reified P> Action<E, P>.plus(
    other: Action<E, Unit>,
): Action<E, P> = plusWithInput(declaration, other, typeOf<P>()) { serializer<P>() }

/** Combining two Unit-input actions keeps Unit as the resulting input. */
@JvmName("plusTwoUnitActions")
context(declaration: ActionDeclarationScope)
operator fun <E : GenericInteractionCreateEvent> Action<E, Unit>.plus(other: Action<E, Unit>): Action<E, Unit> =
    plusWithInput(declaration, other, typeOf<Unit>()) { serializer<Unit>() }

/** Reusable partial declaration. Binding values adds data, not another declaration. */
class PartialAction<in E : GenericInteractionCreateEvent, C, L> internal constructor(
    private val partial: PartialPlan?,
    private val captures: List<ByteArray>,
) {
    fun bindPartial(value: C): Action<E, L> {
        val captured = when {
            partial == null -> emptyList()
            partial.plan.reconstructing() -> captures + ByteArray(0)
            else -> captures + partial.capture.encode(value)
        }
        return Action(partial?.plan, captured)
    }
}

/** Callback-local state and navigation with access to the original native event. */
class ActionScope<out E : GenericInteractionCreateEvent> internal constructor(
    transaction: StateTransaction,
    context: MenuContext,
    environment: ActionEnvironment,
    internal val defer: Defer,
    private val eventType: Class<E>,
    private val globalAction: Boolean = false,
    override val coroutineContext: CoroutineContext,
    internal val bodyPermit: BodyPermit? = null,
) : ExecutionScope(
    transaction,
    context,
    MenuPhase.Handle,
    environment.path,
    null,
    environment.componentContext,
    environment.menuId,
),
    InteractionReplyScope<Interaction?>,
    CoroutineScope {
    internal override fun checkMutation() {
        check(bodyPermit?.active == true && ActionExecution.allows(transaction, actionOnly = true)) {
            "Source state can only be changed by the running action body"
        }
    }

    private fun reserveReply(allowsSourceUpdate: Boolean) {
        coroutineContext.ensureActive()
        check(coroutineContext[Job]?.isActive == true) { "This action has completed" }
        transaction.reserveReply(allowsSourceUpdate, bodyPermit)
    }
    override val interaction: E get() = eventType.cast(
        requireNotNull(context.interaction) { "No event was supplied to this action execution" },
    )
    override fun requireInteraction(): E = interaction

    /** A framework reply/navigation intent, independent of Discord acknowledgment or automatic deferral. */
    val hasReply: Boolean get() = transaction.hasReply

    /** Records a plain-text interaction reply for the listener to send after execution. */
    override suspend fun reply(content: String, ephemeral: Boolean?) {
        val visibility = replyVisibility(ephemeral)
        val message = MessageCreateData.fromContent(content)
        try {
            reserveReply(allowsSourceUpdate = true)
        } catch (failure: Exception) {
            message.close()
            throw failure
        }
        transaction.publishReply(MenuReply.Data(message, visibility))
    }

    /** On success, transfers this message payload to the listener, which sends and closes it after execution. */
    override suspend fun reply(message: MessageCreateData, ephemeral: Boolean?) {
        val visibility = replyVisibility(ephemeral)
        reserveReply(allowsSourceUpdate = true)
        transaction.publishReply(MenuReply.Data(message, visibility))
    }

    /** Replies with the immediate parent's carried state after all handlers have completed. */
    fun replyParent(ephemeral: Boolean? = null) {
        prepareParent(replace = false, ephemeral = replyVisibility(ephemeral))
    }

    /** Replaces the source with the parent after all handlers, preserving message visibility. */
    fun replaceParent() {
        check(defer !is Defer.Reply) { "Replacing a menu requires Defer.None or Defer.Edit" }
        prepareParent(replace = true, ephemeral = null)
    }

    private fun prepareParent(replace: Boolean, ephemeral: Boolean?) {
        check(!globalAction) { "A global action has no parent menu" }
        check(transaction.snapshot.parents.isNotEmpty()) { "This menu has no parent" }
        check(!replace || context.messageId != null) { "Replacing a menu requires a source message in the interaction" }
        reserveReply(allowsSourceUpdate = !replace)
        transaction.publishReply(MenuReply.Parent(replace, ephemeral))
    }

    /** Modals cannot be edited after opening; message menus can request a normal rerender. */
    fun rerender() {
        checkMutation()
        check(!globalAction) { "A global action cannot rerender a menu it does not own" }
        check(transaction.menu is MessageMenu<*>) { "A modal cannot rerender; reply with a menu instead" }
        transaction.renderRequested = true
    }

    /** Prepares an initial modal response; requires an action declared with `Defer.None`. */
    suspend fun <I> replyModal(modal: ModalMenu<I>, initial: I) {
        check(defer == Defer.None) { "Opening a modal requires action(defer = Defer.None)" }
        check(transaction.menu !is ModalMenu<*>) { "Discord does not allow opening a modal from a modal submission" }
        context.interaction?.let {
            check(it is IModalCallback && !it.isAcknowledged) {
                "This interaction cannot open a modal or was already acknowledged"
            }
        }
        prepareReply(allowsSourceUpdate = false) {
            MenuReply.Modal(transaction.runtime.create(modal, initial, context))
        }
    }

    suspend fun replyModal(modal: ModalMenu<Unit>) = replyModal(modal, Unit)

    /** Creates a new reply, inheriting a deferred reply's visibility when omitted. */
    suspend fun <I> replyMenu(menu: MessageMenu<I>, initial: I, ephemeral: Boolean? = null) {
        val visibility = replyVisibility(ephemeral)
        prepareMessage(menu, initial, replace = false, ephemeral = visibility)
    }

    suspend fun replyMenu(menu: MessageMenu<Unit>, ephemeral: Boolean? = null) = replyMenu(menu, Unit, ephemeral)

    /** Edits the source message without changing its visibility. */
    suspend fun <I> replaceMenu(menu: MessageMenu<I>, initial: I) {
        check(defer !is Defer.Reply) { "Replacing a menu requires Defer.None or Defer.Edit" }
        prepareMessage(menu, initial, replace = true, ephemeral = null)
    }

    suspend fun replaceMenu(menu: MessageMenu<Unit>) = replaceMenu(menu, Unit)

    private fun replyVisibility(ephemeral: Boolean?): Boolean? {
        val deferred = defer as? Defer.Reply
        check(ephemeral == null || deferred == null || ephemeral == deferred.ephemeral) {
            "Reply visibility conflicts with the deferred reply"
        }
        return ephemeral ?: deferred?.ephemeral
    }

    private suspend fun <I> prepareMessage(menu: MessageMenu<I>, initial: I, replace: Boolean, ephemeral: Boolean?) {
        check(!replace || context.messageId != null) { "Replacing a menu requires a source message in the interaction" }
        prepareReply(allowsSourceUpdate = !replace) {
            val rendered = transaction.runtime.create(
                menu,
                initial,
                context.copy(messageId = if (replace) context.messageId else null),
            )
            MenuReply.Message(rendered, replace, ephemeral)
        }
    }

    private suspend fun prepareReply(allowsSourceUpdate: Boolean, prepare: suspend () -> MenuReply) {
        reserveReply(allowsSourceUpdate)
        try {
            transaction.publishReply(prepare())
        } catch (failure: Exception) {
            transaction.releaseReply()
            throw failure
        }
    }
}
