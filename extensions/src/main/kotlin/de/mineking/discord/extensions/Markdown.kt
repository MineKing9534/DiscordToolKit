package de.mineking.discord.extensions

import de.mineking.discord.emoji.EmojiKey
import de.mineking.discord.markdown.MarkdownScope

context(context: DiscordToolKitContext<*>)
fun MarkdownScope.emoji(emoji: EmojiKey) {
    emoji(context.emojis[emoji])
}
