package de.mineking.discord.localization.catalog

import net.dv8tion.jda.api.interactions.DiscordLocale
import java.util.Collections

/** A translation tree node. Sections defensively copy their children. */
sealed interface CatalogNode {
    data class Message(val value: String) : CatalogNode

    class Section(children: Map<String, CatalogNode>) : CatalogNode {
        val children: Map<String, CatalogNode> = Collections.unmodifiableMap(LinkedHashMap(children))

        init {
            require(children.keys.all { it.isNotEmpty() && '.' !in it }) {
                "Section children must have nonempty, undotted names"
            }
        }

        fun node(path: String): CatalogNode? {
            var node: CatalogNode = this
            for (part in path.split('.')) node = (node as? Section)?.children?.get(part) ?: return null
            return node
        }
    }
}

/** Immutable locale-indexed translation trees; absent and explicitly empty sections are distinct. */
class TranslationCatalog(locales: Map<DiscordLocale, CatalogNode.Section>) {
    val locales: Map<DiscordLocale, CatalogNode.Section> = Collections.unmodifiableMap(LinkedHashMap(locales))

    init {
        require(DiscordLocale.UNKNOWN !in locales) { "The localization locales cannot contain UNKNOWN" }
    }

    /** Builds trees using dotted paths, rejecting duplicate messages and conflicting shapes. */
    class Builder {
        private sealed interface Draft
        private class Branch(val children: MutableMap<String, Draft> = linkedMapOf()) : Draft
        private class Leaf(val value: String) : Draft
        private val roots = linkedMapOf<DiscordLocale, Branch>()

        fun put(locale: DiscordLocale, path: String, value: String): Builder = apply {
            val (parent, name) = parent(locale, path)
            require(name !in parent.children) { "Duplicate localization key or conflicting shape '$path'" }
            parent.children[name] = Leaf(value)
        }

        fun section(locale: DiscordLocale, path: String): Builder = apply {
            val (parent, name) = parent(locale, path)
            require(parent.children[name] !is Leaf) { "Conflicting localization shape '$path'" }
            parent.children.getOrPut(name) { Branch() }
        }

        private fun parent(locale: DiscordLocale, path: String): Pair<Branch, String> {
            require(locale != DiscordLocale.UNKNOWN) { "The localization locales cannot contain UNKNOWN" }
            val parts = path.split('.')
            require(parts.all { it.isNotEmpty() }) { "Invalid localization path '$path'" }
            var branch = roots.getOrPut(locale) { Branch() }
            for (part in parts.dropLast(1)) {
                val child = branch.children.getOrPut(part) { Branch() }
                require(child is Branch) { "Conflicting localization shape '$path'" }
                branch = child
            }
            return branch to parts.last()
        }

        fun build(): TranslationCatalog = TranslationCatalog(roots.mapValues { freeze(it.value) })

        private fun freeze(branch: Branch): CatalogNode.Section = CatalogNode.Section(
            branch.children.mapValues { (_, child) ->
                when (child) {
                    is Branch -> freeze(child)
                    is Leaf -> CatalogNode.Message(child.value)
                }
            },
        )
    }
}
