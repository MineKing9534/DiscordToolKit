package de.mineking.discord.menu.modal

import de.mineking.discord.menu.ActionEnvironment
import de.mineking.discord.menu.ActionScope
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.MenuRenderScope
import de.mineking.discord.menu.internal.MaxSubmissionHandlers
import de.mineking.discord.menu.modal.components.ModalComponentScope
import de.mineking.discord.menu.runtime.MenuContext
import de.mineking.discord.menu.runtime.MenuPhase
import de.mineking.discord.menu.state.StateTransaction
import net.dv8tion.jda.api.components.ModalTopLevelComponent
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent

class ModalRenderScope<I> internal constructor(
    transaction: StateTransaction,
    context: MenuContext,
    phase: MenuPhase,
    internal override val pass: ModalRenderPass = ModalRenderPass(),
) : MenuRenderScope<I, ModalTopLevelComponent>(transaction, context, phase, pass),
    ModalComponentScope<ModalTopLevelComponent> {
    var title: String = ""
        private set

    internal class Submission(
        val environment: ActionEnvironment,
        val callback: suspend ActionScope<ModalInteractionEvent>.() -> Unit,
    )

    internal val submissions = mutableListOf<Submission>()
    internal val submissionDefer: Defer get() = (transaction.menu as ModalMenu<*>).defer

    fun title(value: String) {
        title = value
    }

    /** Appends a block using its declaration context and the modal's deferral policy. */
    fun onSubmit(block: suspend ActionScope<ModalInteractionEvent>.() -> Unit) {
        check(pass.presentationDepth == 0) { "Declare submission handlers outside renderOnly so they can be reconstructed" }
        check(!transaction.executingAction) { "Actions cannot declare submission handlers" }
        check(submissions.size < MaxSubmissionHandlers) { "Too many modal submission handlers" }
        submissions += Submission(ActionEnvironment(checkNotNull(pass.menu).id, path.toList(), componentContext), block)
    }
}
