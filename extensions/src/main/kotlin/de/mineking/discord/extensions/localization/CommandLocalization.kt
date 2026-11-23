package de.mineking.discord.extensions.localization

import de.mineking.discord.LocalizedValue
import de.mineking.discord.command.CommandRegistrationScope
import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.interaction.InteractionScope
import de.mineking.discord.localization.runtime.BundleBinding
import net.dv8tion.jda.api.interactions.DiscordLocale
import net.dv8tion.jda.api.interactions.Interaction
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract

interface CommandLocalizationScope<B> {
    fun <T> localized(text: B.() -> T): LocalizedValue<T>

    fun bind(locale: DiscordLocale): B

    context(scope: InteractionScope<Interaction>)
    fun bind() = bind(scope.interaction.effectiveLocale)

    context(scope: InteractionScope<Interaction>)
    fun bindForUser() = bind(scope.interaction.userLocale)

    context(scope: InteractionScope<Interaction>)
    fun bindForGuild() = bind(scope.interaction.guildLocale)
}

@OptIn(ExperimentalContracts::class)
context(context: DiscordToolKitContext<*>)
inline fun <reified B : Any> CommandRegistrationScope.localizedWith(
    noinline configure: BundleBinding<B>.() -> Unit = {},
    block: CommandLocalizationScope<B>.() -> Unit,
) {
    contract {
        callsInPlace(block, InvocationKind.EXACTLY_ONCE)
    }

    val scope = object : CommandLocalizationScope<B> {
        override fun <T> localized(text: B.() -> T): LocalizedValue<T> {
            return context.translationManager.localized<B, T>(configure, text)
        }

        override fun bind(locale: DiscordLocale) = context.translationManager.bind<B>(locale, configure)
    }

    scope.block()
}
