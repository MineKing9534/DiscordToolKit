package de.mineking.discord.menu.runtime

import de.mineking.discord.menu.ActionDefinition
import de.mineking.discord.menu.ActionScope
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.Menu
import de.mineking.discord.menu.MenuEnvironment
import de.mineking.discord.menu.MenuRenderScope
import de.mineking.discord.menu.PendingRenderPolicy
import de.mineking.discord.menu.components.ComponentId
import de.mineking.discord.menu.internal.ActionOwner
import de.mineking.discord.menu.internal.ComponentRoute
import de.mineking.discord.menu.internal.GlobalActionRegistry
import de.mineking.discord.menu.internal.LookupTarget
import de.mineking.discord.menu.internal.MenuCodec
import de.mineking.discord.menu.internal.MenuSnapshot
import de.mineking.discord.menu.internal.ModalSnapshot
import de.mineking.discord.menu.internal.ParentSnapshot
import de.mineking.discord.menu.internal.RenderPass
import de.mineking.discord.menu.message.MessageMenu
import de.mineking.discord.menu.message.MessageRenderPass
import de.mineking.discord.menu.message.MessageRenderScope
import de.mineking.discord.menu.message.RenderedMessage
import de.mineking.discord.menu.message.encodeMessage
import de.mineking.discord.menu.modal.ModalMenu
import de.mineking.discord.menu.modal.ModalRenderPass
import de.mineking.discord.menu.modal.ModalRenderScope
import de.mineking.discord.menu.modal.encodeModal
import de.mineking.discord.menu.state.MenuMemory
import de.mineking.discord.menu.state.StateTransaction
import kotlinx.coroutines.withContext
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import net.dv8tion.jda.api.modals.Modal
import net.dv8tion.jda.api.utils.messages.MessageCreateData
import kotlin.coroutines.CoroutineContext

private const val GlobalActionsMenuId = "_global_actions"

internal sealed interface MenuReply {
    data class Message(val message: RenderedMessage, val replace: Boolean, val ephemeral: Boolean?) : MenuReply
    data class Modal(val modal: net.dv8tion.jda.api.modals.Modal) : MenuReply
    data class Parent(val replace: Boolean, val ephemeral: Boolean?) : MenuReply
    data class Data(val message: MessageCreateData, val ephemeral: Boolean?) : MenuReply
}

sealed interface MenuResult {
    data class Updated(val message: RenderedMessage) : MenuResult
    data class ReplyMenu(
        val message: RenderedMessage,
        val replace: Boolean,
        val updateOriginal: RenderedMessage? = null,
        val ephemeral: Boolean? = null,
    ) : MenuResult
    data class ReplyModal(val modal: Modal, val updateOriginal: RenderedMessage? = null) : MenuResult
    data class ReplyMessage(
        val message: MessageCreateData,
        val ephemeral: Boolean?,
        val updateOriginal: RenderedMessage? = null,
    ) : MenuResult
    data object Unchanged : MenuResult
}

internal data class ComponentResponsePlan(val defer: Defer, val pendingPolicy: PendingRenderPolicy?)

/** Owns definitions and shared memory; each interaction reconstructs its own state and reply intents. */
class MenuRuntime(
    val errorHandler: MenuErrorHandler = MenuErrorHandler.Default,
    var pendingRenderPolicy: PendingRenderPolicy? = null,
) {
    internal val codec = MenuCodec()
    internal val memory = MenuMemory()
    private val definitions = linkedMapOf<String, Menu<*>>()

    internal val globalActions = GlobalActionRegistry(this)

    /** Creates and registers a message menu owned by this runtime. IDs are shared with modal menus. */
    @JvmName("registerParameterizedMessageMenu")
    fun <I> registerMessageMenu(
        id: String,
        errorHandler: MenuErrorHandler? = null,
        pendingRenderPolicy: PendingRenderPolicy? = null,
        body: suspend MessageRenderScope<I>.() -> Unit,
    ): MessageMenu<I> = registerRoot(MessageMenu(this, id, errorHandler, body, pendingRenderPolicy))

    fun registerMessageMenu(
        id: String,
        errorHandler: MenuErrorHandler? = null,
        pendingRenderPolicy: PendingRenderPolicy? = null,
        body: suspend MessageRenderScope<Unit>.() -> Unit,
    ): MessageMenu<Unit> = registerRoot(MessageMenu(this, id, errorHandler, body, pendingRenderPolicy))

    /** Creates and registers a standalone modal owned by this runtime. IDs are shared with message menus. */
    @JvmName("registerParameterizedModalMenu")
    fun <I> registerModalMenu(
        id: String,
        errorHandler: MenuErrorHandler? = null,
        defer: Defer = Defer.Reply(ephemeral = false),
        body: suspend ModalRenderScope<I>.() -> Unit,
    ): ModalMenu<I> = registerRoot(ModalMenu(this, id, errorHandler, defer, body))

    fun registerModalMenu(
        id: String,
        errorHandler: MenuErrorHandler? = null,
        defer: Defer = Defer.Reply(ephemeral = false),
        body: suspend ModalRenderScope<Unit>.() -> Unit,
    ): ModalMenu<Unit> = registerRoot(ModalMenu(this, id, errorHandler, defer, body))

    private fun <M : Menu<*>> registerRoot(menu: M): M {
        require(menu.id != GlobalActionsMenuId && !menu.id.startsWith("$GlobalActionsMenuId/")) {
            "Menu ID '$GlobalActionsMenuId' is reserved for global actions"
        }
        require(menu.id !in definitions) { "Duplicate menu '${menu.id}'" }
        definitions[menu.id] = menu
        return menu
    }

    private suspend fun handleGlobalAction(
        route: ComponentRoute,
        parameter: ByteArray?,
        context: MenuContext,
        deliverSource: (suspend (MenuResult) -> Unit)? = null,
    ): MenuResult {
        val action = globalActions.resolve(route)
        val snapshot = MenuSnapshot(GlobalActionsMenuId, emptyMap())
        val tx = transaction(globalActionsMenu, snapshot, creating = false)
        val scope = invoke(
            globalActionsMenu,
            tx,
            action,
            route.defer,
            parameter,
            context,
            MenuErrorStage.Action,
            bodyComplete = { this.deliverSource(globalActionsMenu, tx, context, deliverSource) },
        )
        return duringMenuExecution(globalActionsMenu, MenuErrorStage.Action, action.key, environment = scope) {
            finish(globalActionsMenu, tx, context)
        }
    }

    suspend fun renderGlobalReply(
        context: MenuContext,
        body: suspend MessageRenderScope<Unit>.() -> Unit,
    ): RenderedMessage {
        val menu = MessageMenu(this, GlobalActionsMenuId, null, body)
        val tx = transaction(menu, MenuSnapshot(GlobalActionsMenuId, emptyMap()), creating = true, input = Unit)
        val pass = MessageRenderPass(menu = menu, globalActionsOnly = true)
        val scope = runMessageBody(menu, tx, context, MenuPhase.Render, pass)
        return duringMenuExecution(menu, MenuErrorStage.Encode, environment = scope) {
            encodeMessage(scope, tx.snapshotFor(), codec)
        }
    }

    private val globalActionsMenu = MessageMenu<Unit>(this, GlobalActionsMenuId, null, {})

    internal fun errorHandlerFor(menuId: String?): MenuErrorHandler? = definitions[
        menuId?.substringBefore(
            '/',
        ),
    ]?.errorHandler

    suspend fun <I> create(menu: MessageMenu<I>, input: I, context: MenuContext): RenderedMessage {
        registered(menu)
        val snapshot = initialSnapshot(menu)
        val tx = transaction(menu, snapshot, true, input)
        val scope = execute(menu, tx, context, MenuPhase.Render)
        return duringMenuExecution(menu, MenuErrorStage.Encode, environment = scope) { encodeMessage(scope, tx.snapshotFor(), codec) }
    }

    suspend fun create(menu: MessageMenu<Unit>, context: MenuContext): RenderedMessage = create(
        menu,
        Unit,
        context,
    )

    suspend fun <I> create(menu: ModalMenu<I>, input: I, context: MenuContext): Modal {
        registered(menu)
        val snapshot = initialSnapshot(menu)
        val tx = transaction(menu, snapshot, true, input)
        val scope = execute(menu, tx, context, MenuPhase.Render)
        return duringMenuExecution(menu, MenuErrorStage.Encode, environment = scope) { encodeModal(scope, tx.snapshotFor(), codec) }
    }

    suspend fun create(menu: ModalMenu<Unit>, context: MenuContext): Modal = create(menu, Unit, context)

    private fun registered(menu: Menu<*>) {
        val root = menu.nesting?.root ?: menu
        check(definitions[root.id] === root) { "Menu '${menu.id}' belongs to another runtime" }
    }

    private fun initialSnapshot(menu: Menu<*>): MenuSnapshot {
        val parent = menu.nesting?.let { nested -> nested.source.snapshotFor(nested.parentId) }
        return MenuSnapshot(
            menu.id,
            emptyMap(),
            parents = parent?.let { it.parents + ParentSnapshot(it.menuId, it.state) }.orEmpty(),
        )
    }

    private fun rootFor(id: String): Menu<*> = definitions[id.substringBefore('/')]
        ?: throw InvalidMenuState("Menu root '${id.substringBefore('/')}' is not registered")

    /** Supply every interactive ID in the owned message, including for global-only messages. */
    fun deferral(componentIds: List<ComponentId>, clickedId: String): Defer {
        val (_, route) = decodeComponentInteraction(componentIds, clickedId)
        return componentDeferral(route)
    }

    internal fun componentResponsePlan(componentIds: List<ComponentId>, clickedId: String): ComponentResponsePlan {
        val (snapshot, route) = decodeComponentInteraction(componentIds, clickedId)
        return ComponentResponsePlan(componentDeferral(route), initialPendingPolicy(snapshot, route))
    }

    private fun componentDeferral(route: ComponentRoute): Defer {
        if (route.global) globalActions.resolve(route)
        return route.defer
    }

    private fun initialPendingPolicy(snapshot: MenuSnapshot, route: ComponentRoute): PendingRenderPolicy? {
        if (route.defer != Defer.Edit || route.global || route.actionHash == 0) return null
        val root = rootFor(snapshot.menuId)
        // Nested policies are only known after evaluating the parent declarations.
        if (snapshot.menuId != root.id || root !is MessageMenu<*>) return null
        return root.pendingRenderPolicy(pendingRenderPolicy)
    }

    fun deferral(modalId: String): Defer = deferral(modalId, emptyList())

    fun deferral(modalId: String, fieldIds: List<ComponentId>): Defer = codec.decodeModal(modalId, fieldIds).defer

    /** Supply every interactive ID in the owned message; [clickedId] need not have an ownership prefix. */
    suspend fun handle(
        componentIds: List<ComponentId>,
        clickedId: String,
        context: MenuContext,
    ): MenuResult = handleStreaming(componentIds, clickedId, context, beforeAction = null, deliverSource = null)

    /** Delivers the source commit before waiting for structured action children. */
    internal suspend fun handleStreaming(
        componentIds: List<ComponentId>,
        clickedId: String,
        context: MenuContext,
        beforeAction: (suspend (Menu<*>) -> Unit)? = null,
        deliverSource: (suspend (MenuResult) -> Unit)? = null,
    ): MenuResult {
        val (snapshot, route) = decodeComponentInteraction(componentIds, clickedId)
        val parameter = snapshot.arguments[route.index]
        if (route.global) return handleGlobalAction(route, parameter, context, deliverSource)
        if (route.actionHash == 0) return noAction(parameter)
        val root = rootFor(snapshot.menuId)
        val isRoot = snapshot.menuId == root.id
        if (isRoot && root !is MessageMenu<*>) {
            throw InvalidMenuState("'${snapshot.menuId}' is not a message menu")
        }
        val tx = transaction(root, snapshot, false)
        if (isRoot) beforeAction?.invoke(root)
        val scope = executeResolved(
            snapshot.menuId,
            tx,
            context,
            MenuPhase.Handle,
            LookupTarget.action(route.actionHash),
            modal = false,
            beforeMenuResolved = if (isRoot) null else beforeAction,
        )
        val menu = tx.menu as MessageMenu<*>
        val action = checkNotNull(
            scope.pass,
        ).actions[route.actionHash] ?: throw UnavailableAction("This action is no longer available")
        val actionScope = invoke(
            menu,
            tx,
            action,
            route.defer,
            parameter,
            context,
            MenuErrorStage.Action,
            bodyComplete = { this.deliverSource(menu, tx, context, deliverSource) },
        )
        return duringMenuExecution(menu, MenuErrorStage.Action, action.key, environment = actionScope) { finish(menu, tx, context) }
    }

    suspend fun handleModal(modalId: String, context: MenuContext): MenuResult = handleModalStreaming(modalId, context, null)

    internal suspend fun handleModalStreaming(
        modalId: String,
        context: MenuContext,
        deliverSource: (suspend (MenuResult) -> Unit)?,
    ): MenuResult {
        val fieldIds = (context.interaction as? ModalInteractionEvent)?.values.orEmpty().map { ComponentId(it.uniqueId, it.customId) }
        val decoded = codec.decodeModal(modalId, fieldIds)
        val snapshot = decoded.snapshot
        val root = rootFor(snapshot.menuId)
        if (snapshot.menuId == root.id && root !is ModalMenu<*>) {
            throw InvalidMenuState("'${snapshot.menuId}' is not a modal menu")
        }
        val tx = transaction(root, snapshot, false)
        val scope = executeResolved(
            snapshot.menuId,
            tx,
            context,
            MenuPhase.Handle,
            null,
            modal = true,
        ) as ModalRenderScope<*>
        return submitModal(tx.menu as ModalMenu<*>, tx, scope, decoded, context, deliverSource)
    }

    /** Runs submission bodies in one coordinator before completing the interaction. */
    private suspend fun submitModal(
        menu: ModalMenu<*>,
        tx: StateTransaction,
        scope: ModalRenderScope<*>,
        decoded: ModalSnapshot,
        context: MenuContext,
        deliverSource: (suspend (MenuResult) -> Unit)?,
    ): MenuResult {
        val snapshot = decoded.snapshot
        return duringMenuExecution(menu, MenuErrorStage.ModalSubmit, environment = scope) {
            if (scope.submissionDefer != decoded.defer) throw InvalidMenuState("Modal deferral does not match the interaction")
            val inputs = prepareModalInputs(scope, context, snapshot, decoded.fieldCount)
            if (scope.submissions.isNotEmpty() && context.interaction != null && context.interaction !is ModalInteractionEvent) {
                throw InvalidMenuState("Modal submissions require a ModalInteractionEvent")
            }
            var environment: MenuEnvironment = scope
            try {
                runAction(tx) {
                    withContext(ActionExecution()) {
                        for (input in inputs) {
                            environment = invoke(
                                menu, tx, input.action, decoded.defer, input.captures, context, MenuErrorStage.ModalSubmit,
                                validateDefer = false,
                                prepared = input.callback,
                                actionContext = coroutineContext,
                            )
                        }
                        for (submission in scope.submissions) {
                            val bodyContext = coroutineContext
                            val permit = BodyPermit(tx)
                            withContext(ActionExecution(permit)) {
                                val handler = ActionScope(
                                    tx,
                                    context,
                                    submission.environment,
                                    decoded.defer,
                                    ModalInteractionEvent::class.java,
                                    coroutineContext = bodyContext + ActionExecution(),
                                    bodyPermit = permit,
                                )
                                environment = handler
                                tx.executingAction = true
                                try {
                                    duringMenuExecution(menu, MenuErrorStage.ModalSubmit, environment = handler) {
                                        submission.callback(handler)
                                    }
                                } finally {
                                    tx.endActionBody(permit)
                                }
                            }
                        }
                        this@MenuRuntime.deliverSource(menu, tx, context, deliverSource)
                    } // All handler bodies run before awaiting their explicit children.
                }
            } catch (failure: Exception) {
                duringMenuExecution(menu, MenuErrorStage.ModalSubmit, environment = environment) { throw failure }
            }
            duringMenuExecution(menu, MenuErrorStage.ModalSubmit, environment = environment) { finish(menu, tx, context) }
        }
    }

    /** Validate the complete envelope before resolving the clicked control's route. */
    private fun decodeComponentInteraction(
        componentIds: List<ComponentId>,
        clickedId: String,
    ): Pair<MenuSnapshot, ComponentRoute> {
        val clicked = componentIds.find { it.customId == clickedId }
            ?: throw UnavailableAction("This control is not part of the supplied message snapshot")
        val snapshot = codec.decode(componentIds)
        return snapshot to codec.route(clicked.uniqueId)
    }

    private fun noAction(parameter: ByteArray?): MenuResult {
        if (parameter != null) throw InvalidMenuState("An inert action cannot have parameters")
        return MenuResult.Unchanged
    }

    private fun transaction(menu: Menu<*>, snapshot: MenuSnapshot, creating: Boolean, input: Any? = null): StateTransaction {
        globalActions.seal()
        return StateTransaction(snapshot, creating, input, this, menu)
    }

    private suspend fun invoke(
        menu: Menu<*>,
        tx: StateTransaction,
        action: ActionDefinition,
        defer: Defer,
        parameter: ByteArray?,
        context: MenuContext,
        stage: MenuErrorStage,
        validateDefer: Boolean = true,
        prepared: (suspend ActionScope<*>.() -> Unit)? = null,
        bodyComplete: suspend () -> Unit = {},
        actionContext: CoroutineContext? = null,
    ): ActionScope<*> {
        var environment: ActionScope<*>? = null
        suspend fun runBody(bodyContext: CoroutineContext): ActionScope<*> {
            val permit = BodyPermit(tx)
            return withContext(ActionExecution(permit)) {
                val scope = ActionScope(
                    tx,
                    context,
                    action.environment,
                    defer,
                    action.eventType,
                    globalAction = action.owner is ActionOwner.Global,
                    coroutineContext = bodyContext + ActionExecution(),
                    bodyPermit = permit,
                )
                environment = scope
                tx.executingAction = true
                try {
                    requireMenuState(!validateDefer || action.defer == defer, "Action deferral does not match the interaction")
                    requireMenuState(
                        action.parameterized == (parameter != null),
                        if (action.parameterized) {
                            "Missing parameter for action '${action.key}'"
                        } else {
                            "Unexpected parameter for action '${action.key}'"
                        },
                    )
                    context.interaction?.let { interaction ->
                        val received = interaction.javaClass.simpleName.ifEmpty { interaction.javaClass.superclass.simpleName }
                        requireMenuState(
                            action.eventType.isInstance(interaction),
                            "Action '${action.key}' expects ${action.eventType.simpleName}, received $received",
                        )
                    }
                    if (prepared == null) action.callback(scope, parameter) else prepared(scope)
                } finally {
                    tx.endActionBody(permit)
                }
                bodyComplete()
                scope
            }
        }
        try {
            // One coordinator owns all explicit children, independently of individual body contexts.
            return if (actionContext == null) {
                runAction(tx) {
                    withContext(ActionExecution()) { runBody(coroutineContext) }
                }
            } else {
                runBody(actionContext)
            }
        } catch (failure: Exception) {
            duringMenuExecution(menu, stage, action.key, environment = environment) { throw failure }
        }
    }

    private suspend fun <T> runAction(tx: StateTransaction, block: suspend () -> T): T {
        try {
            return block()
        } catch (failure: Exception) {
            (tx.reply as? MenuReply.Data)?.message?.let { message ->
                try {
                    message.close()
                } catch (closeFailure: Exception) {
                    failure.addSuppressed(closeFailure)
                }
            }
            throw failure
        }
    }

    private suspend fun deliverSource(
        menu: Menu<*>,
        tx: StateTransaction,
        context: MenuContext,
        deliver: (suspend (MenuResult) -> Unit)?,
    ) {
        if (deliver == null || menu !is MessageMenu<*> || !tx.canUpdateSource) return
        val update = renderUpdate(menu, tx, context) ?: return
        duringMenuExecution(menu, MenuErrorStage.Transport) { deliver(MenuResult.Updated(update)) }
        tx.sourceDelivered = true
    }

    private fun requireMenuState(condition: Boolean, message: String) {
        if (!condition) throw InvalidMenuState(message)
    }

    private suspend fun finish(menu: Menu<*>, tx: StateTransaction, context: MenuContext): MenuResult {
        check(!tx.hasReply || tx.reply != null) { "The reserved reply did not finish preparation" }
        return when (val reply = tx.reply) {
            is MenuReply.Modal -> {
                MenuResult.ReplyModal(reply.modal, if (menu is MessageMenu<*>) renderUpdate(menu, tx, context) else null)
            }

            is MenuReply.Parent -> replyParent(menu, tx, context, reply.replace, reply.ephemeral)

            is MenuReply.Data -> {
                val update = try {
                    if (menu is MessageMenu<*>) renderUpdate(menu, tx, context) else null
                } catch (failure: Exception) {
                    try {
                        reply.message.close()
                    } catch (closeFailure: Exception) {
                        failure.addSuppressed(closeFailure)
                    }
                    throw failure
                }
                MenuResult.ReplyMessage(reply.message, reply.ephemeral, update)
            }

            is MenuReply.Message -> {
                MenuResult.ReplyMenu(
                    reply.message,
                    reply.replace,
                    if (!reply.replace && menu is MessageMenu<*>) {
                        renderUpdate(menu, tx, context)
                    } else {
                        null
                    },
                    reply.ephemeral,
                )
            }

            null -> {
                if (menu is MessageMenu<*>) {
                    renderUpdate(menu, tx, context)
                        ?.let { MenuResult.Updated(it) }
                        ?: MenuResult.Unchanged
                } else {
                    MenuResult.Unchanged
                }
            }
        }
    }

    private suspend fun replyParent(
        menu: Menu<*>,
        tx: StateTransaction,
        context: MenuContext,
        replace: Boolean,
        ephemeral: Boolean?,
    ): MenuResult.ReplyMenu {
        val parentId = checkNotNull(tx.snapshot.parents.lastOrNull()) { "This menu has no parent" }.menuId
        val snapshot = tx.snapshotFor(parentId)
        val restored = transaction(rootFor(parentId), snapshot, creating = false)
        val scope = executeResolved(
            parentId,
            restored,
            context,
            MenuPhase.Render,
            null,
            modal = false,
        ) as MessageRenderScope<*>
        val parent = restored.menu as MessageMenu<*>
        val message = duringMenuExecution(parent, MenuErrorStage.Encode, environment = scope) { encodeMessage(scope, restored.snapshotFor(), codec) }
        val update = if (!replace && menu is MessageMenu<*>) renderUpdate(menu, tx, context) else null
        return MenuResult.ReplyMenu(message, replace, update, ephemeral)
    }

    private suspend fun renderUpdate(
        menu: MessageMenu<*>,
        tx: StateTransaction,
        context: MenuContext,
    ): RenderedMessage? {
        if (tx.sourceDelivered || (!tx.changed && !tx.renderRequested)) return null
        val scope = execute(menu, tx, context, MenuPhase.Render)
        return duringMenuExecution(menu, MenuErrorStage.Encode, environment = scope) { encodeMessage(scope, tx.snapshotFor(), codec) }
    }

    private suspend fun execute(
        menu: MessageMenu<*>,
        tx: StateTransaction,
        context: MenuContext,
        phase: MenuPhase,
    ): MessageRenderScope<*> = executeResolved(
        menu.id,
        tx,
        context,
        phase,
        null,
        modal = false,
    ) as MessageRenderScope<*>

    private suspend fun execute(
        menu: ModalMenu<*>,
        tx: StateTransaction,
        context: MenuContext,
        phase: MenuPhase,
    ): ModalRenderScope<*> = executeResolved(menu.id, tx, context, phase, null, modal = true) as ModalRenderScope<*>

    /** Parent scopes collect declarations, but never emit their presentation into the child. */
    private suspend fun executeResolved(
        id: String,
        tx: StateTransaction,
        context: MenuContext,
        phase: MenuPhase,
        lookup: LookupTarget?,
        modal: Boolean,
        beforeMenuResolved: (suspend (Menu<*>) -> Unit)? = null,
    ): MenuRenderScope<*, *> {
        var menu = rootFor(id)
        var inherited: MessageRenderPass? = null
        val segments = id.split('/')
        var prefix = segments.first()
        for (segment in segments.drop(1)) {
            if (menu !is MessageMenu<*>) throw InvalidMenuState("Only message menus can declare nested menus")
            prefix += "/$segment"
            val target = LookupTarget.menu(prefix)
            val pass = MessageRenderPass(target, menu, inherited, reconstructingParent = true)
            runMessageBody(menu, tx, context, phase, pass)
            menu = pass.nestedMenus[prefix] ?: throw UnavailableAction("Nested menu '$prefix' is no longer available")
            inherited = pass
        }
        if (modal != (menu is ModalMenu<*>)) throw InvalidMenuState("Menu '$id' has the wrong message/modal kind")
        tx.menu = menu
        beforeMenuResolved?.invoke(menu)
        return when (menu) {
            is MessageMenu<*> -> runMessageBody(menu, tx, context, phase, MessageRenderPass(lookup, menu, inherited))
            is ModalMenu<*> -> runModalBody(menu, tx, context, phase, ModalRenderPass(lookup, menu, inherited))
            else -> error("Unsupported menu definition")
        }
    }

    private fun configure(scope: MenuRenderScope<*, *>, menu: Menu<*>) {
        menu.nesting?.let { nested ->
            scope.path = nested.statePath
            scope.componentContext = nested.context
        }
    }

    private suspend fun <I> runMessageBody(
        menu: MessageMenu<I>,
        tx: StateTransaction,
        context: MenuContext,
        phase: MenuPhase,
        pass: MessageRenderPass,
    ): MessageRenderScope<I> {
        val scope = MessageRenderScope<I>(tx, context, phase, pass)
        return runBody(menu, scope, pass, MenuErrorStage.RenderPass) { menu.body(scope) }
    }

    private suspend fun <I> runModalBody(
        menu: ModalMenu<I>,
        tx: StateTransaction,
        context: MenuContext,
        phase: MenuPhase,
        pass: ModalRenderPass,
    ): ModalRenderScope<I> {
        val scope = ModalRenderScope<I>(tx, context, phase, pass)
        return runBody(menu, scope, pass, MenuErrorStage.ModalRender) { menu.body(scope) }
    }

    private suspend fun <S : MenuRenderScope<*, *>> runBody(
        menu: Menu<*>,
        scope: S,
        pass: RenderPass,
        renderStage: MenuErrorStage,
        body: suspend () -> Unit,
    ): S = duringMenuExecution(
        menu,
        if (scope.phase == MenuPhase.Handle) MenuErrorStage.HandlePass else renderStage,
        environment = scope,
    ) {
        configure(scope, menu)
        scope.transaction.duringDeclarations(scope.phase) {
            val lookup = pass.lookup
            if (lookup == null) {
                body()
            } else if (!lookup.actionAlreadyRegistered(pass)) {
                lookup.run(body)
            }
        }
        scope
    }
}
