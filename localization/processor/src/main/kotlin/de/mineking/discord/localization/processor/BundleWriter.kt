@file:OptIn(LocalizationInternalApi::class)

package de.mineking.discord.localization.processor

import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.squareup.kotlinpoet.AnnotationSpec
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.KModifier
import com.squareup.kotlinpoet.LambdaTypeName
import com.squareup.kotlinpoet.MemberName
import com.squareup.kotlinpoet.ParameterizedTypeName.Companion.parameterizedBy
import com.squareup.kotlinpoet.PropertySpec
import com.squareup.kotlinpoet.STRING
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.asClassName
import com.squareup.kotlinpoet.ksp.writeTo
import de.mineking.discord.localization.LocalizationInternalApi
import de.mineking.discord.localization.catalog.BundleSchema
import de.mineking.discord.localization.runtime.BoundBundle
import de.mineking.discord.localization.runtime.BundleBinding
import de.mineking.discord.localization.runtime.BundleDefinition

internal class BundleWriter(private val generator: CodeGenerator) {
    fun write(model: BundleModel) {
        val symbols = buildList {
            model.schema.arguments.mapTo(this) { it.name }
            model.schema.messages.flatMapTo(this) { message ->
                buildList {
                    message.arguments.mapTo(this) { it.name }
                    message.contextArguments.mapTo(this) { it.name }
                    add(message.name)
                }
            }
        }
        val context = uniqueName("localizationContext", symbols)
        val mapAlias = uniqueName("localizationMapOf", symbols + context)
        val definition = TypeSpec.classBuilder(model.generatedName)
            .addSuperinterface(BundleDefinition::class.asClassName().parameterizedBy(model.typeName))
            .addProperty(
                PropertySpec.builder("bundleType", Class::class.asClassName().parameterizedBy(model.typeName))
                    .addModifiers(KModifier.OVERRIDE)
                    .initializer("%T::class.java", model.typeName)
                    .build(),
            )
            .addProperty(
                PropertySpec.builder("schema", BundleSchema::class)
                    .addModifiers(KModifier.OVERRIDE)
                    .initializer(model.schema.code(model.propertyAccessors))
                    .build(),
            )
            .addFunction(implementation(model, context, mapAlias))
        if (model.internal) definition.addModifiers(KModifier.INTERNAL)
        val file = FileSpec.builder(model.packageName, model.generatedName)
            .indent("    ")
            .addAliasedImport(mapOfFunction, mapAlias)
            .addAnnotation(
                AnnotationSpec.builder(ClassName("kotlin", "OptIn"))
                    .useSiteTarget(AnnotationSpec.UseSiteTarget.FILE)
                    .addMember("%T::class", ClassName("de.mineking.discord.localization", "LocalizationInternalApi"))
                    .build(),
            )
            .addType(definition.build())

        for ((name) in model.schema.arguments) {
            val binding = FunSpec.builder(name)
                .receiver(BundleBinding::class.asClassName().parameterizedBy(model.typeName))
                .addParameter("provider", LambdaTypeName.get(returnType = model.argumentTypes.getValue(name)))
                .addStatement("provide(%S, %N)", name, "provider")
            if (model.internal) binding.addModifiers(KModifier.INTERNAL)
            file.addFunction(binding.build())
        }
        file.build().writeTo(generator, aggregating = true, originatingKSFiles = model.dependencies)
    }

    private fun implementation(model: BundleModel, context: String, mapAlias: String): FunSpec {
        val implementation = TypeSpec.anonymousClassBuilder().addSuperinterface(model.typeName)
        for ((name) in model.schema.arguments) {
            val type = model.argumentTypes.getValue(name)
            implementation.addProperty(
                PropertySpec.builder(name, type)
                    .addModifiers(KModifier.OVERRIDE)
                    .getter(FunSpec.getterBuilder().addStatement("return %N.argument(%S) as %T", context, name, type).build())
                    .build(),
            )
        }
        addMembers(implementation, model.members, model, context, mapAlias, emptyList())
        return FunSpec.builder("create")
            .addModifiers(KModifier.OVERRIDE)
            .addParameter("context", BoundBundle::class)
            .returns(model.typeName)
            .addStatement("val %N = %N", context, "context")
            .addStatement("return %L", implementation.build())
            .build()
    }

    private fun addMembers(
        type: TypeSpec.Builder,
        members: List<GroupMember>,
        model: BundleModel,
        context: String,
        mapAlias: String,
        activeProperties: List<GroupProperty>,
    ) {
        for (member in members) {
            when (member) {
                is GroupMessage -> type.addFunction(message(member, model, context, mapAlias, activeProperties))
                is GroupFactory -> type.addFunction(factory(member, model, context, mapAlias, activeProperties))
            }
        }
    }

    private fun factory(
        factory: GroupFactory,
        model: BundleModel,
        context: String,
        mapAlias: String,
        activeProperties: List<GroupProperty>,
    ): FunSpec {
        val occupied = factory.parameterNames + factory.group.properties.map { it.name }
        val providers = uniqueName("localizationGroupParameters", occupied)
        val function = FunSpec.builder(factory.functionName)
            .addModifiers(KModifier.OVERRIDE)
            .addTypeVariables(factory.typeVariables)
            .returns(factory.returnType)
        factory.parameterNames.zip(factory.parameterTypes).forEach { (name, type) -> function.addParameter(name, type) }
        val pairs = factory.group.properties.map { property ->
            val argIndex = factory.parameterNames.indexOf(property.name)
            val source = when {
                argIndex >= 0 -> CodeBlock.of("{ %N }", property.name)
                activeProperties.any { it.name == property.name } -> CodeBlock.of("{ this.%N }", property.name)
                model.schema.arguments.any { it.name == property.name } ->
                    CodeBlock.of("{ %N.argument(%S) as %T }", context, property.name, property.type)
                property.type.toString() == "kotlin.Unit" -> CodeBlock.of("{ kotlin.Unit }")
                else -> CodeBlock.of("{ %N.argument(%S) as %T }", context, property.name, property.type)
            }
            CodeBlock.of("%S to %L", property.name, source)
        }
        val entries = pairs.joinToString(", ") { it.toString() }
        function.addStatement("val %N = %N<String, () -> Any?>(%L)", providers, mapAlias, CodeBlock.of("%L", entries))
        function.addStatement(
            "return %L",
            groupImplementation(factory.group, model, context, mapAlias, providers),
        )
        return function.build()
    }

    private fun groupImplementation(
        group: MessageGroupModel,
        model: BundleModel,
        context: String,
        mapAlias: String,
        providers: String,
    ): CodeBlock {
        val implementation = TypeSpec.anonymousClassBuilder().addSuperinterface(group.typeName)
        for (property in group.properties) {
            implementation.addProperty(
                PropertySpec.builder(property.name, property.type)
                    .addModifiers(KModifier.OVERRIDE)
                    .getter(
                        FunSpec.getterBuilder()
                            .addAnnotation(
                                AnnotationSpec.builder(ClassName("kotlin", "Suppress"))
                                    .addMember("%S", "UNCHECKED_CAST")
                                    .build(),
                            )
                            .addStatement("return %N.getValue(%S).invoke() as %T", providers, property.name, property.type)
                            .build(),
                    )
                    .build(),
            )
        }
        addMembers(implementation, group.members, model, context, mapAlias, group.properties)
        return CodeBlock.of("%L", implementation.build())
    }

    private fun message(
        member: GroupMessage,
        model: BundleModel,
        context: String,
        mapAlias: String,
        activeProperties: List<GroupProperty>,
    ): FunSpec {
        val schema = model.schema.messages.single { it.name == member.schemaName }
        val signature = model.functionTypes.getValue(member.schemaName)
        val function = FunSpec.builder(member.functionName)
            .addModifiers(KModifier.OVERRIDE)
            .addTypeVariables(signature.typeVariables)
            .returns(STRING)
        val values = CodeBlock.builder().add("%N(", mapAlias)
        for ((index, argument) in schema.arguments.withIndex()) {
            function.addParameter(argument.name, signature.parameterTypes[index])
            if (index > 0) values.add(", ")
            values.add("%S to %N", argument.name, argument.name)
        }
        val groupValues = CodeBlock.builder().add("%N(", mapAlias)
        activeProperties.forEachIndexed { index, property ->
            if (index > 0) groupValues.add(", ")
            groupValues.add("%S to this.%N", property.name, property.name)
        }
        return function.addStatement(
            "return %N.format(%S, %L, %L)",
            context,
            member.schemaName,
            values.add(")").build(),
            groupValues.add(")").build(),
        ).build()
    }

    fun writeService(models: Collection<BundleModel>) {
        if (models.isEmpty()) return
        generator.createNewFileByPath(
            Dependencies(false),
            "META-INF/services/de.mineking.discord.localization.runtime.BundleDefinition",
            "",
        ).writer().use { writer ->
            models.sortedBy { it.typeName.canonicalName }.forEach { model ->
                writer.appendLine(if (model.packageName.isEmpty()) model.generatedName else "${model.packageName}.${model.generatedName}")
            }
        }
    }

    private fun uniqueName(base: String, names: Collection<String>): String =
        generateSequence(base) { "${it}_" }.first { it !in names }
}

private val mapOfFunction = MemberName("kotlin.collections", "mapOf")
