package de.mineking.discord.menu

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.runtime.ActionExecution
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.state.StateTransaction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A value evaluated on its first eligible [await] and shared by later eligible reads. */
class DeferredValue<T> internal constructor(
    private val default: T,
    private val transaction: StateTransaction,
    private val declarationPhase: MenuPhase,
    private val provider: suspend () -> T,
) {
    private val mutex = Mutex()
    private var evaluation: Evaluation<T>? = null

    /**
     * During handler reconstruction, returns the configured default without starting the provider.
     * In other contexts, concurrent awaits share one provider attempt. Successes and failures are
     * cached for later awaits. The value is only usable within its declaring interaction.
     */
    suspend fun await(): T {
        checkAwaitContext()
        if (shouldReturnDefault()) return default

        return when (val attempt = getAttempt()) {
            is Attempt.Ready -> attempt.value
            is Attempt.Failed -> throw attempt.failure
            is Attempt.Join -> attempt.result.await()
            is Attempt.Run -> runProvider(attempt.result)
        }
    }

    private fun checkAwaitContext() {
        check(ActionExecution.currentBodyPermit()?.transaction === transaction) {
            "Deferred values may only be awaited during their declaring interaction"
        }
    }

    private fun shouldReturnDefault(): Boolean =
        declarationPhase == MenuPhase.Handle &&
            transaction.activePhase != MenuPhase.Render &&
            !ActionExecution.allows(transaction, actionOnly = true)

    private suspend fun getAttempt(): Attempt<T> = mutex.withLock {
        when (val current = evaluation) {
            is Evaluation.Ready -> Attempt.Ready(current.value)
            is Evaluation.Failed -> Attempt.Failed(current.failure)
            is Evaluation.Running -> Attempt.Join(current.result)
            null -> CompletableDeferred<T>().let { result ->
                evaluation = Evaluation.Running(result)
                Attempt.Run(result)
            }
        }
    }

    private suspend fun runProvider(result: CompletableDeferred<T>): T {
        @Suppress("TooGenericExceptionCaught")
        try {
            val value = provider()
            mutex.withLock { evaluation = Evaluation.Ready(value) }
            result.complete(value)
            return value
        } catch (failure: Throwable) {
            storeFailure(result, failure)
            result.completeExceptionally(failure)
            throw failure
        }
    }

    private suspend fun storeFailure(result: CompletableDeferred<T>, failure: Throwable) {
        withContext(NonCancellable) {
            mutex.withLock {
                if ((evaluation as? Evaluation.Running)?.result === result) {
                    evaluation = Evaluation.Failed(failure)
                }
            }
        }
    }

    private sealed interface Attempt<out T> {
        data class Ready<T>(val value: T) : Attempt<T>
        data class Failed<T>(val failure: Throwable) : Attempt<T>
        data class Join<T>(val result: CompletableDeferred<T>) : Attempt<T>
        data class Run<T>(val result: CompletableDeferred<T>) : Attempt<T>
    }

    private sealed interface Evaluation<out T> {
        data class Running<T>(val result: CompletableDeferred<T>) : Evaluation<T>
        data class Ready<T>(val value: T) : Evaluation<T>
        data class Failed<T>(val failure: Throwable) : Evaluation<T>
    }
}

/** Creates a deferred value tied to this menu execution. Cache the wrapper with [cache] to reuse it across passes. */
@OptIn(InternalDiscordToolKitApi::class)
fun <T> DeclarationScope.lazy(default: T, provider: suspend () -> T): DeferredValue<T> {
    val scope = execution()
    return DeferredValue(default, scope.transaction, scope.phase, provider)
}
