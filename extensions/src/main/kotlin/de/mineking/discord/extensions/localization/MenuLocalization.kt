package de.mineking.discord.extensions.localization

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.localization.runtime.BundleBinding
import de.mineking.discord.menu.MenuEnvironment
import de.mineking.discord.menu.MenuScope
import de.mineking.discord.menu.components.ContextKey
import de.mineking.discord.menu.components.ContextValue
import de.mineking.discord.menu.components.provideContext
import de.mineking.discord.menu.components.providesOrInherit
import de.mineking.discord.menu.execution
import net.dv8tion.jda.api.interactions.DiscordLocale

private val LocaleComponentContextKey = ContextKey(DiscordLocale.UNKNOWN)

context(context: DiscordToolKitContext<*>)
inline fun <reified B : Any> MenuEnvironment.translation(
    locale: DiscordLocale = this.locale,
    noinline configure: BundleBinding<B>.() -> Unit = {},
): B = context.translationManager.bind<B>(locale, configure)

context(context: DiscordToolKitContext<*>)
val MenuEnvironment.locale get() = componentContext[LocaleComponentContextKey]
    .takeIf { it != DiscordLocale.UNKNOWN }
    ?: context.translationManager.defaultLocale

fun MenuScope.localizeForUser() {
    setLocale(interaction?.userLocale ?: DiscordLocale.UNKNOWN)
}

fun MenuScope.localizeForGuild() {
    setLocale(interaction?.guildLocale ?: DiscordLocale.UNKNOWN)
}

fun MenuScope.localize() {
    setLocale(interaction?.effectiveLocale ?: DiscordLocale.UNKNOWN)
}

@OptIn(InternalDiscordToolKitApi::class)
fun MenuScope.setLocale(locale: DiscordLocale) {
    val scope = execution()
    scope.componentContext = scope.componentContext.with(LocaleComponentContextKey, ContextValue.Value(locale))
}

suspend fun <S : MenuScope> S.withLocale(locale: DiscordLocale?, content: suspend S.() -> Unit) {
    provideContext(LocaleComponentContextKey providesOrInherit locale) {
        content()
    }
}
