package de.mineking.discord.localization.processor

import com.google.devtools.ksp.isAbstract
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSFile
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeParameter
import com.google.devtools.ksp.symbol.Modifier
import com.squareup.kotlinpoet.TypeName
import com.squareup.kotlinpoet.ksp.TypeParameterResolver
import com.squareup.kotlinpoet.ksp.toClassName
import com.squareup.kotlinpoet.ksp.toTypeName
import com.squareup.kotlinpoet.ksp.toTypeParameterResolver
import de.mineking.discord.localization.LocalizationBundle
import de.mineking.discord.localization.LocalizationException
import de.mineking.discord.localization.catalog.ArgumentSchema
import de.mineking.discord.localization.catalog.ArgumentType
import de.mineking.discord.localization.catalog.BundleSchema
import de.mineking.discord.localization.catalog.MessageSchema
import de.mineking.discord.localization.catalog.TranslationCatalog
import de.mineking.discord.localization.validation.CatalogValidator

internal class BundleReader(private val basePackage: String) {
    fun read(
        declaration: KSClassDeclaration,
        catalog: TranslationCatalog,
        onCatalogError: (LocalizationException) -> Unit,
    ): BundleModel {
        require(declaration.classKind == ClassKind.INTERFACE) { "@LocalizationBundle requires an interface" }
        require(Modifier.PRIVATE !in declaration.modifiers && Modifier.PROTECTED !in declaration.modifiers) {
            "Bundles cannot be private or protected"
        }
        require(declaration.typeParameters.isEmpty()) { "Localization bundles cannot have type parameters" }
        val namespace = namespace(declaration)
        val dependencies = linkedSetOf(checkNotNull(declaration.containingFile))
        val ownerType = declaration.asType(emptyList())
        val typeResolver = declaration.typeParameters.toTypeParameterResolver()
        val argumentTypes = linkedMapOf<String, TypeName>()
        val sharedTypes = linkedMapOf<String, KSType>()
        val arguments = readProperties(declaration, ownerType, typeResolver, "bundle", sharedTypes, argumentTypes, dependencies)
        val messages = mutableListOf<MessageSchema>()
        val functionTypes = linkedMapOf<String, FunctionTypes>()
        val parameters = linkedMapOf<String, Map<String, KSType>>()
        val rootMembers = readMembers(
            declaration,
            ownerType,
            typeResolver,
            emptyList(),
            sharedTypes,
            messages,
            functionTypes,
            parameters,
            dependencies,
            mutableSetOf(declaration.qualifiedName?.asString().orEmpty()),
        )
        require(rootMembers.isNotEmpty()) { "A localization bundle must declare at least one message or group" }
        val schema = BundleSchema(namespace, arguments, messages)
        val packageName = declaration.packageName.asString()
        val qualified = checkNotNull(declaration.qualifiedName).asString()
        val local = qualified.removePrefix(if (packageName.isEmpty()) "" else "$packageName.")
        val model = BundleModel(
            packageName,
            declaration.toClassName(),
            local.replace('.', '_') + "_Localization",
            Modifier.INTERNAL in declaration.modifiers,
            checkNotNull(declaration.containingFile),
            schema,
            argumentTypes,
            functionTypes,
            rootMembers,
            dependencies = dependencies,
        )
        // Keep paths from parseable messages. The subsequent catalog.validate reports syntax errors
        // together with missing translations and semantic errors, before any code is generated.
        val paths = CatalogValidator.propertyPaths(catalog, schema, onCatalogError)
        val withProperties = PropertyReader().read(model, parameters, paths) { error ->
            onCatalogError(LocalizationException(error.message.orEmpty(), error))
        }
        return withProperties
    }

    @Suppress("LongParameterList")
    private fun readMembers(
        declaration: KSClassDeclaration,
        ownerType: KSType,
        parentTypeResolver: TypeParameterResolver,
        prefix: List<String>,
        inherited: Map<String, KSType>,
        messages: MutableList<MessageSchema>,
        functionTypes: MutableMap<String, FunctionTypes>,
        messageParameters: MutableMap<String, Map<String, KSType>>,
        dependencies: MutableSet<KSFile>,
        ancestors: MutableSet<String>,
    ): List<GroupMember> {
        val functions = declaration.getAllFunctions()
            .filterNot(::isAnyMethod)
            .sortedBy { it.simpleName.asString() }
            .toList()
        functions.forEach { (it.parentDeclaration as? KSClassDeclaration)?.containingFile?.let(dependencies::add) }
        val members = functions.mapNotNull { function ->
            readFunction(
                function,
                declaration,
                ownerType,
                parentTypeResolver,
                prefix,
                inherited,
                messages,
                functionTypes,
                messageParameters,
                dependencies,
                ancestors,
            )
        }
        require(members.isNotEmpty()) {
            "Localization interface '${declaration.qualifiedName?.asString()}' has no messages or groups"
        }
        return members
    }

    @Suppress("LongParameterList")
    private fun readFunction(
        function: KSFunctionDeclaration,
        declaration: KSClassDeclaration,
        ownerType: KSType,
        parentTypeResolver: TypeParameterResolver,
        prefix: List<String>,
        inherited: Map<String, KSType>,
        messages: MutableList<MessageSchema>,
        functionTypes: MutableMap<String, FunctionTypes>,
        messageParameters: MutableMap<String, Map<String, KSType>>,
        dependencies: MutableSet<KSFile>,
        ancestors: Set<String>,
    ): GroupMember? {
        val name = function.simpleName.asString()
        val operation = function.hasAnnotation("LocalizationOperation")
        if (!function.isAbstract) {
            require(operation) { "Default function '$name' must be annotated with @LocalizationOperation" }
            return null
        }
        require(!operation) { "@LocalizationOperation function '$name' must have a default implementation" }
        require(Modifier.SUSPEND !in function.modifiers && function.extensionReceiver == null) {
            "Localization function '$name' cannot be suspend or an extension"
        }
        val memberFunction = function.asMemberOf(ownerType)
        val functionResolver = memberFunction.typeParameters.toTypeParameterResolver(parentTypeResolver, name)
        val args = readParameters(function, memberFunction.parameterTypes, functionResolver)
        val returnType = checkNotNull(memberFunction.returnType)
        val target = returnType.declaration as? KSClassDeclaration
        return if (target != null && target.hasAnnotation("LocalizationMessageGroup")) {
            readGroupFactory(
                function,
                target,
                returnType,
                functionResolver,
                args,
                prefix,
                inherited,
                messages,
                functionTypes,
                messageParameters,
                dependencies,
                ancestors,
            )
        } else {
            readMessage(
                function,
                declaration,
                ownerType,
                returnType,
                functionResolver,
                args,
                prefix,
                inherited,
                messages,
                functionTypes,
                messageParameters,
            )
        }
    }

    @Suppress("LongParameterList")
    private fun readGroupFactory(
        function: KSFunctionDeclaration,
        target: KSClassDeclaration,
        returnType: KSType,
        functionResolver: TypeParameterResolver,
        args: List<FunctionParameter>,
        prefix: List<String>,
        inherited: Map<String, KSType>,
        messages: MutableList<MessageSchema>,
        functionTypes: MutableMap<String, FunctionTypes>,
        messageParameters: MutableMap<String, Map<String, KSType>>,
        dependencies: MutableSet<KSFile>,
        ancestors: Set<String>,
    ): GroupFactory {
        val name = function.simpleName.asString()
        require(!returnType.isMarkedNullable) {
            "Message group factory '$name' must return a non-null group interface"
        }
        require(target.classKind == ClassKind.INTERFACE) { "@LocalizationMessageGroup requires an interface" }
        require(returnType.arguments.size == target.typeParameters.size) {
            "Message group factory '$name' must provide all type arguments for ${target.simpleName.asString()}"
        }
        target.containingFile?.let(dependencies::add)
        val groupName = checkNotNull(target.qualifiedName).asString()
        val path = groupPath(function, prefix, ancestors, groupName, name)
        val propertyTypes = linkedMapOf<String, KSType>()
        val propertyTypeNames = linkedMapOf<String, TypeName>()
        readProperties(
            target,
            returnType,
            functionResolver,
            "message group '$name'",
            propertyTypes,
            propertyTypeNames,
            dependencies,
        )
        resolveGroupParameters(name, args, inherited, propertyTypes, path)
        val childMembers = readMembers(
            target,
            returnType,
            functionResolver,
            path,
            propertyTypes,
            messages,
            functionTypes,
            messageParameters,
            dependencies,
            (ancestors + groupName).toMutableSet(),
        )
        val groupType = returnType.toTypeName(functionResolver)
        val properties = propertyTypes.keys.map { property ->
            GroupProperty(property, propertyTypeNames.getValue(property))
        }
        return GroupFactory(
            name,
            args.map { it.name },
            args.map { it.typeName },
            functionResolver.parametersMap.values.toList(),
            groupType,
            MessageGroupModel(groupType, properties, childMembers),
        )
    }

    private fun groupPath(
        function: KSFunctionDeclaration,
        prefix: List<String>,
        ancestors: Set<String>,
        groupName: String,
        functionName: String,
    ): List<String> {
        require(groupName !in ancestors) {
            "Recursive message group path '${(prefix + functionName).joinToString(".")}'"
        }
        val key = function.annotationValue("LocalizationKey") ?: functionName
        require(KeyPattern.matches(key)) { "Invalid localization key '$key'" }
        return prefix + key.split('.')
    }

    @Suppress("LongParameterList")
    private fun readMessage(
        function: KSFunctionDeclaration,
        declaration: KSClassDeclaration,
        ownerType: KSType,
        returnType: KSType,
        functionResolver: TypeParameterResolver,
        args: List<FunctionParameter>,
        prefix: List<String>,
        inherited: Map<String, KSType>,
        messages: MutableList<MessageSchema>,
        functionTypes: MutableMap<String, FunctionTypes>,
        messageParameters: MutableMap<String, Map<String, KSType>>,
    ): GroupMessage {
        val name = function.simpleName.asString()
        require(typeName(returnType) == "kotlin.String" && !returnType.isMarkedNullable) {
            "Localization function '$name' must return String or an annotated message group"
        }
        val fullName = (prefix + name).joinToString(".")
        val key = function.annotationValue("LocalizationKey") ?: name
        require(KeyPattern.matches(key)) { "Invalid localization key '$key'" }
        val path = (prefix + key.split('.')).joinToString(".")
        val messageArgs = args.map {
            ArgumentSchema(it.name, argumentType(it.type, it.name), allowUnused = it.typeName.toString() == "kotlin.Unit")
        }
        val contextArgs = if (declaration.hasAnnotation("LocalizationMessageGroup")) {
            declaration.getAllProperties().filter { it.isAbstract() }.map { property ->
                val type = property.asMemberOf(ownerType)
                ArgumentSchema(property.simpleName.asString(), argumentType(type, property.simpleName.asString()))
            }.toList()
        } else {
            emptyList()
        }
        val combined = inherited + args.associate { it.name to it.type }
        require(combined.size == inherited.size + args.size) {
            "Localization function '$name' has a parameter that shadows a containing parameter"
        }
        val messageName = "message:$fullName"
        messages += MessageSchema(messageName, path, messageArgs, contextArguments = contextArgs)
        functionTypes[messageName] = FunctionTypes(
            functionResolver.parametersMap.values.toList(),
            args.map { it.typeName },
        )
        messageParameters[messageName] = combined
        return GroupMessage(name, messageName)
    }

    private fun readProperties(
        declaration: KSClassDeclaration,
        ownerType: KSType,
        typeResolver: TypeParameterResolver,
        owner: String,
        types: MutableMap<String, KSType>,
        typeNames: MutableMap<String, TypeName>,
        dependencies: MutableSet<KSFile>,
    ): List<ArgumentSchema> = declaration.getAllProperties().sortedBy { it.simpleName.asString() }.map { property ->
        (property.parentDeclaration as? KSClassDeclaration)?.containingFile?.let(dependencies::add)
        val name = property.simpleName.asString()
        require(property.extensionReceiver == null) { "Property '$name' in $owner cannot be an extension" }
        require(!property.isMutable) { "Property '$name' in $owner must be a read-only val" }
        require(property.isAbstract()) { "Property '$name' in $owner must be abstract" }
        val type = property.asMemberOf(ownerType)
        argumentType(type, name)
        types[name] = type
        typeNames[name] = type.toTypeName(typeResolver)
        ArgumentSchema(name, argumentType(type, name))
    }.toList()

    private fun readParameters(
        function: KSFunctionDeclaration,
        parameterTypes: List<KSType?>,
        typeResolver: TypeParameterResolver,
    ): List<FunctionParameter> = function.parameters.mapIndexed { index, parameter ->
        require(!parameter.isVararg) { "Localization function '${function.simpleName.asString()}' cannot have vararg parameters" }
        require(!parameter.hasDefault) { "Localization function '${function.simpleName.asString()}' parameters cannot have defaults" }
        val name = checkNotNull(parameter.name).asString()
        val type = checkNotNull(parameterTypes[index])
        argumentType(type, name)
        FunctionParameter(name, type, type.toTypeName(typeResolver))
    }

    private fun resolveGroupParameters(
        function: String,
        arguments: List<FunctionParameter>,
        inherited: Map<String, KSType>,
        properties: Map<String, KSType>,
        path: List<String>,
    ) {
        val args = arguments.associateBy { it.name }
        for ((name, targetType) in properties) {
            val argument = args[name]?.type
            val parent = inherited[name]
            require(argument != null || parent != null || targetType.toTypeName().toString() == "kotlin.Unit") {
                "Message group '${path.joinToString(".")}' requires parameter '$name', not supplied by factory '$function' or its immediate containing scope"
            }
            require(argument == null || targetType.isAssignableFrom(argument)) {
                "Factory parameter '$name' in '$function' does not match message group parameter '$name'"
            }
            require(parent == null || targetType.isAssignableFrom(parent)) {
                "Containing parameter '$name' does not match message group parameter '$name' in '${path.joinToString(".")}'"
            }
        }
        val unused = arguments
            .filter { it.type.declaration.qualifiedName?.asString() != "kotlin.Unit" && it.typeName.toString() != "kotlin.Unit" }
            .map { it.name }
            .filter { it !in properties }
        require(unused.isEmpty()) { "Unused parameters in group factory '$function': ${unused.joinToString()}" }
    }

    private fun isAnyMethod(function: KSFunctionDeclaration): Boolean =
        function.simpleName.asString() in setOf("equals", "hashCode", "toString") &&
            function.parentDeclaration?.qualifiedName?.asString() == "kotlin.Any"

    private fun typeName(type: KSType): String = checkNotNull(type.declaration.qualifiedName).asString()

    private fun argumentType(type: KSType, name: String): ArgumentType {
        ArgumentPattern.matches(name).also { require(it) { "Argument '$name' must be a named MF1 identifier" } }
        if (type.isMarkedNullable || type.arguments.isNotEmpty() || type.declaration is KSTypeParameter) {
            return ArgumentType.Dynamic
        }
        return scalarType(type) ?: ArgumentType.Object
    }

    private fun namespace(declaration: KSClassDeclaration): String {
        require(basePackage.isEmpty() || KeyPattern.matches(basePackage)) { "Invalid localization basePackage '$basePackage'" }
        val packageName = declaration.packageName.asString()
        val inferredPackage = when {
            basePackage.isEmpty() -> packageName
            packageName == basePackage -> ""
            packageName.startsWith("$basePackage.") -> packageName.removePrefix("$basePackage.")
            else -> packageName
        }
        val name = declaration.annotationValue("LocalizationBundle", "name")
            ?.takeUnless { it == LocalizationBundle.Inferred }
            ?: declaration.simpleName.asString().replaceFirstChar { it.lowercaseChar() }
        val packageOverride = declaration.annotationValue("LocalizationBundle", "package")
            ?.takeUnless { it == LocalizationBundle.Inferred }
        val targetPackage = resolvePackage(inferredPackage, packageOverride)
        require(BundleNamePattern.matches(name)) { "Invalid bundle name '$name'; use package for directory segments" }
        require(targetPackage.isEmpty() || KeyPattern.matches(targetPackage)) { "Invalid bundle package '$targetPackage'" }
        return listOf(targetPackage, name).filter { it.isNotEmpty() }.joinToString(".")
    }

    private fun resolvePackage(inferredPackage: String, override: String?): String {
        if (override == null || !override.startsWith(".")) return override ?: inferredPackage
        val suffix = override.removePrefix(".")
        require(KeyPattern.matches(suffix)) { "Invalid localization bundle package '$override'" }
        return listOf(inferredPackage, suffix).filter { it.isNotEmpty() }.joinToString(".")
    }

    private fun KSAnnotated.hasAnnotation(name: String): Boolean = annotations.any {
        it.annotationType.resolve().declaration.qualifiedName?.asString() == "de.mineking.discord.localization.$name"
    }

    private fun KSAnnotated.annotationValue(name: String, argument: String = "value"): String? = annotations.firstOrNull {
        it.annotationType.resolve().declaration.qualifiedName?.asString() == "de.mineking.discord.localization.$name"
    }?.arguments?.firstOrNull { it.name?.asString() == argument }?.value as? String

    private data class FunctionParameter(val name: String, val type: KSType, val typeName: TypeName)

    companion object {
        private val BundleNamePattern = Regex("[A-Za-z_][A-Za-z0-9_-]*")
        private val KeyPattern = Regex("[A-Za-z_][A-Za-z0-9_-]*(\\.[A-Za-z_][A-Za-z0-9_-]*)*")
        private val ArgumentPattern = Regex("[A-Za-z_][A-Za-z0-9_]*")
    }
}
