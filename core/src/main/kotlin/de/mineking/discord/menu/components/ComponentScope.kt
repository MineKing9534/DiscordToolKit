@file:OptIn(kotlin.experimental.ExperimentalTypeInference::class)

package de.mineking.discord.menu.components

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.Action
import de.mineking.discord.menu.DeclarationScope
import de.mineking.discord.menu.ExecutionScope
import de.mineking.discord.menu.MenuDsl
import de.mineking.discord.menu.execution
import de.mineking.discord.menu.internal.ActionOwner
import de.mineking.discord.menu.internal.ComponentAction
import de.mineking.discord.menu.internal.RenderPass
import de.mineking.discord.menu.message.MessageRenderPass
import de.mineking.discord.menu.message.components.MessageComponentScope
import de.mineking.discord.menu.modal.ModalRenderPass
import de.mineking.discord.menu.runtime.MenuContext
import de.mineking.discord.menu.runtime.MenuErrorStage
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.runtime.duringMenuExecution
import de.mineking.discord.menu.state.StateTransaction
import net.dv8tion.jda.api.components.Component
import net.dv8tion.jda.api.components.attribute.ICustomId
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.selections.EntitySelectMenu
import net.dv8tion.jda.api.components.selections.StringSelectMenu
import net.dv8tion.jda.api.components.tree.ComponentTree
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.EntitySelectInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent

/**
 * A consumer of exactly the JDA component type allowed by its parent.
 * Contravariance lets ComponentScope<MessageTopLevelComponent> accept builders producing ActionRow, for example.
 */
@MenuDsl
interface ComponentScope<in C : Component> : DeclarationScope {
    fun component(component: C)
}

internal data class IndexedAction(val index: Int, val reference: ComponentAction)

internal class ComponentNode<out C : Component>(
    val componentCount: Int,
    val actions: List<IndexedAction>,
    /** Children belong to this native tree rather than separately captured render nodes. */
    val isRawTree: Boolean = false,
    val build: (Iterator<String>) -> C,
)

/** Child-first positions match JDA's layout traversal, with the parent occupying the final slot. */
internal fun indexedActions(nodes: List<ComponentNode<*>>): List<IndexedAction> {
    var offset = 0
    return nodes.flatMap { node ->
        node.actions.map { IndexedAction(offset + it.index, it.reference) }.also { offset += node.componentCount }
    }
}

internal fun <C : Component> compositeNode(
    children: List<ComponentNode<*>>,
    build: (Iterator<String>) -> C,
): ComponentNode<C> = ComponentNode(1 + children.sumOf { it.componentCount }, indexedActions(children), build = build)

open class ComponentBuilder<C : Component> internal constructor(
    transaction: StateTransaction,
    context: MenuContext,
    phase: MenuPhase,
    path: List<String>,
    pass: RenderPass?,
    componentContext: ComponentContext = ComponentContext.Empty,
) : ExecutionScope(transaction, context, phase, path, pass, componentContext),
    ComponentScope<C> {
    internal val nodes = mutableListOf<ComponentNode<C>>()

    final override fun component(component: C) {
        if (phase != MenuPhase.Render) return
        if (pass !is ModalRenderPass) {
            require(ComponentTree.of(listOf(component)).findAll(ICustomId::class.java).none { it.customId != null }) {
                "Interactive components must be bound to an action"
            }
        }
        append(
            ComponentNode(
                ComponentTree.of(listOf(component)).findAll(Component::class.java).size,
                emptyList(),
                isRawTree = true,
            ) { component },
        )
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

/** Typed escape hatches preserve the relationship between a control and its interaction event. */
@OverloadResolutionByLambdaReturnType
@JvmName("buttonComponent")
fun ComponentScope<Button>.component(action: Action<ButtonInteractionEvent, Unit>, build: (customId: String) -> Button) =
    actionComponent(action.component(), build)

@OverloadResolutionByLambdaReturnType
@JvmName("stringSelectComponent")
fun MessageComponentScope<StringSelectMenu>.component(
    action: Action<StringSelectInteractionEvent, Unit>,
    build: (customId: String) -> StringSelectMenu,
) = actionComponent(action.component(), build)

@OverloadResolutionByLambdaReturnType
@JvmName("entitySelectComponent")
fun MessageComponentScope<EntitySelectMenu>.component(
    action: Action<EntitySelectInteractionEvent, Unit>,
    build: (customId: String) -> EntitySelectMenu,
) = actionComponent(action.component(), build)

@OptIn(InternalDiscordToolKitApi::class)
internal fun <C : Component> ComponentScope<C>.actionComponent(action: ComponentAction, build: (customId: String) -> C) {
    val scope = execution()
    check(scope.pass !is ModalRenderPass) { "Modal fields use field keys, not component action bindings" }
    val renderPass = scope.pass
    if (renderPass is MessageRenderPass && renderPass.globalActionsOnly) {
        check(action.isGlobal || action.hash == 0) { "Reply helpers only support runtime-owned global actions" }
    }
    action.definition?.owner?.let { ActionOwner.Local(scope).accepts(it) }

    append(
        ComponentNode(1, listOf(IndexedAction(1, action))) { ids ->
            val id = ids.next()
            build(id).also { component ->
                require(component is ICustomId && component.customId == id) {
                    "A custom component factory must use the supplied custom ID"
                }
                require(ComponentTree.of(listOf(component)).findAll(Component::class.java).size == 1) {
                    "Action-bound factories must return a single interactive component; compose layouts with DSL builders"
                }
            }
        },
    )
}

@Suppress("UNCHECKED_CAST")
internal fun <C : Component> ComponentScope<C>.append(node: ComponentNode<C>) {
    if (phase != MenuPhase.Render) return
    val transform = componentContext[ComponentContextKeys.Transformer]
    val rendered = ComponentNode(node.componentCount, node.actions) { ids ->
        val component = node.build(ids)
        if (node.isRawTree) {
            transformComponentTree(component, transform) as C
        } else {
            transformComponent(component, transform) as C
        }
    }
    (this as ComponentBuilder<C>).nodes += rendered
}
