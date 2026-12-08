package de.mineking.discord.menu

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.components.ComponentContext
import de.mineking.discord.menu.message.MessageMenu
import de.mineking.discord.menu.message.MessageRenderPass
import de.mineking.discord.menu.message.MessageRenderScope
import de.mineking.discord.menu.message.components.MessageComponentScope
import de.mineking.discord.menu.modal.ModalMenu
import de.mineking.discord.menu.modal.ModalRenderScope
import de.mineking.discord.menu.runtime.MenuErrorHandler
import de.mineking.discord.menu.state.StateTransaction
import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8

/** A nested definition is execution-local. Only its qualified ID and declared state are persisted. */
internal class NestedMenu(
    val root: Menu<*>,
    val id: String,
    val source: StateTransaction,
    val parentId: String,
    val statePath: List<String>,
    val context: ComponentContext,
)

/** Registers a message menu whose parent prefix is reconstructed before every child execution. */
@JvmName("parameterizedSubmenu")
fun <I> MessageComponentScope<*>.submenu(
    key: String,
    errorHandler: MenuErrorHandler? = null,
    pendingRenderPolicy: PendingRenderPolicy? = null,
    body: suspend MessageRenderScope<I>.() -> Unit,
): MessageMenu<I> {
    val nested = nestedMenu(key)
    return MessageMenu(
        nested.root.runtime,
        nested.id,
        errorHandler ?: currentMenu().errorHandler,
        body,
        pendingRenderPolicy,
        nested,
    ).also { registerNested(it) }
}

fun MessageComponentScope<*>.submenu(
    key: String,
    errorHandler: MenuErrorHandler? = null,
    pendingRenderPolicy: PendingRenderPolicy? = null,
    body: suspend MessageRenderScope<Unit>.() -> Unit,
): MessageMenu<Unit> = submenu<Unit>(key, errorHandler, pendingRenderPolicy, body)

/** Registers a standalone modal with state and lexical computations inherited from the parent prefix. */
@JvmName("parameterizedSubmodal")
fun <I> MessageComponentScope<*>.submodal(
    key: String,
    errorHandler: MenuErrorHandler? = null,
    defer: Defer = Defer.Reply(ephemeral = false),
    body: suspend ModalRenderScope<I>.() -> Unit,
): ModalMenu<I> {
    val nested = nestedMenu(key)
    return ModalMenu(nested.root.runtime, nested.id, errorHandler ?: currentMenu().errorHandler, defer, body, nested)
        .also { registerNested(it) }
}

fun MessageComponentScope<*>.submodal(
    key: String,
    errorHandler: MenuErrorHandler? = null,
    defer: Defer = Defer.Reply(ephemeral = false),
    body: suspend ModalRenderScope<Unit>.() -> Unit,
): ModalMenu<Unit> = submodal<Unit>(key, errorHandler, defer, body)

private fun MessageComponentScope<*>.currentMenu(): Menu<*> = checkNotNull(messagePass().menu) {
    "Declare nested menus inside a registered menu handler"
}

@OptIn(InternalDiscordToolKitApi::class)
private fun MessageComponentScope<*>.nestedMenu(key: String): NestedMenu {
    val scope = execution()
    val pass = messagePass()

    check(!scope.transaction.executingAction) { "Actions cannot declare nested menus" }
    check(pass.presentationDepth == 0) { "Declare nested menus outside renderOnly so they can be reconstructed" }
    require(key.matches(Regex("[A-Za-z0-9_.-]{1,48}"))) { "Invalid nested menu key: $key" }

    val parent = currentMenu()
    val parentPath = parent.nesting?.statePath.orEmpty()
    val relativeKey = (scope.path.drop(parentPath.size) + key).joinToString("/")
    val id = parent.id + "/" + URLEncoder.encode(relativeKey, UTF_8)
    return NestedMenu(
        parent.nesting?.root ?: parent,
        id,
        scope.transaction,
        parent.id,
        scope.path + key,
        componentContext,
    )
}

private fun MessageComponentScope<*>.registerNested(menu: Menu<*>) {
    val pass = messagePass()
    check(pass.nestedMenus.putIfAbsent(menu.id, menu) == null) { "Duplicate nested menu '${menu.id}'" }
    pass.lookup?.menuRegistered(menu)
}

@OptIn(InternalDiscordToolKitApi::class)
private fun MessageComponentScope<*>.messagePass(): MessageRenderPass =
    checkNotNull(execution().pass as? MessageRenderPass) { "Declare nested menus inside message component builders" }
