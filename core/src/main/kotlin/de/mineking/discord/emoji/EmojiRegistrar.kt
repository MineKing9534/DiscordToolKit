package de.mineking.discord.emoji

import net.dv8tion.jda.api.entities.Icon

interface EmojiProvider {
    fun getImage(): Icon

    class Resource(private val path: String) : EmojiProvider {
        override fun getImage(): Icon {
            val resource = requireNotNull(javaClass.classLoader.getResourceAsStream(path))
            return resource.use { Icon.from(it) }
        }
    }
}

interface EmojiRegistrar {
    val namespace: String
    val emojis: Map<out EmojiKey, EmojiProvider>
}

interface EmojiKey {
    val discordName: String
}
