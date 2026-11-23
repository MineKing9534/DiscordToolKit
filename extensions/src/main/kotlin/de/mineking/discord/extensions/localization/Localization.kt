package de.mineking.discord.extensions.localization

import net.dv8tion.jda.api.interactions.Interaction

val Interaction.effectiveLocale get() = if (isFromGuild) guildLocale else userLocale
