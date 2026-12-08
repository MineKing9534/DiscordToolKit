package de.mineking.discord.extensions

import de.mineking.discord.command.CommandManagerBuilder
import de.mineking.discord.command.runtime.CommandErrorHandler
import de.mineking.discord.command.runtime.CommandListener
import de.mineking.discord.command.runtime.CommandManager
import de.mineking.discord.emoji.EmojiManager
import de.mineking.discord.emoji.EmojiManagerImpl
import de.mineking.discord.emoji.ResolvedEmojis
import de.mineking.discord.extensions.components.DisableComponentsPendingRender
import de.mineking.discord.localization.runtime.TranslationManager
import de.mineking.discord.menu.PendingRenderPolicy
import de.mineking.discord.menu.runtime.MenuErrorHandler
import de.mineking.discord.menu.runtime.MenuListener
import de.mineking.discord.menu.runtime.MenuRuntime
import kotlinx.coroutines.CoroutineScope
import net.dv8tion.jda.api.JDA

/** Returns the configuration result after toolkit initialization succeeds. */
suspend fun <R> installDiscordToolKit(
    jda: JDA,
    coroutineScope: CoroutineScope,
    config: DiscordToolKitBuilder<Unit>.() -> R,
): R = installDiscordToolKit(jda, Unit, coroutineScope, config)

/** Returns the configuration result after toolkit initialization succeeds. */
suspend fun <T, R> installDiscordToolKit(
    jda: JDA,
    main: T,
    coroutineScope: CoroutineScope,
    config: DiscordToolKitBuilder<T>.() -> R,
): R {
    val builder = DiscordToolKitBuilder(main, jda, coroutineScope)
    val result = builder.config()
    builder.build()
    return result
}

class DiscordToolKitBuilder<T>(
    private val main: T,
    private val jda: JDA,
    private val coroutineScope: CoroutineScope,
) {
    private var emojiManager: EmojiManagerImpl? = null
    private var resolvedEmojis: ResolvedEmojis? = null

    private var translationManager: TranslationManager? = null
    private var menuRuntime: MenuRuntime? = null
    private var commandBuilder: CommandManagerBuilder? = null
    private var commandManager: CommandManager? = null

    val context = object : DiscordToolKitContext<T> {
        override val main = this@DiscordToolKitBuilder.main
        override val emojis get() = checkNotNull(this@DiscordToolKitBuilder.resolvedEmojis) { "Emojis required but not yet available" }

        override val translationManager get() = checkNotNull(this@DiscordToolKitBuilder.translationManager) { "TranslationManager required but not configured" }
        override val menuRuntime get() = checkNotNull(this@DiscordToolKitBuilder.menuRuntime) { "MenuRuntime required but not configured" }
        override val commandManager get() = checkNotNull(this@DiscordToolKitBuilder.commandManager) { "CommandManager required but not yet initialized" }
    }

    fun translation(translationManager: TranslationManager) {
        check(this.translationManager == null) { "TranslationManager already defined" }
        this.translationManager = translationManager
    }

    fun emojis(builder: EmojiManager.() -> Unit) {
        val manager = emojiManager ?: EmojiManagerImpl(jda).also { emojiManager = it }
        manager.builder()
    }

    fun <R> menus(
        errorHandler: MenuErrorHandler? = null,
        pendingRenderPolicy: PendingRenderPolicy? = DisableComponentsPendingRender,
        builder: context(DiscordToolKitContext<T>) MenuRuntime.() -> R,
    ): R {
        if (menuRuntime != null) require(errorHandler == null) { "Cannot configure errorHandler for an existing MenuRuntime" }
        val runtime = menuRuntime ?: MenuRuntime(
            errorHandler ?: MenuErrorHandler.Default,
            pendingRenderPolicy,
        ).also { menuRuntime = it }
        if (menuRuntime === runtime) runtime.pendingRenderPolicy = pendingRenderPolicy

        return with(context) { runtime.builder() }
    }

    /** Adds to the shared command builder; the manager and listener are created during initialization. */
    fun <R> commands(
        errorHandler: CommandErrorHandler? = null,
        builder: context(DiscordToolKitContext<T>) CommandManagerBuilder.() -> R,
    ): R {
        if (commandBuilder != null) require(errorHandler == null) { "Cannot configure errorHandler for an existing CommandManagerBuilder" }
        val commands = commandBuilder ?: CommandManagerBuilder(jda, errorHandler ?: CommandErrorHandler.Default).also { commandBuilder = it }

        return with(context) { commands.builder() }
    }

    internal suspend fun build() {
        commandManager = commandBuilder?.build()
        resolvedEmojis = emojiManager?.initialize()

        menuRuntime?.let {
            jda.addEventListener(MenuListener(it, coroutineScope))
        }

        commandManager?.let {
            jda.addEventListener(CommandListener(it, coroutineScope))
        }
    }
}

interface DiscordToolKitContext<T> {
    val main: T
    val emojis: ResolvedEmojis

    val translationManager: TranslationManager
    val menuRuntime: MenuRuntime
    val commandManager: CommandManager
}
