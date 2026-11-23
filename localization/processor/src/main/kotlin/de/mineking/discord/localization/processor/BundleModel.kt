package de.mineking.discord.localization.processor

import com.google.devtools.ksp.symbol.KSFile
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.TypeName
import com.squareup.kotlinpoet.TypeVariableName
import de.mineking.discord.localization.catalog.BundleSchema

internal data class BundleModel(
    val packageName: String,
    val typeName: ClassName,
    val generatedName: String,
    val internal: Boolean,
    val file: KSFile,
    val schema: BundleSchema,
    val argumentTypes: Map<String, TypeName>,
    val functionTypes: Map<String, FunctionTypes>,
    val members: List<GroupMember>,
    val propertyAccessors: Map<String, Map<String, CodeBlock>> = emptyMap(),
    val dependencies: Set<KSFile> = setOf(file),
)

internal data class GroupProperty(val name: String, val type: TypeName)

internal sealed interface GroupMember {
    val functionName: String
}

internal data class GroupMessage(
    override val functionName: String,
    val schemaName: String,
) : GroupMember

internal data class FunctionTypes(
    val typeVariables: List<TypeVariableName>,
    val parameterTypes: List<TypeName>,
)

internal data class GroupFactory(
    override val functionName: String,
    val parameterNames: List<String>,
    val parameterTypes: List<TypeName>,
    val typeVariables: List<TypeVariableName>,
    val returnType: TypeName,
    val group: MessageGroupModel,
) : GroupMember

internal data class MessageGroupModel(
    val typeName: TypeName,
    val properties: List<GroupProperty>,
    val members: List<GroupMember>,
)
