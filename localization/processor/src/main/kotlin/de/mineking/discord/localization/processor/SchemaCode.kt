package de.mineking.discord.localization.processor

import com.squareup.kotlinpoet.CodeBlock
import de.mineking.discord.localization.catalog.ArgumentSchema
import de.mineking.discord.localization.catalog.ArgumentType
import de.mineking.discord.localization.catalog.BundleSchema
import de.mineking.discord.localization.catalog.MessageSchema
import de.mineking.discord.localization.catalog.PropertySchema

internal fun BundleSchema.code(accessors: Map<String, Map<String, CodeBlock>>): CodeBlock = CodeBlock.builder()
    .add("%T(\n", BundleSchema::class)
    .indent()
    .add("namespace = %S,\n", namespace)
    .add("arguments = %L,\n", listCode(arguments.map { it.code() }))
    .add("messages = %L,\n", listCode(messages.map { it.code(accessors.getValue(it.name)) }))
    .unindent()
    .add(")")
    .build()

private fun ArgumentSchema.code(): CodeBlock = CodeBlock.of(
    "%T(%S, %T.%N, allowUnused = %L)",
    ArgumentSchema::class,
    name,
    ArgumentType::class,
    type.name,
    allowUnused,
)

private fun MessageSchema.code(accessors: Map<String, CodeBlock>): CodeBlock {
    val propertyCode = properties.map { property ->
        CodeBlock.of(
            "%T(%S, %T.%N) { %N -> %L }",
            PropertySchema::class,
            property.path,
            ArgumentType::class,
            property.type.name,
            "value",
            accessors.getValue(property.path),
        )
    }
    return CodeBlock.builder()
        .add("%T(\n", MessageSchema::class)
        .indent()
        .add("name = %S,\n", name)
        .add("key = %S,\n", key)
        .add("arguments = %L,\n", listCode(arguments.map { it.code() }))
        .add("contextArguments = %L,\n", listCode(contextArguments.map { it.code() }))
        .add("properties = %L,\n", listCode(propertyCode))
        .unindent()
        .add(")")
        .build()
}

private fun listCode(elements: List<CodeBlock>): CodeBlock {
    if (elements.isEmpty()) return CodeBlock.of("kotlin.collections.emptyList()")
    val code = CodeBlock.builder().add("kotlin.collections.listOf(\n").indent()
    for (element in elements) {
        code.add("%L,\n", element)
    }
    return code.unindent().add(")").build()
}
