package de.mineking.discord.test.menu

import de.mineking.discord.menu.Action
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.MenuListener
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.components.ActionComponent
import net.dv8tion.jda.api.components.replacer.ComponentReplacer
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.tree.MessageComponentTree
import net.dv8tion.jda.api.entities.Message
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.utils.AttachmentUpdate
import net.dv8tion.jda.api.utils.FileUpload
import net.dv8tion.jda.api.utils.messages.MessageEditBuilder
import net.dv8tion.jda.api.utils.messages.MessageEditData
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class MenuListenerTest {
    private fun MessageEditData.menuListenerTexts() = MessageComponentTree.of(
        components,
    ).findAll(TextDisplay::class.java).map { it.content }

    @Test
    fun `pending render restores unchanged source and source update skips restoration`() = runTest {
        val pending = { _: de.mineking.discord.menu.runtime.MenuContext, _: Message ->
            MessageEditBuilder().setComponents(emptyList()).build()
        }

        for ((rerender, ephemeral) in listOf(false to false, true to false, false to true, true to true)) {
            val errors = mutableListOf<Throwable>()
            val runtime = MenuRuntime(errorHandler = { errors += exception }, pendingRenderPolicy = pending)
            val menu = runtime.registerMessageMenu("pending-$rerender") {
                val run = action<ButtonInteractionEvent, Unit>("run", Defer.Edit) {
                    if (rerender) rerender()
                }
                text("Content")
                actionRow { button(run, "Run") }
            }
            val initial = runtime.create(menu, testMenuContext())
            val transport = MenuListenerTransport(initial, ephemeral, componentId = initial.customIds.single())
            MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
            coroutineContext.job.children.toList().joinAll()

            assertTrue(errors.isEmpty(), errors.toString())
            assertEquals(
                listOf("editMessage") + if (rerender) listOf("editOriginal") else listOf("editMessageById"),
                transport.calls,
            )
            assertEquals(if (rerender) 0 else 1, transport.webhookEditCalls)
        }
    }

    @Test
    fun `resolved source media is retained for initial deferred and later pending edits`() = runTest {
        val scenarios = listOf(Defer.Edit to 0.milliseconds, Defer.Edit to 150.milliseconds, Defer.Reply(false) to 0.milliseconds)
        for ((index, scenario) in scenarios.withIndex()) {
            for (update in listOf(false, true)) {
                val (defer, policyDelay) = scenario
                val errors = mutableListOf<Throwable>()
                val runtime = MenuRuntime(
                    errorHandler = { errors += exception },
                    pendingRenderPolicy = { _, source ->
                        delay(policyDelay)
                        val disabled = MessageComponentTree.of(source.components).replace(
                            ComponentReplacer.of(ActionComponent::class.java, { true }) { it.withDisabled(true) },
                        )
                        MessageEditBuilder().useComponentsV2().setComponents(disabled.components).build()
                    },
                )
                val menu = runtime.registerMessageMenu("media-$index-$update") {
                    val run = action<ButtonInteractionEvent, Unit>("run", defer) {
                        if (update) rerender()
                    }
                    receivedMediaComponents().forEach { component(it) }
                    actionRow { button(run, "Run") }
                }
                val initial = runtime.create(menu, testMenuContext())
                val transport = MenuListenerTransport(
                    initial,
                    componentId = initial.customIds.single(),
                    attachments = receivedMediaAttachments(),
                )
                MenuListener(runtime, this@runTest).onGenericComponentInteractionCreate(transport.componentEvent())
                coroutineContext.job.children.toList().joinAll()

                assertTrue(errors.isEmpty(), errors.toString())
                assertEquals(2, transport.edits.size)
                for (edit in transport.edits) {
                    assertTrue(edit.allDistinctFiles.none { it is FileUpload })
                    assertEquals(
                        setOf("101", "102", "103", "104"),
                        edit.attachments.filterIsInstance<AttachmentUpdate>().map { it.id }.toSet(),
                    )
                }
            }
        }
    }

    @Test
    fun `runtime failure remains primary when pending restoration fails`() = runTest {
        val failure = IllegalStateException("handler failed")
        val restoreFailure = IllegalStateException("restore failed")
        val errors = mutableListOf<Throwable>()
        val runtime = MenuRuntime(
            errorHandler = { errors += exception },
            pendingRenderPolicy = { _, _ -> MessageEditBuilder().setComponents(emptyList()).build() },
        )
        val menu = runtime.registerMessageMenu("pending-failure") {
            val run = action<ButtonInteractionEvent, Unit>("run", Defer.Edit) { throw failure }
            actionRow { button(run, "Run") }
        }
        val initial = runtime.create(menu, testMenuContext())
        val transport = MenuListenerTransport(
            initial,
            componentId = initial.customIds.single(),
            webhookEditFailure = restoreFailure,
            webhookEditFailureCall = 1,
        )
        MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
        coroutineContext.job.children.toList().joinAll()

        assertEquals(1, errors.size)
        assertSame(failure, errors.single())
        assertEquals(1, transport.webhookEditCalls)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `pending render starts before a suspending target body`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var gateHandling = false
        var bodyStarted = false
        val runtime = MenuRuntime(
            pendingRenderPolicy = { _, _ -> MessageEditBuilder().setComponents(emptyList()).build() },
        )
        val menu = runtime.registerMessageMenu("pending-before-body") {
            bodyStarted = true
            if (gateHandling) gate.await()
            val run = action<ButtonInteractionEvent, Unit>("run", Defer.Edit) {}
            actionRow { button(run, "Run") }
        }
        val initial = runtime.create(menu, testMenuContext())
        gateHandling = true
        bodyStarted = false
        val transport = MenuListenerTransport(initial, componentId = initial.customIds.single())

        MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
        runCurrent()

        assertTrue(bodyStarted)
        assertEquals(listOf("editMessage"), transport.calls)

        gate.complete(Unit)
        coroutineContext.job.children.toList().joinAll()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `queued interactions defer without editing over the active interaction`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val runtime = MenuRuntime(pendingRenderPolicy = { _, _ ->
            MessageEditBuilder().setComponents(emptyList()).build()
        })
        val menu = runtime.registerMessageMenu("queued-pending") {
            val run = action<ButtonInteractionEvent, Unit>("run", Defer.Edit) { gate.await() }
            actionRow { button(run, "Run") }
        }
        val initial = runtime.create(menu, testMenuContext())
        val first = MenuListenerTransport(initial, componentId = initial.customIds.single())
        val second = MenuListenerTransport(initial, componentId = initial.customIds.single())
        val listener = MenuListener(runtime, this)
        listener.onGenericComponentInteractionCreate(first.componentEvent())
        runCurrent()
        assertEquals(listOf("editMessage"), first.calls)

        listener.onGenericComponentInteractionCreate(second.componentEvent())
        runCurrent()
        assertEquals(listOf("deferEdit"), second.calls)

        gate.complete(Unit)
        coroutineContext.job.children.toList().joinAll()
        assertEquals(listOf("editMessage", "editMessageById"), first.calls)
        assertEquals(listOf("deferEdit", "editMessageById", "editMessageById"), second.calls)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `slow pending policies defer promptly and are evaluated only once`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var policyCalls = 0
        var actionStarted = false
        val runtime = MenuRuntime(pendingRenderPolicy = { _, _ ->
            policyCalls++
            gate.await()
            MessageEditBuilder().setComponents(emptyList()).build()
        })
        val menu = runtime.registerMessageMenu("slow-pending") {
            val run = action<ButtonInteractionEvent, Unit>("run", Defer.Edit) { actionStarted = true }
            actionRow { button(run, "Run") }
        }
        val initial = runtime.create(menu, testMenuContext())
        val transport = MenuListenerTransport(initial, componentId = initial.customIds.single())
        MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
        advanceTimeBy(101)
        runCurrent()
        assertEquals(listOf("deferEdit"), transport.calls)
        assertTrue(!actionStarted)

        gate.complete(Unit)
        coroutineContext.job.children.toList().joinAll()
        assertEquals(1, policyCalls)
        assertTrue(actionStarted)
        assertEquals(listOf("deferEdit", "editMessageById", "editMessageById"), transport.calls)
    }

    @Test
    fun `null pending payload keeps plain deferral for ordinary and ephemeral sources`() = runTest {
        for (ephemeral in listOf(false, true)) {
            var policyCalls = 0
            val runtime = MenuRuntime(pendingRenderPolicy = { _, _ ->
                policyCalls++
                null
            })
            val menu = runtime.registerMessageMenu("null-pending") {
                val run = action<ButtonInteractionEvent, Unit>("run", Defer.Edit) {}
                actionRow { button(run, "Run") }
            }
            val initial = runtime.create(menu, testMenuContext())
            val transport = MenuListenerTransport(initial, ephemeral, componentId = initial.customIds.single())
            MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("deferEdit"), transport.calls)
            assertEquals(1, policyCalls)
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `reply menu rendering and delivery overlap a delayed pending edit before restoration`() = runTest {
        val pendingEdit = CompletableFuture<Void>()
        val renderGate = CompletableDeferred<Unit>()
        var renderingStarted = false
        val errors = mutableListOf<Throwable>()
        val runtime = MenuRuntime(
            errorHandler = { errors += exception },
            pendingRenderPolicy = { _, _ -> MessageEditBuilder().setComponents(emptyList()).build() },
        )
        val profile = runtime.registerMessageMenu("parallel-profile") {
            renderingStarted = true
            renderGate.await()
            text("Profile")
        }
        val leaderboard = runtime.registerMessageMenu("parallel-leaderboard") {
            val details = action<ButtonInteractionEvent, Unit>("details", Defer.Reply(false)) { replyMenu(profile) }
            actionRow { button(details, "Details") }
        }
        val initial = runtime.create(leaderboard, testMenuContext())
        val transport = MenuListenerTransport(
            initial,
            componentId = initial.customIds.single(),
            firstWebhookEditCompletion = pendingEdit,
        )
        MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
        runCurrent()
        assertTrue(renderingStarted)
        assertTrue(!pendingEdit.isDone)
        assertEquals(listOf("deferReply", "editMessageById"), transport.calls)

        renderGate.complete(Unit)
        runCurrent()
        assertEquals(listOf("deferReply", "editMessageById", "editOriginal"), transport.calls)
        assertEquals(1, transport.webhookEditCalls) // Restoration must wait for pending delivery.

        pendingEdit.complete(null)
        coroutineContext.job.children.toList().joinAll()
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals(listOf("deferReply", "editMessageById", "editOriginal", "editMessageById"), transport.calls)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `streamed source updates wait for pending delivery while the action runs in parallel`() = runTest {
        val pendingEdit = CompletableFuture<Void>()
        var actionStarted = false
        val errors = mutableListOf<Throwable>()
        val runtime = MenuRuntime(
            errorHandler = { errors += exception },
            pendingRenderPolicy = { _, _ -> MessageEditBuilder().setComponents(emptyList()).build() },
        )
        val menu = runtime.registerMessageMenu("parallel-source-update") {
            val run = action<ButtonInteractionEvent, Unit>("run", Defer.Reply(false)) {
                actionStarted = true
                rerender()
                reply("Done")
            }
            actionRow { button(run, "Run") }
        }
        val initial = runtime.create(menu, testMenuContext())
        val transport = MenuListenerTransport(
            initial,
            componentId = initial.customIds.single(),
            firstWebhookEditCompletion = pendingEdit,
        )
        MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
        runCurrent()
        assertTrue(actionStarted)
        assertEquals(listOf("deferReply", "editMessageById"), transport.calls)

        pendingEdit.complete(null)
        coroutineContext.job.children.toList().joinAll()
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals(listOf("deferReply", "editMessageById", "editMessageById", "editOriginal"), transport.calls)
        assertEquals(2, transport.webhookEditCalls) // A committed source update must not be restored.
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `action failure waits for delayed pending delivery before restoring the source`() = runTest {
        val pendingEdit = CompletableFuture<Void>()
        val failure = IllegalStateException("action failed during pending delivery")
        val errors = mutableListOf<Throwable>()
        val runtime = MenuRuntime(
            errorHandler = { errors += exception },
            pendingRenderPolicy = { _, _ -> MessageEditBuilder().setComponents(emptyList()).build() },
        )
        val menu = runtime.registerMessageMenu("parallel-action-failure") {
            val run = action<ButtonInteractionEvent, Unit>("run", Defer.Reply(false)) { throw failure }
            actionRow { button(run, "Run") }
        }
        val initial = runtime.create(menu, testMenuContext())
        val transport = MenuListenerTransport(
            initial,
            componentId = initial.customIds.single(),
            firstWebhookEditCompletion = pendingEdit,
        )
        MenuListener(runtime, this).onGenericComponentInteractionCreate(transport.componentEvent())
        runCurrent()
        assertTrue(!pendingEdit.isCancelled)
        assertTrue(errors.isEmpty())
        assertEquals(listOf("deferReply", "editMessageById"), transport.calls)

        pendingEdit.complete(null)
        coroutineContext.job.children.toList().joinAll()
        assertSame(failure, errors.single())
        assertEquals(listOf("deferReply", "editMessageById", "editMessageById"), transport.calls)
    }

    @Test
    fun `ordinary and ephemeral component interactions update only the event snapshot`() = runTest {
        for (ephemeral in listOf(false, true)) {
            val errors = mutableListOf<Throwable>()
            val runtime = MenuRuntime(errorHandler = { errors += exception })
            val menu = runtime.registerMessageMenu("event-message") {
                var count by state("count", 7)
                val increment = action<ButtonInteractionEvent, Unit>("increment") { count++ }
                text("$count")
                actionRow { button(increment, "+") }
            }
            val initial = runtime.create(menu, testMenuContext())
            val transport = MenuListenerTransport(initial, ephemeral, componentId = initial.customIds.single())
            MenuListener(
                runtime,
                this,
            ).onGenericComponentInteractionCreate(transport.componentEvent())
            coroutineContext.job.children.toList().joinAll()
            assertTrue(errors.isEmpty(), errors.toString())
            assertTrue(transport.reads.isEmpty())
            assertEquals(listOf("deferEdit", "editOriginal"), transport.calls)
            assertEquals(listOf("8"), transport.edits.single().menuListenerTexts())
        }
    }

    @Test
    fun `parameter dispatch uses event bindings rather than newly rendered data`() = runTest {
        var offeredId = 42
        val received = mutableListOf<Int>()
        val errors = mutableListOf<Throwable>()
        val runtime = MenuRuntime(errorHandler = { errors += exception })
        val menu = runtime.registerMessageMenu("event-binding") {
            val choose = action<ButtonInteractionEvent, Int>("choose") { id -> received += id }
            renderOnly { actionRow { button(choose.bind(offeredId), "Choose") } }
        }
        val eventSnapshot = runtime.create(menu, testMenuContext())
        offeredId = 73
        runtime.create(menu, testMenuContext()) // A different rendering does not replace the event's supplied snapshot.
        val transport = MenuListenerTransport(eventSnapshot, componentId = eventSnapshot.customIds.single())
        MenuListener(
            runtime,
            this,
        ).onGenericComponentInteractionCreate(transport.componentEvent())
        coroutineContext.job.children.toList().joinAll()
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals(listOf(42), received)
        assertEquals(listOf("deferEdit"), transport.calls)
        assertTrue(transport.reads.isEmpty())
    }

    @Test
    fun `save only modal submission leaves its deferred reply for the developer to complete`() = runTest {
        var saved = false
        val errors = mutableListOf<Throwable>()
        val runtime = MenuRuntime(errorHandler = { errors += exception })
        val modal = runtime.registerModalMenu("save-only") {
            title("Save")
            text("Form")
            onSubmit {
                delay(1.milliseconds)
                saved = true
            }
        }
        val rendered = runtime.create(modal, testMenuContext())
        val transport = MenuListenerTransport(null, modalId = rendered.id)
        MenuListener(runtime, this).onModalInteraction(transport.modalEvent())
        coroutineContext.job.children.toList().joinAll()
        assertTrue(saved)
        assertTrue(errors.isEmpty(), errors.toString())
        assertEquals(listOf("deferReply"), transport.calls)
        assertTrue(transport.edits.isEmpty())
    }

    @Test
    fun `standalone modal submissions work with or without an origin message and never fetch`() = runTest {
        for (sourceKind in listOf("none", "ordinary", "ephemeral")) {
            val errors = mutableListOf<Throwable>()
            val runtime = MenuRuntime(errorHandler = { errors += exception })
            val output = runtime.registerMessageMenu<Int>("modal-output") {
                val count by state("count", fromInput { input })
                text("$count")
                actionRow { button(Action.None, "Value") }
            }
            val modal = runtime.registerModalMenu(
                "event-modal",
                defer = if (sourceKind == "none") Defer.Reply(false) else Defer.Edit,
            ) {
                val count by state("count", 10)
                title("Edit")
                onSubmit {
                    if (sourceKind == "none") replyMenu(output, count + 1) else replaceMenu(output, count + 1)
                }
                text("Form")
            }
            val rendered = runtime.create(modal, testMenuContext())
            val origin = if (sourceKind == "none") {
                null
            } else {
                runtime.create(output, 99, testMenuContext())
            }
            val transport = MenuListenerTransport(origin, sourceKind == "ephemeral", modalId = rendered.id)
            MenuListener(runtime, this).onModalInteraction(transport.modalEvent())
            coroutineContext.job.children.toList().joinAll()
            assertTrue(errors.isEmpty(), errors.toString())
            assertTrue(transport.reads.isEmpty())
            assertEquals(
                listOf(
                    if (origin == null) {
                        "deferReply"
                    } else {
                        "deferEdit"
                    },
                    "editOriginal",
                ),
                transport.calls,
            )
            assertEquals(listOf("11"), transport.edits.single().menuListenerTexts())
        }
    }
}
