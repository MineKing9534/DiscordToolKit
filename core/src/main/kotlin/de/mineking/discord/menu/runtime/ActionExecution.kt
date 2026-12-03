@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class)

package de.mineking.discord.menu.runtime

import de.mineking.discord.menu.state.StateTransaction
import kotlinx.coroutines.CopyableThreadContextElement
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Revocable authority for one sequential framework body, never inherited by launched children. */
internal class BodyPermit(val transaction: StateTransaction, val render: Boolean = false) {
    @Volatile
    var active = true
}

internal class ActionExecution(private val permit: BodyPermit? = null) :
    CopyableThreadContextElement<BodyPermit?>, AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ActionExecution> {
        private val current = ThreadLocal<BodyPermit?>()

        /** Identity of the currently authorized body; expired permits are never returned. */
        fun currentBodyPermit(): BodyPermit? = current.get()?.takeIf { it.active }

        fun allows(
            transaction: StateTransaction,
            actionOnly: Boolean = false,
            allowReconstruction: Boolean = false,
        ): Boolean {
            val permit = current.get() ?: return false
            return permit.active && permit.transaction === transaction &&
                (permit.render || transaction.executingAction || (allowReconstruction && transaction.reconstructingDeclarations)) &&
                (!actionOnly || !permit.render)
        }
    }

    override fun copyForChild(): ActionExecution = ActionExecution()
    override fun mergeForChild(overwritingElement: CoroutineContext.Element): CoroutineContext =
        if (overwritingElement is ActionExecution) ActionExecution(overwritingElement.permit) else ActionExecution()

    override fun updateThreadContext(context: CoroutineContext): BodyPermit? {
        val previous = current.get()
        current.set(permit)
        return previous
    }

    override fun restoreThreadContext(context: CoroutineContext, oldState: BodyPermit?) {
        current.set(oldState)
    }
}
