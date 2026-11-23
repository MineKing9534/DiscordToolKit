package de.mineking.discord.command.option

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.CommandDsl
import de.mineking.discord.command.internal.declaration.DeclarationLifetime
import de.mineking.discord.command.runtime.AutocompleteScope

@CommandDsl
open class ChoiceOptionBuilder<T> internal constructor(internal val lifetime: DeclarationLifetime) {
    internal val choices = mutableListOf<CommandChoice<T>>()
    internal var completion: (suspend AutocompleteScope.() -> List<CommandChoice<T>>)? = null

    fun choice(value: T, label: String) = choice(value, LocalizedString(label))

    fun choice(value: T, label: LocalizedString) {
        lifetime.checkOpen()
        choices += CommandChoice(value, label)
    }

    fun autocomplete(handler: suspend AutocompleteScope.() -> List<CommandChoice<T>>) {
        lifetime.checkOpen()
        check(completion == null) { "Autocomplete has already been declared" }
        completion = handler
    }
}

@CommandDsl
class StringOptionBuilder internal constructor(lifetime: DeclarationLifetime) : ChoiceOptionBuilder<String>(lifetime) {
    var minLength: Int? = null
        set(value) {
            lifetime.checkOpen()
            field = value
        }

    var maxLength: Int? = null
        set(value) {
            lifetime.checkOpen()
            field = value
        }
}

@CommandDsl
class IntegerOptionBuilder internal constructor(lifetime: DeclarationLifetime) : ChoiceOptionBuilder<Int>(lifetime) {
    var minValue: Int? = null
        set(value) {
            lifetime.checkOpen()
            field = value
        }

    var maxValue: Int? = null
        set(value) {
            lifetime.checkOpen()
            field = value
        }
}

@CommandDsl
class LongOptionBuilder internal constructor(lifetime: DeclarationLifetime) : ChoiceOptionBuilder<Long>(lifetime) {
    var minValue: Long? = null
        set(value) {
            lifetime.checkOpen()
            field = value
        }

    var maxValue: Long? = null
        set(value) {
            lifetime.checkOpen()
            field = value
        }
}

@CommandDsl
class NumberOptionBuilder internal constructor(lifetime: DeclarationLifetime) : ChoiceOptionBuilder<Double>(lifetime) {
    var minValue: Double? = null
        set(value) {
            lifetime.checkOpen()
            field = value
        }

    var maxValue: Double? = null
        set(value) {
            lifetime.checkOpen()
            field = value
        }
}
