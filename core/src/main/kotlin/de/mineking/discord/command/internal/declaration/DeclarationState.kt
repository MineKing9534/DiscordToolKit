package de.mineking.discord.command.internal.declaration

import de.mineking.discord.command.CommandSettingsScope
import net.dv8tion.jda.api.interactions.IntegrationType
import net.dv8tion.jda.api.interactions.InteractionContextType
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions
import java.util.Collections

internal fun <T> frozen(values: Collection<T>): List<T> = Collections.unmodifiableList(ArrayList(values))
internal fun <T> frozenSet(values: Collection<T>): Set<T> = Collections.unmodifiableSet(LinkedHashSet(values))

/** Shared by a declaration and its nested builders; snapshots must not retain mutable inputs. */
internal class DeclarationLifetime {
    private var open = true

    fun checkOpen() {
        check(open) { "This command declaration has already been finalized" }
    }

    fun close() {
        open = false
    }
}

internal class CommandSettingsBuilder(val lifetime: DeclarationLifetime = DeclarationLifetime()) : CommandSettingsScope {
    override var defaultPermissions: DefaultMemberPermissions? = null
        set(value) {
            lifetime.checkOpen()
            field = value
        }

    override var interactionContexts: Set<InteractionContextType>? = null
        set(value) {
            lifetime.checkOpen()
            field = value?.let(::frozenSet)
        }

    override var integrationTypes: Set<IntegrationType>? = null
        set(value) {
            lifetime.checkOpen()
            field = value?.let(::frozenSet)
        }

    override var nsfw: Boolean? = null
        set(value) {
            lifetime.checkOpen()
            field = value
        }

    fun snapshot(): CommandSettingsOverrides =
        CommandSettingsOverrides(defaultPermissions, interactionContexts, integrationTypes, nsfw)
}
