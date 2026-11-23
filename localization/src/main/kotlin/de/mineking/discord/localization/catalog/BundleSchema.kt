package de.mineking.discord.localization.catalog

import java.time.Instant
import java.util.Date

/** Argument categories understood by the MF1 validator. Objects and enums support plain interpolation and select. */
enum class ArgumentType {
    String,
    Boolean,
    Byte,
    Short,
    Int,
    Long,
    Float,
    Double,
    Date,
    Instant,
    Object,
    Enum,
    Dynamic,
    ;

    internal val numeric: Boolean get() = this in setOf(Byte, Short, Int, Long, Float, Double, Dynamic)
    internal val temporal: Boolean get() = this == Date || this == Instant || this == Dynamic

    internal fun accepts(value: Any?): Boolean = when (this) {
        String -> value is String
        Boolean -> value is Boolean
        Byte -> value is Byte
        Short -> value is Short
        Int -> value is Int
        Long -> value is Long
        Float -> value is Float
        Double -> value is Double
        Date -> value is Date
        Instant -> value is Instant
        Object -> value != null
        Enum -> value is Enum<*>
        Dynamic -> true
    }
}

data class ArgumentSchema(val name: String, val type: ArgumentType, val allowUnused: Boolean = false)

/** A property path and its generated, reflection-free accessor from the root argument. */
data class PropertySchema(
    val path: String,
    val type: ArgumentType,
    val read: ((Any) -> Any?)? = null,
)

data class MessageSchema(
    val name: String,
    val key: String,
    val arguments: List<ArgumentSchema> = emptyList(),
    val properties: List<PropertySchema> = emptyList(),
    val contextArguments: List<ArgumentSchema> = emptyList(),
)

/** A Kotlin-declared contract shared by compile-time verification and runtime catalog loading. */
data class BundleSchema(
    val namespace: String,
    val arguments: List<ArgumentSchema>,
    val messages: List<MessageSchema>,
) {
    init {
        require(namespace.isNotBlank()) { "A bundle namespace must not be blank" }
        require(
            arguments.map { it.name }.distinct().size == arguments.size,
        ) { "Duplicate shared arguments in $namespace" }
        require(
            messages.map { it.name }.distinct().size == messages.size,
        ) { "Overloaded message functions are not supported in $namespace" }
        require(messages.map { it.key }.distinct().size == messages.size) { "Duplicate message keys in $namespace" }
        for (message in messages) {
            require(message.properties.map { it.path }.distinct().size == message.properties.size) {
                "Duplicate property paths for $namespace.${message.key}"
            }
            val localNames = message.contextArguments.map { it.name } + message.arguments.map { it.name }
            require(localNames.distinct().size == localNames.size) {
                "Duplicate or shadowed local arguments for $namespace.${message.key}"
            }
            require(message.arguments.none { it.name in arguments.map(ArgumentSchema::name) }) {
                "Message arguments cannot shadow bundle arguments for $namespace.${message.key}"
            }
        }
    }
}
