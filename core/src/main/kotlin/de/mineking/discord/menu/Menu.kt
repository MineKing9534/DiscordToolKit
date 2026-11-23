package de.mineking.discord.menu

import de.mineking.discord.menu.runtime.MenuErrorHandler
import de.mineking.discord.menu.runtime.MenuRuntime

/** Shared definition base for message and modal menus. Input values exist only while creating a menu instance. */
abstract class Menu<I> internal constructor(
    val runtime: MenuRuntime,
    val id: String,
    internal val errorHandler: MenuErrorHandler?,
    internal val nesting: NestedMenu? = null,
) {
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
