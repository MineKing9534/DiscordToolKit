package de.mineking.discord.localization

/**
 * Declares a complete localization contract. Properties are shared arguments; functions are messages.
 * Omitted names use the interface name with its first character lowercased. Omitted packages use
 * the Kotlin package after removing the configured basePackage prefix. A package starting with a dot appends
 * its suffix to that inferred package. Other explicit packages are absolute; an empty package selects the catalog root.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
annotation class LocalizationBundle(
    val name: String = Inferred,
    val `package`: String = Inferred,
) {
    companion object {
        /** Default marker that distinguishes inference from an explicit empty package. */
        const val Inferred: String = "<inferred>"
    }
}

/** Marks an interface as a composable group of localization messages. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
annotation class LocalizationMessageGroup

/** Marks a concrete default method on a bundle or message group as an operation, not a message. */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class LocalizationOperation

/** Overrides a function's key relative to its bundle or containing message-group path. */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class LocalizationKey(val value: String)

/** Infrastructure used by generated bindings, not an untyped alternative to their parameter functions. */
@RequiresOptIn(level = RequiresOptIn.Level.ERROR)
@Retention(AnnotationRetention.BINARY)
annotation class LocalizationInternalApi

class LocalizationException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)
