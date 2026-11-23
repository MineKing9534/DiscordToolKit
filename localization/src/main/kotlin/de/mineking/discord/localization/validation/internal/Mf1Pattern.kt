package de.mineking.discord.localization.validation.internal

import com.ibm.icu.text.MessagePattern

/** Keeps ICU in charge of MF1 structure, quoting and argument boundaries. */
internal class Mf1Pattern(source: String) {
    val source: String
    val pattern: MessagePattern

    /** ICU argument name to the original Kotlin argument or property path. */
    val names: Map<String, String>

    init {
        // Mask candidate dots without changing offsets. This can also mask literal text, but only
        // ICU-recognized argument spans are rewritten below; all other source text stays untouched.
        val masked = PropertyCandidate.replace(source) { it.value.replace('.', '_') }
        val parsed = MessagePattern(masked)
        val parts = (0 until parsed.countParts()).map { parsed.getPart(it) }.filter {
            it.type == MessagePattern.Part.Type.ARG_NAME || it.type == MessagePattern.Part.Type.ARG_NUMBER
        }
        val originals = parts.map { source.substring(it.index, it.limit) }
        val occupied = originals.toMutableSet()
        var nextAlias = 0
        val aliases = originals.distinct().associateWith { name ->
            if ('.' !in name) {
                name
            } else {
                generateSequence { "localizationProperty${nextAlias++}" }.first { occupied.add(it) }
            }
        }
        this.source = buildString {
            var cursor = 0
            for ((part, name) in parts.zip(originals)) {
                append(source, cursor, part.index)
                append(aliases.getValue(name))
                cursor = part.limit
            }
            append(source, cursor, source.length)
        }
        names = aliases.entries.associate { (original, alias) -> alias to original }
        pattern = MessagePattern(this.source)
    }

    companion object {
        private val PropertyCandidate = Regex("\\{\\s*[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)+")
    }
}
