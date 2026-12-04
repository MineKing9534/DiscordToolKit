package de.mineking.discord.menu.components

import de.mineking.discord.markdown.MarkdownScope
import de.mineking.discord.markdown.escapeMarkdown
import de.mineking.discord.markdown.markdown
import de.mineking.discord.menu.MenuDsl
import net.dv8tion.jda.api.components.textdisplay.TextDisplay

fun ComponentScope<TextDisplay>.text(value: String, raw: Boolean = false) =
    component(TextDisplay.of(escapeMarkdown(value, raw)))

/** Builds one text display using Discord Markdown; the parent's component type restrictions still apply. */
inline fun ComponentScope<TextDisplay>.text(content: @MenuDsl MarkdownScope.() -> Unit) = text(markdown(content), raw = true)
