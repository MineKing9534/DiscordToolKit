package de.mineking.discord.command

import net.dv8tion.jda.api.interactions.IntegrationType
import net.dv8tion.jda.api.interactions.InteractionContextType
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions

/** Native-root overrides. Null inherits the target default; subcommands cannot override native-root settings. */
@CommandDsl
interface CommandSettingsScope {
    var defaultPermissions: DefaultMemberPermissions?
    var interactionContexts: Set<InteractionContextType>?
    var integrationTypes: Set<IntegrationType>?
    var nsfw: Boolean?
}
