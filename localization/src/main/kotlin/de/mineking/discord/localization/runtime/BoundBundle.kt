package de.mineking.discord.localization.runtime

import de.mineking.discord.localization.LocalizationInternalApi
import de.mineking.discord.localization.catalog.ArgumentSchema
import de.mineking.discord.localization.catalog.BundleSchema
import de.mineking.discord.localization.validation.internal.Mf1Message

/** Runtime bridge for generated implementations. Providers are evaluated once per message invocation. */
@LocalizationInternalApi
class BoundBundle internal constructor(
    private val schema: BundleSchema,
    private val messages: Map<String, Mf1Message>,
    private val providers: Map<String, () -> Any?>,
) {
    fun argument(name: String): Any? {
        val argument = schema.arguments.single { it.name == name }
        return checked(argument, providers.getValue(name)())
    }

    fun format(
        name: String,
        arguments: Map<String, Any?>,
        contextArguments: Map<String, Any?> = emptyMap(),
    ): String {
        val message = schema.messages.single { it.name == name }
        val contextNames = message.contextArguments.map { it.name }.toSet()
        val shared = schema.arguments.filterNot { it.name in contextNames }.associate { it.name to argument(it.name) }
        require(arguments.keys == message.arguments.map { it.name }.toSet()) {
            "Incorrect function arguments for ${schema.namespace}.$name"
        }
        require(contextArguments.keys == message.contextArguments.map { it.name }.toSet()) {
            "Incorrect group parameters for ${schema.namespace}.$name"
        }
        for (argument in message.contextArguments) checked(argument, contextArguments[argument.name])
        for (argument in message.arguments) checked(argument, arguments[argument.name])
        return messages.getValue(name).format(shared + contextArguments + arguments)
    }

    private fun checked(argument: ArgumentSchema, value: Any?): Any? {
        require(
            argument.type.accepts(value),
        ) { "Argument '${argument.name}' in ${schema.namespace} must be ${argument.type}" }
        return value
    }
}
