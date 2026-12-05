package de.mineking.discord.test.command

import gnu.trove.map.hash.TLongObjectHashMap
import net.dv8tion.jda.api.interactions.commands.OptionMapping
import net.dv8tion.jda.api.interactions.commands.OptionType
import net.dv8tion.jda.api.utils.data.DataObject

fun stringOptionMapping(name: String, value: String): OptionMapping = scalarOptionMapping(name, value, OptionType.STRING)

fun longOptionMapping(name: String, value: Long): OptionMapping = scalarOptionMapping(name, value, OptionType.INTEGER)

private fun scalarOptionMapping(name: String, value: Any, type: OptionType): OptionMapping = OptionMapping(
    DataObject.empty().put("name", name).put("value", value).put("type", type.key),
    TLongObjectHashMap<Any>(0),
    // Scalar options never resolve entities or require a live JDA instance.
    null,
    null,
)
