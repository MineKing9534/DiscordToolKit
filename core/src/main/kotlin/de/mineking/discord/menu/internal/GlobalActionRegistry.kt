package de.mineking.discord.menu.internal

import de.mineking.discord.menu.ActionDefinition
import de.mineking.discord.menu.runtime.InvalidMenuState
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.runtime.UnavailableAction

/** Retains the same definitions that local owners reconstruct on each pass. */
internal class GlobalActionRegistry(val runtime: MenuRuntime) {
    private val definitions = linkedMapOf<Int, ActionDefinition>()
    private val keys = linkedSetOf<String>()
    private var sealed = false

    fun seal() {
        sealed = true
    }

    fun checkOpen() {
        check(!sealed) { "Declare global actions at startup, before rendering or handling interactions" }
    }

    fun install(plans: List<ActionPlan>, additions: List<ActionDefinition>) {
        checkOpen()
        val newKeys = plans.map { it.key }
        require(newKeys.distinct().size == newKeys.size && newKeys.none { it in keys }) {
            "Duplicate global action '${newKeys.firstOrNull { it in keys } ?: newKeys.first()}'"
        }
        val hashes = mutableSetOf<Int>()
        for (definition in additions) {
            val previous = definitions[definition.hash]
            require(previous == null && hashes.add(definition.hash)) {
                "Global action hash collision between '${previous?.key}' and '${definition.key}'"
            }
        }
        keys.addAll(newKeys)
        additions.forEach { definitions[it.hash] = it }
    }

    fun find(hash: Int): ActionDefinition? {
        seal()
        return definitions[hash]
    }

    fun resolve(route: ComponentRoute): ActionDefinition {
        seal()
        val action = definitions[route.actionHash] ?: throw UnavailableAction("This global action is no longer registered")
        if (action.defer != route.defer) throw InvalidMenuState("Global action deferral does not match the interaction")
        return action
    }
}
