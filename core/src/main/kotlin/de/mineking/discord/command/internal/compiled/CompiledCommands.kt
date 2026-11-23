package de.mineking.discord.command.internal.compiled

import de.mineking.discord.command.CommandRoute
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.internal.declaration.ContextDefinition
import de.mineking.discord.command.internal.declaration.SlashGroup
import de.mineking.discord.command.internal.declaration.SlashLeaf
import de.mineking.discord.command.internal.declaration.SlashNode
import de.mineking.discord.command.internal.declaration.TargetDefinition

/**
 * Compilation binds the declaration model to native Discord routes without mutating it.
 * Dispatch consumes these bindings; metadata projects the same compiled tree for synchronization.
 * Declaration builders must not depend on this representation.
 */
internal data class CompiledCommand(
    val target: CommandTarget,
    val route: CommandRoute,
    val logicalPath: String,
    val slash: SlashLeaf? = null,
    val context: ContextDefinition? = null,
)

internal data class CompiledRoot(val node: SlashNode, val direct: List<CompiledCommand>, val groups: List<CompiledGroup>)
internal data class CompiledGroup(val node: SlashGroup, val leaves: List<CompiledCommand>)
internal data class CompiledTarget(val definition: TargetDefinition, val roots: List<CompiledRoot>, val mounts: List<CompiledCommand>)
