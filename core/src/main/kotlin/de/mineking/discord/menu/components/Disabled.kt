package de.mineking.discord.menu.components

import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.menu.MenuScope
import de.mineking.discord.menu.execution
import de.mineking.discord.menu.modal.ModalRenderPass
import net.dv8tion.jda.api.components.ActionComponent

/**
 * Disables buttons and selects through the component transformer chain, including raw components.
 * False leaves existing flags and inherited transformations unchanged. Nested transformers may override
 * this transformation. Modal fields are unaffected because Discord does not support disabling them.
 */
@OptIn(InternalDiscordToolKitApi::class)
suspend fun <S : MenuScope, T> S.disabledIf(
    disabled: Boolean,
    content: suspend S.() -> T,
): T {
    if (!disabled || execution().pass is ModalRenderPass) {
        return content()
    }
    return withComponentTransformer(
        transform = { component ->
            if (component is ActionComponent) component.withDisabled(true) else component
        },
        mode = ComponentTransformationMode.ParentFirst,
        content = content,
    )
}
