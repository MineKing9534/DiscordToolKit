package de.mineking.discord.menu.runtime

import de.mineking.discord.await
import de.mineking.discord.interaction.InteractionReplyScope
import de.mineking.discord.menu.Menu
import de.mineking.discord.menu.MenuEnvironment
import de.mineking.discord.menu.components.ComponentContext
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel
import net.dv8tion.jda.api.interactions.Interaction
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback
import net.dv8tion.jda.api.utils.messages.MessageCreateBuilder
import net.dv8tion.jda.api.utils.messages.MessageCreateData
import net.dv8tion.jda.api.utils.messages.MessageEditData

enum class MenuErrorStage { HandlePass, Action, RenderPass, ModalRender, ModalSubmit, Encode, Transport }

private val errorLogger = KotlinLogging.logger {}

fun interface MenuErrorHandler {
    suspend fun MenuErrorContext.handle()

    object Default : MenuErrorHandler {
        override suspend fun MenuErrorContext.handle() {
            logger.warn(exception) { "Menu execution failed ($menuId, $stage)" }

            val message = when (exception) {
                is MenuValidationException, is UnavailableAction -> {
                    checkNotNull(exception.message)
                }

                else -> {
                    "This menu could not be updated. Please open it again."
                }
            }
            if (interaction != null || channel != null) reply(message)
        }
    }
}

/** Wraps application failures without losing their cause or execution location. */
class MenuExecutionException internal constructor(
    val menuId: String,
    val stage: MenuErrorStage,
    val actionKey: String?,
    cause: Exception,
    internal val errorHandler: MenuErrorHandler? = null,
    internal val environment: MenuEnvironment? = null,
) : MenuException("Menu '$menuId' failed during $stage", cause)

class MenuErrorContext internal constructor(
    val exception: Throwable,
    val stage: MenuErrorStage,
    val menuId: String?,
    val actionKey: String?,
    override val context: MenuContext,
    val channel: MessageChannel?,
    private val completeDeferredReply: Boolean,
    override val componentContext: ComponentContext,
) : MenuEnvironment, InteractionReplyScope<Interaction?> {
    val logger = errorLogger

    override val interaction get() = context.interaction
    override val jda get() = context.jda

    val phase: MenuPhase? get() = when (stage) {
        MenuErrorStage.HandlePass, MenuErrorStage.Action, MenuErrorStage.ModalSubmit -> {
            MenuPhase.Handle
        }

        MenuErrorStage.RenderPass, MenuErrorStage.ModalRender, MenuErrorStage.Encode -> {
            MenuPhase.Render
        }

        MenuErrorStage.Transport -> {
            null
        }
    }

    /** Replies privately by default; an existing interaction acknowledgement retains its visibility. */
    override suspend fun reply(content: String, ephemeral: Boolean?) = reply(
        MessageCreateBuilder().useComponentsV2(false).setContent(content).setAllowedMentions(emptyList()).build(),
        ephemeral,
    )

    /** Supports arbitrary custom error messages, including Components V2 responses. */
    override suspend fun reply(message: MessageCreateData, ephemeral: Boolean?) {
        message.use { sendReply(it, ephemeral ?: true) }
    }

    private suspend fun sendReply(message: MessageCreateData, ephemeral: Boolean) {
        val callback = interaction as? IReplyCallback
        when {
            callback == null -> {
                requireNotNull(channel) { "No interaction or channel is available" }
                    .sendMessage(message).await()
            }

            !callback.isAcknowledged -> {
                callback.reply(message).setEphemeral(ephemeral).await()
            }

            completeDeferredReply -> {
                callback.hook.editOriginal(MessageEditData.fromCreateData(message)).await()
            }

            else -> {
                callback.hook.sendMessage(message).setEphemeral(ephemeral).await()
            }
        }
    }
}

internal suspend fun <T> duringMenuExecution(
    menu: Menu<*>,
    stage: MenuErrorStage,
    actionKey: String? = null,
    environment: MenuEnvironment? = null,
    block: suspend () -> T,
): T = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (e: MenuExecutionException) {
    throw e
} catch (e: Exception) {
    throw MenuExecutionException(menu.id, stage, actionKey, e, menu.errorHandler, environment)
}

internal suspend fun MenuRuntime.reportError(
    failure: Exception,
    context: MenuContext,
    channel: MessageChannel? = null,
    menuId: String? = null,
    completeDeferredReply: Boolean = false,
) {
    if (failure is CancellationException) throw failure
    val execution = failure as? MenuExecutionException
    val id = execution?.menuId ?: menuId
    val error = MenuErrorContext(
        execution?.cause ?: failure,
        execution?.stage ?: MenuErrorStage.Transport,
        id,
        execution?.actionKey,
        context,
        channel,
        completeDeferredReply,
        execution?.environment?.componentContext ?: ComponentContext.Empty,
    )

    val handler = execution?.errorHandler ?: errorHandlerFor(id) ?: errorHandler
    try {
        handler.run { error.handle() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (reportFailure: Exception) {
        failure.addSuppressed(reportFailure)
        errorLogger.warn(reportFailure) { "Menu error handler failed" }
    }
}

open class MenuException(override val message: String, cause: Throwable? = null) : RuntimeException(message, cause)
open class InvalidMenuState(message: String, cause: Throwable? = null) : MenuException(message, cause)
class InvalidWireFormatVersion(val actualVersion: Int, val expectedVersion: Int) :
    InvalidMenuState("Unsupported menu protocol version: $actualVersion (expected $expectedVersion)")
class MenuStateTooLarge(val requiredCharacters: Int, val availableCharacters: Int) :
    MenuException("Encoded state requires $requiredCharacters characters; available capacity is $availableCharacters")
class UnavailableAction(message: String) : MenuException(message)
class MenuValidationException(message: String, cause: Throwable? = null) : MenuException(message, cause)
