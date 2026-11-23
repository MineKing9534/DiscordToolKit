package de.mineking.discord.test.menu

import de.mineking.discord.menu.runtime.MenuContext
import net.dv8tion.jda.api.interactions.Interaction

internal fun testMenuContext(interaction: Interaction? = null): MenuContext =
    MenuContext(interaction, interaction?.jda ?: buttonEvent().jda)
