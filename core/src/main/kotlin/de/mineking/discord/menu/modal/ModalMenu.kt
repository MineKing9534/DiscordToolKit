package de.mineking.discord.menu.modal

import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.Menu
import de.mineking.discord.menu.NestedMenu
import de.mineking.discord.menu.runtime.MenuErrorHandler
import de.mineking.discord.menu.runtime.MenuRuntime

/** A standalone modal whose serialized state is carried in its own custom ID. */
class ModalMenu<I> internal constructor(
    runtime: MenuRuntime,
    id: String,
    errorHandler: MenuErrorHandler?,
    val defer: Defer,
    internal val body: suspend ModalRenderScope<I>.() -> Unit,
    nesting: NestedMenu? = null,
) : Menu<I>(runtime, id, errorHandler, nesting = nesting)
