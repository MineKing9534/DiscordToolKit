package de.mineking.discord.menu.internal

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.ActionDeclarationScope
import de.mineking.discord.menu.ActionDefinition
import de.mineking.discord.menu.ActionEnvironment
import de.mineking.discord.menu.ActionScope
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.runtime.InvalidMenuState
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent
import kotlin.reflect.KType
import kotlin.reflect.typeOf

internal class ActionPlan(
    val key: String,
    val input: CaptureCodec,
    val captures: List<CaptureCodec>,
    val declaration: ActionDeclaration,
    val invoke: suspend ActionScope<*>.(List<Any?>, Any?) -> Unit,
) {
    val owner get() = declaration.owner
    val defer get() = declaration.defer
    val eventType get() = declaration.eventType
    val environment get() = declaration.environment
    val definitions = linkedMapOf<ActionSource, ActionDefinition>()
    lateinit var bound: ActionPlan
}

internal data class ActionDeclaration(
    val owner: ActionOwner,
    val defer: Defer,
    val eventType: Class<out GenericInteractionCreateEvent>,
    val environment: ActionEnvironment,
)

internal class PartialPlan(val plan: ActionPlan, val capture: CaptureCodec)

@Suppress("UNCHECKED_CAST")
internal fun <E : GenericInteractionCreateEvent, P> ActionDeclarationScope.declareAction(
    key: String,
    eventType: Class<E>,
    inputType: KType,
    codec: () -> KSerializer<P>,
    defer: Defer,
    block: suspend ActionScope<E>.(P) -> Unit,
): Action<E, P> {
    val owner = actionOwner()
    val plan = ActionPlan(
        owner.scoped(key),
        CaptureCodec(inputType, codec),
        emptyList(),
        ActionDeclaration(
            owner,
            defer,
            eventType,
            if (owner is ActionOwner.Global) {
                ActionEnvironment("_global_actions", listOf("global", owner.scoped(key)), owner.environment.componentContext)
            } else {
                owner.environment
            },
        ),
    ) { _, input -> block(this as ActionScope<E>, input as P) }
    installAction(plan)
    return Action(plan)
}

@Suppress("UNCHECKED_CAST")
internal fun <P, Q> mapAction(
    parent: ActionPlan,
    declaration: ActionDeclarationScope,
    key: String?,
    input: KType,
    codec: () -> KSerializer<Q>,
    transform: suspend (Q) -> P,
): ActionPlan = ActionPlan(
    adapterKey(parent, key, "map", listOf(input, parent.input.type), declaration.actionOwner()),
    CaptureCodec(input, codec),
    parent.captures,
    derivedDeclaration(parent, declaration),
) { captures, value -> invokeActionPlan(parent, captures, transform(value as Q)) }.also(::installAction)

@Suppress("UNCHECKED_CAST")
internal fun <C, L, P> partialAction(
    parent: ActionPlan,
    declaration: ActionDeclarationScope,
    key: String?,
    captureType: KType,
    input: KType,
    captureCodec: () -> KSerializer<C>,
    inputCodec: () -> KSerializer<L>,
    combine: (C, L) -> P,
): PartialPlan {
    val capture = CaptureCodec(captureType, captureCodec)
    val plan = ActionPlan(
        adapterKey(parent, key, "partial", listOf(captureType, input, parent.input.type), declaration.actionOwner()),
        CaptureCodec(input, inputCodec),
        parent.captures + capture,
        derivedDeclaration(parent, declaration),
    ) { captures, value -> invokeActionPlan(parent, captures.dropLast(1), combine(captures.last() as C, value as L)) }
    installAction(plan)
    return PartialPlan(plan, capture)
}

private fun derivedDeclaration(parent: ActionPlan, declaration: ActionDeclarationScope): ActionDeclaration {
    val owner = declaration.actionOwner()
    owner.accepts(parent.owner)
    return parent.declaration.copy(owner = owner)
}

internal fun <P> combineActionPlans(
    declaration: ActionDeclarationScope,
    left: ActionPlan?,
    leftCaptures: List<ByteArray>,
    right: ActionPlan?,
    rightCaptures: List<ByteArray>,
    inputType: KType,
    codec: () -> KSerializer<P>,
): Pair<ActionPlan?, List<ByteArray>> {
    val owner = declaration.actionOwner()
    left?.let { owner.accepts(it.owner) }
    right?.let { owner.accepts(it.owner) }
    if (left == null) return right to rightCaptures
    if (right == null) return left to leftCaptures

    check(left.defer == right.defer) { "Combined actions must use the same deferral policy" }
    val eventType = when {
        left.eventType.isAssignableFrom(right.eventType) -> right.eventType
        right.eventType.isAssignableFrom(left.eventType) -> left.eventType
        else -> error("Combined actions must accept compatible interaction event types")
    }
    val captureCount = left.captures.size
    val plan = ActionPlan(
        adapterKey(left, "plus-${right.key}", "plus", listOf(inputType, right.input.type), owner),
        CaptureCodec(inputType, codec),
        left.captures + right.captures,
        left.declaration.copy(owner = owner, eventType = eventType),
    ) { captures, value ->
        val leftInput = if (left.input.type == typeOf<Unit>()) Unit else value
        val rightInput = if (right.input.type == typeOf<Unit>()) Unit else value
        invokeActionPlan(left, captures.take(captureCount), leftInput)
        invokeActionPlan(right, captures.drop(captureCount), rightInput)
    }
    installAction(plan)
    return plan to (leftCaptures + rightCaptures)
}

/** Each handler retains its own environment even when a local plan adapts a runtime action. */
private suspend fun ActionScope<*>.invokeActionPlan(plan: ActionPlan, captures: List<Any?>, input: Any?) {
    val scope = ActionScope(
        transaction,
        context,
        plan.environment,
        defer,
        plan.eventType,
        globalAction = plan.owner is ActionOwner.Global,
        coroutineContext = coroutineContext,
        bodyPermit = bodyPermit,
    )
    plan.invoke(scope, captures, input)
}

private fun adapterKey(parent: ActionPlan, custom: String?, kind: String, types: List<KType>, owner: ActionOwner): String {
    require(custom == null || custom.isNotBlank()) { "Adapter keys cannot be blank" }
    val prefix = when {
        owner is ActionOwner.Global && (parent.owner as? ActionOwner.Global)?.namespace != owner.namespace ->
            owner.namespace.takeIf { it.isNotEmpty() }?.plus("/").orEmpty()
        owner is ActionOwner.Local && parent.owner is ActionOwner.Global ->
            owner.scope.path.takeIf { it.isNotEmpty() }?.joinToString("/", postfix = "/").orEmpty()
        else -> ""
    }
    return "$prefix${parent.key}-${custom ?: (kind + "-" + types.joinToString("-"))}"
}

internal fun ActionPlan.reconstructing(): Boolean = (owner as? ActionOwner.Local)?.scope?.transaction?.reconstructingDeclarations == true

internal fun bindAction(plan: ActionPlan?, captures: List<ByteArray>, value: Any?): List<ByteArray> = when {
    plan == null -> emptyList()
    plan.input.type == typeOf<Unit>() -> captures
    else -> captures + if (plan.reconstructing()) ByteArray(0) else plan.input.encode(value)
}

/** Install all ingress variants before lookup may throw its early-completion signal. */
private fun installAction(plan: ActionPlan) {
    plan.bound = if (plan.input.type == typeOf<Unit>()) {
        plan
    } else {
        ActionPlan(
            "${plan.key}-bind-${plan.input.type}",
            CaptureCodec(typeOf<Unit>()) { serializer<Unit>() },
            plan.captures + plan.input,
            plan.declaration,
        ) { captures, _ -> invokeActionPlan(plan, captures.dropLast(1), captures.last()) }.also { it.bound = it }
    }
    val plans = listOf(plan, plan.bound).distinct()
    val definitions = plans.flatMap { current ->
        ActionSource.forType(current.input.type).map { source -> createDefinition(current, source) }
    }
    definitions.forEach { check(it.hash != 0) { "Action '${it.key}' hashes to the reserved no-action identifier" } }
    plan.owner.install(plans, definitions)
}

private fun createDefinition(plan: ActionPlan, source: ActionSource): ActionDefinition {
    val key = if (source == ActionSource.Unit) plan.key else "${plan.key}-source-${source.name}"
    val contract = (listOf(key, plan.input.type.toString()) + plan.captures.map { it.type.toString() })
        .joinToString("") { "${it.length}:$it" }
    val definition = ActionDefinition(
        plan.key,
        actionHash(if (plan.owner is ActionOwner.Global) "global:$contract" else contract),
        plan.defer,
        plan.owner,
        plan.captures.size,
        plan.eventType,
        { payload ->
            val captures = decodeCaptures(key, plan.captures, payload)
            plan.invoke(this, captures, source.read(context.interaction))
        },
        plan.environment,
    )
    definition.prepareModal = { payload, mapping ->
        val captures = decodeCaptures(key, plan.captures, payload)
        val input = source.readModal(mapping)
        if (input == null && !plan.input.type.isMarkedNullable) {
            throw InvalidMenuState("Action '$key' requires a non-null input")
        }
        val invoke: suspend ActionScope<*>.() -> Unit = { plan.invoke(this, captures, input) }
        invoke
    }
    plan.definitions[source] = definition
    return definition
}
