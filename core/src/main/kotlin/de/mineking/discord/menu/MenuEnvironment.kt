package de.mineking.discord.menu

import de.mineking.discord.interaction.InteractionScope
import de.mineking.discord.menu.components.ComponentContext
import de.mineking.discord.menu.runtime.MenuContext
import net.dv8tion.jda.api.interactions.Interaction

/** Read-only execution information shared by menu scopes and error handlers. */
interface MenuEnvironment : InteractionScope<Interaction?> {
    val context: MenuContext
    val componentContext: ComponentContext
}
