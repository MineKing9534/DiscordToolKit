package de.mineking.discord.localization.validation.internal

import de.mineking.discord.localization.LocalizationException

/** Only expected validation failures are recoverable; cancellation and fatal errors propagate. */
internal class CatalogErrors {
    private val failures = mutableListOf<IllegalArgumentException>()

    fun add(message: String) {
        failures += LocalizationException(message)
    }

    fun collect(context: String? = null, block: () -> Unit) {
        try {
            block()
        } catch (e: IllegalArgumentException) {
            failures += if (context == null) e else LocalizationException("$context: ${e.message}", e)
        }
    }

    fun failure(): LocalizationException? = failures.takeIf { it.isNotEmpty() }?.let {
        LocalizationException(it.joinToString("\n") { error -> error.message ?: error.toString() }, it.first()).also { error ->
            it.drop(1).forEach(error::addSuppressed)
        }
    }

    fun throwIfAny() {
        failure()?.let { throw it }
    }
}
