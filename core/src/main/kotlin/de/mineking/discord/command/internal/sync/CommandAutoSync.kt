package de.mineking.discord.command.internal.sync

import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.runtime.CommandManager
import de.mineking.discord.command.runtime.SyncMode
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.events.StatusChangeEvent
import net.dv8tion.jda.api.events.session.ReadyEvent
import net.dv8tion.jda.api.events.session.ShutdownEvent
import net.dv8tion.jda.api.hooks.ListenerAdapter
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

private val syncLogger = KotlinLogging.logger {}

internal fun startCommandAutoSync(manager: CommandManager, scope: CoroutineScope) {
    val configuration = manager.autoSync ?: return
    val targets = configuration.targets ?: manager.configuredTargets
    if (targets.isEmpty() || !manager.autoSyncStarted.compareAndSet(false, true)) return
    scope.launch {
        try {
            awaitCommandReady(manager.jda)
            for (target in targets) {
                syncTarget(manager, target, configuration.mode)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            syncLogger.error(failure) { "Command startup synchronization failed while waiting for JDA" }
        }
    }
}

private suspend fun syncTarget(manager: CommandManager, target: CommandTarget, mode: SyncMode) {
    try {
        val report = manager.synchronize(target, mode)
        syncLogger.info {
            "Command sync $target ($mode): created=${report.created.size}, updated=${report.updated.size}, " +
                "unchanged=${report.unchanged.size}, deleted=${report.deleted.size}, retained=${report.retained.size}"
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        syncLogger.error(failure) { "Command startup synchronization failed for $target ($mode)" }
    }
}

/** Register first and then check status so readiness between construction and attachment cannot be missed. */
private suspend fun awaitCommandReady(jda: JDA) = suspendCancellableCoroutine<Unit> { continuation ->
    val completed = AtomicBoolean()
    lateinit var listener: ListenerAdapter
    fun finish(cancelled: Boolean = false) {
        if (completed.compareAndSet(false, true)) {
            jda.removeEventListener(listener)
            if (cancelled) {
                continuation.cancel(CancellationException("JDA shut down before command synchronization"))
            } else {
                continuation.resume(Unit)
            }
        }
    }
    fun checkStatus(status: JDA.Status) {
        when (status) {
            JDA.Status.CONNECTED -> finish()
            JDA.Status.SHUTDOWN, JDA.Status.SHUTTING_DOWN, JDA.Status.FAILED_TO_LOGIN -> finish(cancelled = true)
            else -> Unit
        }
    }
    listener = object : ListenerAdapter() {
        override fun onStatusChange(event: StatusChangeEvent) = checkStatus(event.newStatus)
        override fun onReady(event: ReadyEvent) = finish()
        override fun onShutdown(event: ShutdownEvent) = finish(cancelled = true)
    }
    jda.addEventListener(listener)
    continuation.invokeOnCancellation {
        if (completed.compareAndSet(false, true)) jda.removeEventListener(listener)
    }
    checkStatus(jda.status)
}

internal data class AutoSyncConfiguration(val mode: SyncMode, val targets: Set<CommandTarget>?)
