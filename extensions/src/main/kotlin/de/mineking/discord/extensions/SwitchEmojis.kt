package de.mineking.discord.extensions

import de.mineking.discord.emoji.EmojiKey
import de.mineking.discord.emoji.EmojiProvider
import de.mineking.discord.emoji.EmojiRegistrar

enum class SwitchEmojis(path: String) : EmojiProvider by EmojiProvider.Resource("emojis/switch/$path.png"), EmojiKey {
    OffGray("off_gray"),
    OffRed("off_red"),
    OnBlue("on_blue"),
    OnGreen("on_green"),
    ;

    override val discordName = path

    companion object : EmojiRegistrar {
        override val namespace = "switch"
        override val emojis = entries.associateWith { it }
    }
}
