package de.mineking.discord.menu.internal

import de.mineking.discord.menu.ActionDefinition
import de.mineking.discord.menu.Menu

/** Match state belongs to one execution; the shared control-flow signal contains no mutable data. */
internal class LookupTarget private constructor(private val actionHash: Int?, private val menuId: String?) {
    private var matched = false

    fun actionRegistered(action: ActionDefinition) {
        if (action.hash == actionHash) {
            matched = true
            throw LookupComplete
        }
    }

    fun menuRegistered(menu: Menu<*>) {
        if (menu.id == menuId) {
            matched = true
            throw LookupComplete
        }
    }

    fun actionAlreadyRegistered(pass: RenderPass): Boolean = actionHash != null && actionHash in pass.actions

    suspend fun run(body: suspend () -> Unit) {
        try {
            body()
        } catch (signal: LookupComplete) {
            if (!matched) throw signal
        }
    }

    companion object {
        fun action(hash: Int): LookupTarget = LookupTarget(hash, null)
        fun menu(id: String): LookupTarget = LookupTarget(null, id)
    }
}

/** Ordinary application Exception handlers must not consume the lookup control signal. */
private object LookupComplete : Throwable(null, null, false, false) {
    @Suppress("UnusedPrivateFunction") // Java serialization hook.
    private fun readResolve(): Any = LookupComplete
}
