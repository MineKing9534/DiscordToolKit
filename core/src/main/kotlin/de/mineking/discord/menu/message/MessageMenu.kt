package de.mineking.discord.menu.message

import de.mineking.discord.menu.Menu
import de.mineking.discord.menu.NestedMenu
import de.mineking.discord.menu.PendingRenderPolicy
import de.mineking.discord.menu.runtime.MenuErrorHandler
import de.mineking.discord.menu.runtime.MenuRuntime

class MessageMenu<I> internal constructor(
    runtime: MenuRuntime,
    id: String,
    errorHandler: MenuErrorHandler?,
    internal val body: suspend MessageRenderScope<I>.() -> Unit,
    pendingRenderPolicy: PendingRenderPolicy? = null,
    nesting: NestedMenu? = null,
) : Menu<I>(runtime, id, errorHandler, pendingRenderPolicy, nesting)
