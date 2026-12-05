package de.mineking.discord.menu.components

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.DeclarationScope
import de.mineking.discord.menu.ExecutionScope
import de.mineking.discord.menu.MenuDsl
import de.mineking.discord.menu.execution
import de.mineking.discord.menu.internal.ActionOwner
import de.mineking.discord.menu.internal.ComponentAction
import de.mineking.discord.menu.internal.RenderPass
import de.mineking.discord.menu.message.MessageRenderPass
import de.mineking.discord.menu.modal.ModalRenderPass
import de.mineking.discord.menu.runtime.MenuContext
import de.mineking.discord.menu.runtime.MenuErrorStage
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.runtime.duringMenuExecution
import de.mineking.discord.menu.state.StateTransaction
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.components.tree.ComponentTree

/**
 * A consumer of exactly the JDA component type allowed by its parent.
 * Contravariance lets ComponentScope<MessageTopLevelComponent> accept builders producing ActionRow, for example.
 */
@MenuDsl
interface ComponentScope<in C : Component> : DeclarationScope {
    /** Adds a native tree without custom IDs; interactive controls must use action-bound builders. */
    fun component(component: C)

    /** Internal declaration sink used by component and layout builders. */
    @InternalDiscordToolKitApi
    fun append(node: ComponentNode<C>)
}

open class ComponentBuilder<C : Component> internal constructor(
    transaction: StateTransaction,
    context: MenuContext,
    phase: MenuPhase,
    path: List<String>,
    pass: RenderPass?,
    componentContext: ComponentContext = ComponentContext.Empty,
) : ExecutionScope(transaction, context, phase, path, pass, componentContext),
    ComponentScope<C> {
    @Suppress("DoubleMutabilityForCollection")
    internal var nodes = mutableListOf<ComponentNode<C>>()
        private set

    internal suspend fun <R> captureNodes(block: suspend () -> R): Pair<R, List<ComponentNode<C>>> {
        val previous = nodes
        nodes = mutableListOf()
        try {
            val result = block()
            return result to nodes.toList()
        } finally {
            nodes = previous
        }
    }

    @OptIn(InternalDiscordToolKitApi::class)
    final override fun component(component: C) {
        if (phase != MenuPhase.Render) return
        require(ComponentTree.of(listOf(component)).findAll(ICustomId::class.java).none { it.customId != null }) {
            "Interactive components must be bound to an action"
        }
        append(ComponentNode.raw(component, componentContext[ComponentContextKeys.Transformer]))
    }

    @InternalDiscordToolKitApi
    final override fun append(node: ComponentNode<C>) {
        if (phase == MenuPhase.Render) nodes += node
    }
}

/** Associates child-builder failures with their own environment without capturing scoped overrides. */
internal suspend fun <T> ComponentBuilder<*>.collectContent(block: suspend () -> T): T {
    val current = checkNotNull(pass)
    val stage = when {
        phase == MenuPhase.Handle -> MenuErrorStage.HandlePass
        current is ModalRenderPass -> MenuErrorStage.ModalRender
        else -> MenuErrorStage.RenderPass
    }
    return duringMenuExecution(checkNotNull(current.menu), stage, environment = this, block = block)
}

@OptIn(InternalDiscordToolKitApi::class)
internal fun <C : Component> ComponentScope<C>.actionComponent(
    action: ComponentAction,
    build: (customId: String, uniqueId: Int) -> C,
) {
    val scope = execution()
    val renderPass = scope.pass
    if (renderPass is MessageRenderPass && renderPass.globalActionsOnly) {
        check(action.isGlobal || action.hash == 0) { "Reply helpers only support runtime-owned global actions" }
    }
    action.definition?.owner?.let { ActionOwner.Local(scope).accepts(it) }

    if (phase != MenuPhase.Render) return
    append(
        ComponentNode(emptyList(), action, componentContext[ComponentContextKeys.Transformer]) { _, id ->
            val identity = checkNotNull(id)
            build(identity.customId, identity.uniqueId)
        },
    )
}

@OptIn(InternalDiscordToolKitApi::class)
internal fun <C : Component> ComponentScope<C>.append(
    children: List<ComponentNode<*>> = emptyList(),
    build: (List<Component>) -> C,
) {
    if (phase != MenuPhase.Render) return
    append(
        ComponentNode(children.toList(), null, componentContext[ComponentContextKeys.Transformer]) { components, _ ->
            build(components)
        },
    )
}

/** Layout factories receive their own typed, already-built children, never an ID iterator. */
internal fun <C : Component, D : Component> ComponentScope<C>.appendLayout(
    children: List<ComponentNode<D>>,
    build: (List<D>) -> C,
) = append(children) { components ->
    @Suppress("UNCHECKED_CAST")
    build(components as List<D>)
}
