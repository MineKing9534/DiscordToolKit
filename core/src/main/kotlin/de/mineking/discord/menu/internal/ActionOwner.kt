package de.mineking.discord.menu.internal

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.ActionDeclarationScope
import de.mineking.discord.menu.ActionEnvironment
import de.mineking.discord.menu.DeclarationScope
import de.mineking.discord.menu.ExecutionScope
import de.mineking.discord.menu.GlobalActionScope
import de.mineking.discord.menu.components.ComponentContext
import de.mineking.discord.menu.execution
import de.mineking.discord.menu.runtime.MenuRuntime

/** Registration identity is independent of the plan's input and invocation machinery. */
internal sealed class ActionOwner {
    abstract val runtime: MenuRuntime
    abstract fun scoped(key: String): String
    abstract val environment: ActionEnvironment
    abstract fun install(plans: List<ActionPlan>, definitions: List<de.mineking.discord.menu.ActionDefinition>)

    class Local(val scope: ExecutionScope) : ActionOwner() {
        override val runtime get() = scope.transaction.runtime
        override fun scoped(key: String) = scope.scoped(key)
        override val environment get() = ActionEnvironment(checkNotNull(scope.pass?.menu).id, scope.path.toList(), scope.componentContext)
        override fun install(plans: List<ActionPlan>, definitions: List<de.mineking.discord.menu.ActionDefinition>) {
            val pass = checkNotNull(scope.pass) { "Declare actions in the menu body" }
            check(pass.presentationDepth == 0) { "Declare actions outside renderOnly so they can be reconstructed" }
            check(!scope.transaction.executingAction) { "Actions cannot declare other actions" }
            for (plan in plans) check(pass.actionKeys.add(plan.key)) { "Duplicate action '${plan.key}'" }
            for (definition in definitions) {
                val previous = pass.actions.putIfAbsent(definition.hash, definition)
                check(previous == null) { "Action hash collision between '${previous?.key}' and '${definition.key}'" }
            }
            definitions.forEach { pass.lookup?.actionRegistered(it) }
        }
    }

    class Global(val registry: GlobalActionRegistry, val namespace: String) : ActionOwner() {
        override val runtime get() = registry.runtime
        override fun scoped(key: String): String {
            require(key.isNotBlank() && '/' !in key) { "Keys must be nonempty and cannot contain '/'" }
            return if (namespace.isEmpty()) key else "$namespace/$key"
        }
        override val environment get() = ActionEnvironment("_global_actions", listOf("global", namespace), ComponentContext.Empty)
        override fun install(plans: List<ActionPlan>, definitions: List<de.mineking.discord.menu.ActionDefinition>) =
            registry.install(plans, definitions)
    }

    fun accepts(parent: ActionOwner) {
        check(runtime === parent.runtime) { "The action belongs to another menu runtime" }
        when (this) {
            is Global -> check(parent is Global) { "Runtime action declarations cannot depend on local actions" }
            is Local -> check(parent !is Local || parent.scope.transaction === scope.transaction) {
                "The action belongs to another execution"
            }
        }
    }
}

@OptIn(InternalDiscordToolKitApi::class)
internal fun ActionDeclarationScope.actionOwner(): ActionOwner = when (this) {
    is GlobalActionScope -> owner.also { check(active) { "Global actions must be declared inside globalActions" } }
    is DeclarationScope -> ActionOwner.Local(execution())
    else -> error("This operation requires a declaration scope supplied by the menu runtime")
}
