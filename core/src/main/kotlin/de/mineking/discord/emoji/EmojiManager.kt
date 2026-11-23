package de.mineking.discord.emoji

import de.mineking.discord.await
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.entities.emoji.ApplicationEmoji
import java.security.MessageDigest
import java.util.HexFormat

interface EmojiManager {
    fun register(registrar: EmojiRegistrar)
}

class EmojiManagerImpl(val jda: JDA) : EmojiManager {
    private data class RegisteredEmoji(val provider: EmojiProvider, val base: String)
    private data class RegistrationResult(
        val emoji: ApplicationEmoji,
        val created: Boolean,
        val updated: Boolean,
    )

    private val emojis = mutableMapOf<EmojiKey, RegisteredEmoji>()

    override fun register(registrar: EmojiRegistrar) {
        val namespace = registrar.namespace
        require(namespace.matches(namespacePattern)) { "Invalid emoji namespace '$namespace': expected [A-Za-z0-9_]+" }
        registrar.emojis.forEach { (key, provider) ->
            require(key.discordName.matches(namePattern)) { "Invalid emoji name '${key.discordName}'" }
            require(key !in emojis) { "Duplicate emoji '$key'" }

            val base = managedBase(namespace, key.discordName)
            require(emojis.values.none { it.base == base }) {
                "Conflicting emoji name '${key.discordName}' in namespace '$namespace'"
            }

            emojis[key] = RegisteredEmoji(provider, base)
        }
    }

    suspend fun initialize(): ResolvedEmojis {
        val current = jda.retrieveApplicationEmojis().await()
        val registeredBases = emojis.values.map { it.base }.toSet()

        val removed = current.filter { fingerprintedBase(it.name) !in registeredBases }
        removed.forEach {
            it.delete().await()
            logger.info { "Deleted application emoji '${it.name}' (${it.idLong})" }
        }

        val resolved = coroutineScope {
            emojis.map { (key, registered) ->
                async { key to register(registered, current) }
            }.awaitAll()
        }

        val results = resolved.map { it.second }
        logger.info {
            "Emoji sync: created=${results.count { it.created }}, updated=${results.count { it.updated }}, " +
                "unchanged=${results.count { !it.created && !it.updated }}, " +
                "deleted=${removed.size}"
        }
        return ResolvedEmojis(resolved.associate { (key, result) -> key to result.emoji })
    }

    private suspend fun register(
        registered: RegisteredEmoji,
        current: List<ApplicationEmoji>,
    ): RegistrationResult {
        val icon = registered.provider.getImage()
        val base = registered.base

        val name = "${base}_${hash(icon.encoding).take(HashLength)}"

        val existing = current.firstOrNull { it.name == name }
        val outdated = current.filter { fingerprintedBase(it.name) == base && it.idLong != existing?.idLong }
        val emoji = existing ?: jda.createApplicationEmoji(name, icon).await()

        outdated.forEach { it.delete().await() }
        if (existing == null) {
            if (outdated.isEmpty()) {
                logger.info { "Created application emoji '${emoji.name}' (${emoji.idLong}) for '${registered.base}'" }
            } else {
                logger.info { "Replaced application emoji '${registered.base}' with '${emoji.name}' (${emoji.idLong})" }
            }
        }

        return RegistrationResult(
            emoji,
            created = existing == null && outdated.isEmpty(),
            updated = existing == null && outdated.isNotEmpty(),
        )
    }

    private companion object {
        val logger = KotlinLogging.logger {}

        const val HashLength = 12
        const val BaseLength = ApplicationEmoji.EMOJI_NAME_MAX_LENGTH - HashLength - 1
        val namespacePattern = Regex("[A-Za-z0-9_]+")
        val namePattern = Regex("[A-Za-z0-9_]{1,32}")
        val hashPattern = Regex("[0-9a-f]{$HashLength}")

        fun hash(value: String): String = HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)),
        )

        fun fingerprintedBase(name: String): String? {
            val separator = name.lastIndexOf('_')
            if (separator !in 2..BaseLength) return null
            val base = name.substring(0, separator)
            val suffix = name.substring(separator + 1)
            return base.takeIf { it.matches(namePattern) && suffix.matches(hashPattern) }
        }

        fun managedBase(namespace: String, name: String): String {
            val base = "${namespace}_$name"
            require(base.length <= BaseLength) {
                "Emoji base '$base' is too long: namespace_name must be at most $BaseLength characters"
            }
            return base
        }
    }
}
