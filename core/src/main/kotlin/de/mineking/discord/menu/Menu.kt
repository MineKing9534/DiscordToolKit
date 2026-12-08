package de.mineking.discord.menu

import de.mineking.discord.menu.runtime.MenuErrorHandler
import de.mineking.discord.menu.runtime.MenuRuntime

/** Shared definition base for message and modal menus. Input values exist only while creating a menu instance. */
abstract class Menu<I> internal constructor(
    val runtime: MenuRuntime,
    val id: String,
    internal val errorHandler: MenuErrorHandler?,
    pendingRenderPolicy: PendingRenderPolicy? = null,
    internal val nesting: NestedMenu? = null,
) {
    private var pendingRenderPolicyOverride = pendingRenderPolicy
    private var pendingRenderPolicyOverrideSet = pendingRenderPolicy != null

    /** Overrides the runtime-wide pending-render policy for this menu. Pass null to disable pending rendering. */
    fun setPendingRenderPolicy(policy: PendingRenderPolicy?) {
        pendingRenderPolicyOverride = policy
        pendingRenderPolicyOverrideSet = true
    }

    internal fun pendingRenderPolicy(global: PendingRenderPolicy?): PendingRenderPolicy? =
        if (pendingRenderPolicyOverrideSet) pendingRenderPolicyOverride else global

    init {
        require(
            if (nesting == null) {
                id.matches(Regex("[A-Za-z0-9_.-]{1,48}"))
            } else {
                id == nesting.id
            },
        ) {
            "Invalid menu identifier: $id"
        }
    }
}
