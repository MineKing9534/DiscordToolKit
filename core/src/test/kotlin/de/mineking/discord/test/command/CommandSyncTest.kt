package de.mineking.discord.test.command

import de.mineking.discord.command.CommandRegistrationScope
import de.mineking.discord.command.CommandTarget
import de.mineking.discord.command.commandManager
import de.mineking.discord.command.runtime.CommandListener
import de.mineking.discord.command.runtime.SyncMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.events.StatusChangeEvent
import net.dv8tion.jda.api.hooks.ListenerAdapter
import net.dv8tion.jda.api.interactions.commands.build.Commands
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CommandSyncTest {
    @Test
    fun `upsert skips identical commands updates changed commands and retains unrelated names`() = runTest {
        val transport = CommandTransport()
        val manager = commandManager(transport.jda) {
            global {
                slashCommand("audit", "Audit") {
                    execute { }
                }
                slashCommand("changed", "New description") {
                    execute { }
                }
                slashCommand("created", "Created") {
                    execute { }
                }
            }
        }
        transport.remote = listOf(
            transport.remote(manager.build(CommandTarget.Global).first()),
            transport.remote(Commands.slash("changed", "Old description")),
            transport.remote(Commands.slash("unrelated", "Unrelated")),
        )
        val report = manager.synchronize(CommandTarget.Global, SyncMode.Upsert)
        assertEquals(listOf("created"), report.created.map { it.name })
        assertEquals(listOf("changed"), report.updated.map { it.name })
        assertEquals(listOf("audit"), report.unchanged.map { it.name })
        assertEquals(listOf("unrelated"), report.retained.map { it.name })
        assertTrue(report.deleted.isEmpty())
        assertEquals(listOf("changed", "created"), transport.writes.map { it.name })
        assertTrue("updateCommands" !in transport.calls)
    }

    @Test
    fun `replace all explicitly deletes undeclared commands and skips an identical set`() = runTest {
        val transport = CommandTransport()
        val manager = commandManager(transport.jda) {
            global {
                slashCommand("audit", "Audit") {
                    execute { }
                }
            }
        }
        transport.remote = manager.build(CommandTarget.Global).map(transport::remote)
        val unchanged = manager.synchronize(CommandTarget.Global, SyncMode.ReplaceAll)
        assertEquals(1, unchanged.unchanged.size)
        assertEquals(listOf("retrieveCommands"), transport.calls)
        transport.remote = transport.remote + transport.remote(Commands.slash("old", "Old"))
        val replaced = manager.synchronize(CommandTarget.Global, SyncMode.ReplaceAll)
        assertEquals(listOf("old"), replaced.deleted.map { it.name })
        assertTrue(replaced.retained.isEmpty())
        assertEquals(listOf("audit"), transport.writes.map { it.name })
        assertTrue("updateCommands" in transport.calls)
    }

    @Test
    fun `auto replaces when renames removals or an empty declaration require deletion`() = runTest {
        for (target in listOf(CommandTarget.Global, CommandTarget.Guild(42L))) {
            for (declare in listOf(false, true)) {
                val transport = CommandTransport()
                val manager = commandManager(transport.jda) {
                    fun CommandRegistrationScope.declarations() {
                        if (declare) slashCommand("audit", "Audit") { execute { } }
                    }
                    when (target) {
                        CommandTarget.Global -> global { declarations() }
                        is CommandTarget.Guild -> guild(target.id) { declarations() }
                    }
                }
                transport.remote = listOf(transport.remote(Commands.slash("old", "Old name")))
                val report = manager.synchronize(target, SyncMode.Auto)
                assertEquals(listOf("old"), report.deleted.map { it.name })
                assertEquals(if (declare) listOf("audit") else emptyList(), report.created.map { it.name })
                assertTrue(report.retained.isEmpty())
                assertEquals(listOf("retrieveCommands", "updateCommands"), transport.calls)
                assertEquals(if (declare) listOf("audit") else emptyList(), transport.writes.map { it.name })
            }
        }
    }

    @Test
    fun `REST failure propagates without mutating the local snapshot`() = runTest {
        val transport = CommandTransport()
        val manager = commandManager(transport.jda) {
            global {
                slashCommand("audit", "Audit") {
                    execute { }
                }
            }
        }
        val before = manager.build(CommandTarget.Global).single().toData().toString()
        transport.failure = IllegalStateException("REST unavailable")
        for (mode in listOf(SyncMode.Upsert, SyncMode.ReplaceAll, SyncMode.Auto)) {
            assertFailsWith<IllegalStateException> { manager.synchronize(CommandTarget.Global, mode) }
            assertEquals(before, manager.build(CommandTarget.Global).single().toData().toString())
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `startup waits for readiness and syncs configured targets including empty guilds once`() = runTest {
        val transport = CommandTransport()
        transport.status = JDA.Status.INITIALIZING
        transport.remote = listOf(transport.remote(Commands.slash("old", "Old")))
        val manager = commandManager(transport.jda) {
            autoSync()
            global { slashCommand("audit", "Audit") { execute { } } }
            guild(42) { }
        }
        CommandListener(manager, this)
        runCurrent()
        assertTrue(transport.calls.isEmpty())
        assertEquals(1, transport.listeners.size)
        transport.commandAutoSyncReady()
        runCurrent()
        assertEquals(listOf(42L), transport.requestedGuilds)
        assertEquals(listOf("JDA", "JDA", "Guild", "Guild"), transport.syncReceivers)
        assertEquals(listOf("retrieveCommands", "updateCommands", "retrieveCommands", "updateCommands"), transport.calls)
        assertEquals(listOf("audit"), transport.writes.map { it.name })
        assertTrue(transport.listeners.isEmpty())
        CommandListener(manager, this)
        transport.commandAutoSyncReady()
        runCurrent()
        assertEquals(4, transport.calls.size)
    }

    private fun CommandTransport.commandAutoSyncReady() = commandAutoSyncStatusChanged(JDA.Status.CONNECTED)

    private fun CommandTransport.commandAutoSyncStatusChanged(next: JDA.Status) {
        val event = StatusChangeEvent(jda, next, status)
        status = next
        listeners.toList().filterIsInstance<ListenerAdapter>().forEach { it.onStatusChange(event) }
    }
}
