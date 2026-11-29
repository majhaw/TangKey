// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.security.LocalActivityJournal
import io.github.majhaw.tangkey.security.LocalActivityJournal.Kind
import io.github.majhaw.tangkey.security.LocalActivityJournal.Outcome
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class LocalActivityJournalTest {
    @Test fun newJournalEmptyAndClearable() {
        val journal = LocalActivityJournal(clock = { 1000L })
        assertTrue(journal.events.value.isEmpty())
        journal.record(Kind.WIFI_TCP, Outcome.TIMEOUT)
        journal.clear()
        assertTrue(journal.events.value.isEmpty())
    }

    @Test fun newestFirstWithRelativeTime() {
        var now = 1000L
        val journal = LocalActivityJournal(clock = { now })
        journal.record(Kind.IDENTITY_REFRESH, Outcome.AVAILABLE)
        now += 3000
        journal.record(Kind.SETTINGS_SAVE, Outcome.SAVED)
        assertEquals(listOf(Kind.SETTINGS_SAVE, Kind.IDENTITY_REFRESH), journal.events.value.map { it.kind })
        assertEquals(listOf(3L, 0L), journal.events.value.map { it.elapsedSeconds })
    }

    @Test fun boundedEvictionKeepsLatest() {
        val journal = LocalActivityJournal(2, clock = { 0L })
        journal.record(Kind.WIFI_TCP, Outcome.TIMEOUT)
        journal.record(Kind.WIFI_TCP, Outcome.CANCELLED)
        journal.record(Kind.WIFI_TCP, Outcome.FAILED)
        assertEquals(listOf(Outcome.FAILED, Outcome.CANCELLED), journal.events.value.map { it.outcome })
    }

    @Test fun oldSnapshotUnaffectedByUpdatesAndClear() {
        val journal = LocalActivityJournal(clock = { 0L })
        journal.record(Kind.WIFI_TCP, Outcome.ACCEPTED_BOUND)
        val previous = journal.events.value
        journal.record(Kind.WIFI_TCP, Outcome.FAILED)
        journal.clear()
        assertEquals(Outcome.ACCEPTED_BOUND, previous.single().outcome)
        assertTrue(journal.events.value.isEmpty())
    }

    @Test fun concurrentWritersRetainBoundedCount() {
        val journal = LocalActivityJournal(64, clock = { 0L })
        val completed = AtomicInteger(0)
        val writers = List(4) {
            Thread {
                repeat(40) { journal.record(Kind.NETWORK_PREFLIGHT, Outcome.DENIED) }
                completed.incrementAndGet()
            }
        }
        writers.forEach { it.start() }
        writers.forEach { it.join(2000) }
        assertEquals(4, completed.get())
        assertEquals(64, journal.events.value.size)
        assertTrue(journal.events.value.all { it.outcome == Outcome.DENIED })
    }

    @Test fun newProcessEquivalentInstanceDoesNotRestoreHistory() {
        val first = LocalActivityJournal(clock = { 0L })
        first.record(Kind.IDENTITY_PROVISION, Outcome.AVAILABLE)
        assertTrue(LocalActivityJournal(clock = { 0L }).events.value.isEmpty())
    }
}
