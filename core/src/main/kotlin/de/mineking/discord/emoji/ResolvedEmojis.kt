package de.mineking.discord.emoji

import net.dv8tion.jda.api.entities.emoji.ApplicationEmoji

class ResolvedEmojis(private val emojis: Map<EmojiKey, ApplicationEmoji>) {
    operator fun get(key: EmojiKey) = requireNotNull(emojis[key])
}
