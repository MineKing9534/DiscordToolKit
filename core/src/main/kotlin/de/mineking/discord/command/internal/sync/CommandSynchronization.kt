package de.mineking.discord.command.internal.sync

import de.mineking.discord.await
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.internal.declaration.frozen
import de.mineking.discord.command.runtime.CommandManager
import de.mineking.discord.command.runtime.SyncMode
import de.mineking.discord.command.runtime.SyncReport
import de.mineking.discord.command.runtime.SyncedCommand
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.entities.Guild
import net.dv8tion.jda.api.interactions.commands.Command
import net.dv8tion.jda.api.interactions.commands.build.CommandData

private val commandSyncLogger = KotlinLogging.logger {}

internal suspend fun synchronizeCommands(manager: CommandManager, target: CommandTarget, mode: SyncMode): SyncReport =
    manager.synchronizationLocks.computeIfAbsent(target) { Mutex() }.withLock {
        val declared = manager.build(target)
        val guild = when (target) {
            CommandTarget.Global -> null
            is CommandTarget.Guild -> requireNotNull(manager.jda.getGuildById(target.id)) { "Guild ${target.id} is not available in the JDA cache" }
        }
        val remote = if (guild == null) manager.jda.retrieveCommands(true).await() else guild.retrieveCommands(true).await()
        val report = planSynchronization(declared, remote, target, mode)
        val changed = (report.created + report.updated).toSet()
        if (mode == SyncMode.ReplaceAll || report.deleted.isNotEmpty()) {
            if (changed.isNotEmpty() || report.deleted.isNotEmpty()) {
                if (guild == null) {
                    manager.jda.updateCommands().addCommands(declared).await()
                } else {
                    guild.updateCommands().addCommands(declared).await()
                }
                report.created.forEach { logCommandChange("Created", it, target) }
                report.updated.forEach { logCommandChange("Replaced", it, target) }
                report.deleted.forEach { logCommandChange("Deleted", it, target) }
            }
        } else {
            upsertChangedCommands(manager.jda, guild, declared, changed, report.created.toSet(), target)
        }
        report
    }

private fun planSynchronization(
    declared: List<CommandData>,
    remote: List<Command>,
    target: CommandTarget,
    mode: SyncMode,
): SyncReport {
    val existing = remote.associateBy { SyncedCommand(it.type, it.name) }
    val desired = declared.map { SyncedCommand(it.type, it.name) }.toSet()
    val created = mutableListOf<SyncedCommand>()
    val updated = mutableListOf<SyncedCommand>()
    val unchanged = mutableListOf<SyncedCommand>()
    for (data in declared) {
        val key = SyncedCommand(data.type, data.name)
        val old = existing[key]
        when {
            old == null -> created += key
            normalized(data, target) == normalized(CommandData.fromCommand(old), target) -> unchanged += key
            else -> updated += key
        }
    }
    val undeclared = remote.map { SyncedCommand(it.type, it.name) }.filterNot { it in desired }
    val removeUndeclared = mode != SyncMode.Upsert
    return SyncReport(
        target,
        frozen(created),
        frozen(updated),
        frozen(unchanged),
        if (removeUndeclared) frozen(undeclared) else emptyList(),
        if (removeUndeclared) emptyList() else frozen(undeclared),
    )
}

private suspend fun upsertChangedCommands(
    jda: JDA,
    guild: Guild?,
    declared: List<CommandData>,
    changed: Set<SyncedCommand>,
    created: Set<SyncedCommand>,
    target: CommandTarget,
) {
    for (data in declared) {
        if (SyncedCommand(data.type, data.name) in changed) {
            if (guild == null) jda.upsertCommand(data).await() else guild.upsertCommand(data).await()
            val command = SyncedCommand(data.type, data.name)
            logCommandChange(if (command in created) "Created" else "Replaced", command, target)
        }
    }
}

private fun logCommandChange(action: String, command: SyncedCommand, target: CommandTarget) {
    commandSyncLogger.info { "$action command '${command.name}' (${command.type}) for $target" }
}

/** Compare only writable metadata, with omitted platform defaults expanded consistently. */
private fun normalized(data: CommandData, target: CommandTarget): Any? {
    val fields = data.toData().toMap().toMutableMap()
    fields.putIfAbsent("default_member_permissions", null)
    if (fields["default_member_permissions"] == "0" || fields["default_member_permissions"] == 0L) {
        fields["default_member_permissions"] = "0"
    }
    fields.putIfAbsent("nsfw", false)
    if (fields["contexts"] == null || (fields["contexts"] as? Collection<*>)?.isEmpty() == true) {
        fields["contexts"] = if (target is CommandTarget.Guild) listOf(0) else listOf(0, 1)
    }
    if (fields["integration_types"] == null || (fields["integration_types"] as? Collection<*>)?.isEmpty() == true) {
        fields["integration_types"] = listOf(0)
    }
    for (key in listOf("contexts", "integration_types")) {
        fields[key] = (fields[key] as? Collection<*>)?.sortedBy { it.toString() }
    }
    return normalizeValue(fields)
}

private fun normalizeValue(value: Any?): Any? = when (value) {
    is Map<*, *> -> {
        val fields = value.entries.associate { it.key.toString() to it.value }.toMutableMap()
        for (key in listOf("name_localizations", "description_localizations")) {
            if (fields[key] == null || (fields[key] as? Map<*, *>)?.isEmpty() == true) fields.remove(key)
        }
        for (key in listOf("options", "choices", "channel_types")) {
            if ((fields[key] as? Collection<*>)?.isEmpty() == true) fields.remove(key)
        }
        (fields["channel_types"] as? Collection<*>)?.let { types ->
            fields["channel_types"] = types.sortedBy { it.toString() }
        }
        if (fields["required"] == false) fields.remove("required")
        if (fields["autocomplete"] == false) fields.remove("autocomplete")
        fields.mapValues { normalizeValue(it.value) }
    }
    is Collection<*> -> value.map(::normalizeValue)
    is Number -> value.toString().toBigDecimal().stripTrailingZeros()
    else -> value
}
