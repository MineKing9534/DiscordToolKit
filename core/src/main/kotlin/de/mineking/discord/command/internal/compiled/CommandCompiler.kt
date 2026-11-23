package de.mineking.discord.command.internal.compiled

import de.mineking.discord.command.CommandRoute
import de.mineking.discord.command.internal.declaration.ContextDefinition
import de.mineking.discord.command.internal.declaration.SlashGroup
import de.mineking.discord.command.internal.declaration.SlashLeaf
import de.mineking.discord.command.internal.declaration.SlashNode
import de.mineking.discord.command.internal.declaration.TargetDefinition
import de.mineking.discord.command.internal.declaration.frozen
import de.mineking.discord.command.internal.declaration.validateName
import de.mineking.discord.command.internal.declaration.validateOption
import de.mineking.discord.command.internal.declaration.validateSettings
import de.mineking.discord.command.internal.declaration.validateText
import net.dv8tion.jda.api.interactions.commands.Command

internal fun compileTarget(definition: TargetDefinition): CompiledTarget = TargetCompiler(definition).compile()

/** One compilation owns its route index and preserves declaration order for dispatch and metadata. */
private class TargetCompiler(private val definition: TargetDefinition) {
    private val commands = linkedMapOf<CommandRoute, CompiledCommand>()

    fun compile(): CompiledTarget {
        val roots = definition.slash.map(::compileRoot)
        definition.contexts.forEach(::compileContext)
        validateCommandCounts(roots.size)
        return CompiledTarget(definition, frozen(roots), frozen(commands.values))
    }

    private fun compileRoot(node: SlashNode): CompiledRoot {
        validateName(node.name)
        validateSettings(node.overrides.resolve(definition.settings), definition.target)
        val path = SlashPath(listOf(node.name))
        if (node is SlashLeaf) return CompiledRoot(node, listOf(compileLeaf(node, path)), emptyList())
        check(node is SlashGroup)
        validateGroup(node, root = true)
        require(node.children.size <= 25) { "Root '${node.name}' has more than 25 native children" }
        val direct = mutableListOf<CompiledCommand>()
        val groups = mutableListOf<CompiledGroup>()
        for (child in node.children) {
            validateName(child.name)
            when (child) {
                is SlashLeaf -> direct += compileLeaf(child, path.child(child.name))
                is SlashGroup -> groups += compileNativeGroup(child, path)
            }
        }
        return CompiledRoot(node, frozen(direct), frozen(groups))
    }

    private fun compileNativeGroup(group: SlashGroup, root: SlashPath): CompiledGroup {
        validateGroup(group)
        val path = root.child(group.name).copy(nativeGroup = group.name)
        val leaves = group.children.flatMap { flatten(it, path.child(it.name)) }
        require(leaves.size <= 25) { "Native group '${path.logicalName}' has more than 25 flattened leaves" }
        return CompiledGroup(group, frozen(leaves))
    }

    /** Discord supports one group level; deeper declaration names become a joined subcommand name. */
    private fun flatten(node: SlashNode, path: SlashPath): List<CompiledCommand> = when (node) {
        is SlashLeaf -> listOf(compileLeaf(node, path))
        is SlashGroup -> {
            validateGroup(node)
            node.children.flatMap { flatten(it, path.child(it.name)) }
        }
    }

    private fun compileLeaf(leaf: SlashLeaf, path: SlashPath): CompiledCommand {
        require(path.isRoot || leaf.overrides.isEmpty) {
            "Command settings can only be overridden on native roots, not subcommand '${path.logicalName}'"
        }
        validateLeaf(leaf)
        val route = path.route()
        route.subcommand?.let(::validateName)
        val command = CompiledCommand(definition.target, route, path.logicalName, slash = leaf)
        val previous = commands.putIfAbsent(route, command)
        require(previous == null) {
            "Emitted route collision: '${previous?.logicalPath}' and '${command.logicalPath}' both produce $route"
        }
        return command
    }

    private fun compileContext(context: ContextDefinition) {
        validateSettings(context.overrides.resolve(definition.settings), definition.target)
        validateText(context.name, 1, 32, "Context command names")
        val route = CommandRoute(context.type, context.name.defaultValue)
        val command = CompiledCommand(definition.target, route, context.name.defaultValue, context = context)
        require(commands.putIfAbsent(route, command) == null) { "Duplicate context command '${context.name}'" }
    }

    private fun validateCommandCounts(slashCount: Int) {
        require(slashCount <= 100) { "A target supports at most 100 slash commands" }
        for (type in listOf(Command.Type.USER, Command.Type.MESSAGE)) {
            require(definition.contexts.count { it.type == type } <= 5) { "A target supports at most 5 $type commands" }
        }
    }
}

/** Keeps the diagnostic declaration path distinct from Discord's two-level route. */
private data class SlashPath(val segments: List<String>, val nativeGroup: String? = null) {
    val isRoot: Boolean get() = segments.size == 1
    val logicalName: String get() = segments.joinToString("/")

    fun child(name: String): SlashPath = copy(segments = segments + name)

    fun route(): CommandRoute {
        val subcommand = when {
            isRoot -> null
            nativeGroup == null -> segments.last()
            else -> segments.drop(2).joinToString("_")
        }
        return CommandRoute(Command.Type.SLASH, segments.first(), nativeGroup, subcommand)
    }
}

private fun validateGroup(group: SlashGroup, root: Boolean = false) {
    require(root || group.overrides.isEmpty) {
        "Command settings can only be overridden on native roots, not nested group '${group.name}'"
    }
    validateName(group.name)
    validateText(group.description, 1, 100, "Group description")
    require(group.children.isNotEmpty()) { "Group '${group.name}' is empty" }
}

private fun validateLeaf(leaf: SlashLeaf) {
    validateName(leaf.name)
    validateText(leaf.description, 1, 100, "Command description")
    require(leaf.options.size <= 25) { "Command '${leaf.name}' has more than 25 options" }
    leaf.options.forEach(::validateOption)
}
