@file:OptIn(org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI::class)

package de.mineking.discord.compiler

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageLocation
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrLocalDelegatedProperty
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.impl.IrGetValueImpl
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.IrVariableSymbol
import org.jetbrains.kotlin.ir.types.IrTypeSystemContextImpl
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.ir.util.isSubtypeOf
import org.jetbrains.kotlin.ir.util.render
import org.jetbrains.kotlin.ir.visitors.IrElementTransformerVoid
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.transformChildrenVoid
import org.jetbrains.kotlin.name.FqName

internal class StateRefIrGenerationExtension(private val messages: MessageCollector) : IrGenerationExtension {
    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        val delegates = mutableMapOf<IrSimpleFunctionSymbol, IrVariableSymbol>()

        // Collect before rewriting so references from nested functions/lambdas are independent of traversal order.
        moduleFragment.accept(
            visitor = object : IrVisitorVoid() {
                override fun visitElement(element: IrElement) {
                    element.acceptChildren(this, null)
                }

                override fun visitLocalDelegatedProperty(declaration: IrLocalDelegatedProperty) {
                    declaration.delegate?.let { delegates[declaration.getter.symbol] = it.symbol }
                    super.visitLocalDelegatedProperty(declaration)
                }
            },
            data = null,
        )

        val typeSystem = IrTypeSystemContextImpl(pluginContext.irBuiltIns)
        for (file in moduleFragment.files) {
            file.transformChildrenVoid(object : IrElementTransformerVoid() {
                override fun visitCall(expression: IrCall): IrExpression {
                    val property = expression.symbol.owner.correspondingPropertySymbol?.owner
                    if (property == null || property.fqNameWhenAvailable != refProperty || property.getter?.symbol != expression.symbol) {
                        return super.visitCall(expression)
                    }

                    // Inspect the original receiver, never its evaluated value or a transformed approximation.
                    val receiver = expression.symbol.owner.parameters.single { it.kind == IrParameterKind.ExtensionReceiver }
                    val read = expression.arguments[receiver] as? IrCall
                    val delegate = read?.let { delegates[it.symbol] }
                    if (read == null || delegate == null || read.arguments.isNotEmpty()) {
                        reportError(
                            file,
                            expression,
                            "State .ref requires a direct read of a local delegated property backed by MutableState<T>; " +
                                "ordinary values, expressions, member properties and top-level properties are not supported",
                        )
                        return super.visitCall(expression)
                    }

                    val delegateType = delegate.owner.type
                    // Check the instantiated return type, not just the raw class: MutableState is invariant in T.
                    if (!delegateType.isSubtypeOf(expression.type, typeSystem)) {
                        reportError(
                            file,
                            expression,
                            "State .ref requires the bound delegate type ${delegateType.render()} to be a subtype of " +
                                "${expression.type.render()}; read-only State delegates, widened property types and " +
                                "incompatible delegates are not supported",
                        )
                        return super.visitCall(expression)
                    }

                    // This variable already contains the result of provideDelegate, if present. Keeping its symbol
                    // lets ordinary local-delegation and closure/suspend lowering handle lifetime and capture.
                    return IrGetValueImpl(
                        startOffset = expression.startOffset,
                        endOffset = expression.endOffset,
                        type = delegateType,
                        symbol = delegate,
                    )
                }
            })
        }
    }

    private fun reportError(file: IrFile, expression: IrExpression, message: String) {
        val entry = file.fileEntry
        val line = entry.getLineNumber(expression.startOffset)
        val column = entry.getColumnNumber(expression.startOffset)
        messages.report(
            CompilerMessageSeverity.ERROR,
            message,
            CompilerMessageLocation.create(
                entry.name,
                if (line < 0) -1 else line + 1,
                if (column < 0) -1 else column + 1,
                null,
            ),
        )
    }

    private companion object {
        val refProperty = FqName("de.mineking.discord.menu.state.ref")
    }
}
