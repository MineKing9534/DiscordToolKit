package de.mineking.discord.localization.processor

import com.google.devtools.ksp.isPublic
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeParameter
import com.google.devtools.ksp.symbol.Modifier
import com.google.devtools.ksp.symbol.Origin
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.ParameterizedTypeName.Companion.parameterizedBy
import com.squareup.kotlinpoet.TypeName
import com.squareup.kotlinpoet.WildcardTypeName
import com.squareup.kotlinpoet.ksp.toClassName
import de.mineking.discord.localization.catalog.ArgumentType
import de.mineking.discord.localization.catalog.PropertySchema

/** Resolves only catalog-referenced paths, including JavaBean getters on dependency types. */
internal class PropertyReader {
    fun read(
        model: BundleModel,
        parameters: Map<String, Map<String, KSType>>,
        paths: Map<String, Set<String>>,
        onError: (IllegalArgumentException) -> Unit = { throw it },
    ): BundleModel {
        val accessors = linkedMapOf<String, Map<String, CodeBlock>>()
        val dependencies = model.dependencies.toMutableSet()
        val messages = model.schema.messages.map { message ->
            val expressions = linkedMapOf<String, CodeBlock>()
            val properties = paths.getValue(message.name).sorted().mapNotNull { path ->
                try {
                    val segments = path.split('.')
                    var type = parameters.getValue(message.name)[segments.first()]
                        ?: error("Unknown root argument '${segments.first()}'")
                    var expression: CodeBlock? = null
                    for (segment in segments.drop(1)) {
                        require(!type.isMarkedNullable) { "Property receivers must be non-null" }
                        type.declaration.containingFile?.let { dependencies += it }
                        val member = member(type, segment)
                        member.declaration.containingFile?.let { dependencies += it }
                        expression = if (expression == null) {
                            CodeBlock.of("(%N as %T)%L", "value", member.receiverType, member.access)
                        } else {
                            CodeBlock.of("(%L as %T)%L", expression, member.receiverType, member.access)
                        }
                        type = member.type
                    }
                    val scalar = when {
                        type.isMarkedNullable || type.arguments.isNotEmpty() || type.declaration is KSTypeParameter ->
                            ArgumentType.Dynamic
                        else -> scalarType(type) ?: ArgumentType.Object
                    }
                    expressions[path] = checkNotNull(expression)
                    PropertySchema(path, scalar)
                } catch (e: IllegalArgumentException) {
                    onError(
                        IllegalArgumentException(
                            "Invalid property path '$path' in '${model.schema.namespace}.${message.key}': ${e.message}",
                            e,
                        ),
                    )
                    null
                } catch (e: IllegalStateException) {
                    onError(
                        IllegalArgumentException(
                            "Invalid property path '$path' in '${model.schema.namespace}.${message.key}': ${e.message}",
                            e,
                        ),
                    )
                    null
                }
            }
            accessors[message.name] = expressions
            message.copy(properties = properties)
        }
        return model.copy(
            schema = model.schema.copy(messages = messages),
            propertyAccessors = accessors,
            dependencies = dependencies,
        )
    }

    private fun member(type: KSType, name: String): Member {
        val declaration = type.declaration as? KSClassDeclaration
        if (declaration == null) {
            val parameter = type.declaration as? KSTypeParameter ?: error("Not an object type: $type")
            val candidates = parameter.bounds.map { it.resolve() }.mapNotNull { bound ->
                runCatching { member(bound, name) }.getOrNull()
            }.distinctBy { it.declaration }.toList()
            require(candidates.size == 1) { "No unambiguous property '$name' in bounds of $type" }
            return candidates.single()
        }
        val property = declaration.getAllProperties().firstOrNull {
            it.simpleName.asString() == name && it.isPublic() && Modifier.JAVA_STATIC !in it.modifiers
        }
        if (property != null) {
            require(property.extensionReceiver == null) { "Extension properties are not supported" }
            require(
                property.getter?.modifiers.orEmpty().none {
                    it in setOf(Modifier.PRIVATE, Modifier.PROTECTED, Modifier.INTERNAL)
                },
            ) { "Getter for '$name' must be public" }
            return Member(property.asMemberOf(type), runtimeTypeName(type), CodeBlock.of(".%N", name), property)
        }
        val getters = declaration.getAllFunctions().filter { function ->
            val beanName = beanProperty(function)
            beanName != null && (name == beanName || (name.startsWith("is") && name == function.simpleName.asString()))
        }.toList()
        require(getters.size == 1) { "No unambiguous public property or JavaBean getter '$name' on $type" }
        val getter = getters.single()
        return Member(
            checkNotNull(getter.asMemberOf(type).returnType),
            runtimeTypeName(type),
            CodeBlock.of(".%N()", getter.simpleName.asString()),
            getter,
        )
    }

    private fun beanProperty(function: KSFunctionDeclaration): String? {
        if (function.origin !in setOf(Origin.JAVA, Origin.JAVA_LIB) ||
            function.parentDeclaration?.qualifiedName?.asString() in setOf("java.lang.Object", "kotlin.Any")
        ) {
            return null
        }
        if (!function.isPublic() || Modifier.JAVA_STATIC in function.modifiers ||
            function.parameters.isNotEmpty() || function.typeParameters.isNotEmpty()
        ) {
            return null
        }
        val method = function.simpleName.asString()
        val suffix = when {
            method.startsWith("get") -> method.removePrefix("get")
            method.startsWith("is") && function.returnType?.resolve()?.let(::scalarType) == ArgumentType.Boolean ->
                method.removePrefix("is")
            else -> return null
        }
        return if (suffix.length > 1 && suffix[0].isUpperCase() && suffix[1].isUpperCase()) {
            suffix
        } else {
            suffix.replaceFirstChar {
                it.lowercaseChar()
            }
        }
    }

    private fun runtimeTypeName(type: KSType): TypeName {
        val declaration = type.declaration
        if (declaration is KSTypeParameter) {
            val bound = declaration.bounds.map { it.resolve() }
                .firstOrNull { it.declaration.qualifiedName?.asString() != "kotlin.Any" }
            return bound?.let(::runtimeTypeName) ?: ClassName("kotlin", "Any").copy(nullable = true)
        }
        val classDeclaration = declaration as? KSClassDeclaration ?: error("Not an object type: $type")
        val className = classDeclaration.toClassName()
        val projected = if (type.arguments.isEmpty()) {
            className
        } else {
            className.parameterizedBy(
                type.arguments.map {
                    WildcardTypeName.producerOf(ClassName("kotlin", "Any").copy(nullable = true))
                },
            )
        }
        return projected.copy(nullable = type.isMarkedNullable)
    }

    private data class Member(val type: KSType, val receiverType: TypeName, val access: CodeBlock, val declaration: KSDeclaration)
}

internal fun scalarType(type: KSType): ArgumentType? = when (type.declaration.qualifiedName?.asString()) {
    "kotlin.Any", "java.lang.Object" -> ArgumentType.Dynamic
    "kotlin.String", "java.lang.String" -> ArgumentType.String
    "kotlin.Boolean", "java.lang.Boolean" -> ArgumentType.Boolean
    "kotlin.Byte", "java.lang.Byte" -> ArgumentType.Byte
    "kotlin.Short", "java.lang.Short" -> ArgumentType.Short
    "kotlin.Int", "java.lang.Integer" -> ArgumentType.Int
    "kotlin.Long", "java.lang.Long" -> ArgumentType.Long
    "kotlin.Float", "java.lang.Float" -> ArgumentType.Float
    "kotlin.Double", "java.lang.Double" -> ArgumentType.Double
    "java.util.Date" -> ArgumentType.Date
    "java.time.Instant" -> ArgumentType.Instant
    else -> if ((type.declaration as? KSClassDeclaration)?.classKind == ClassKind.ENUM_CLASS) ArgumentType.Enum else null
}
