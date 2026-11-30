// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import org.junit.Assert.*
import org.junit.Test

class StartTicketSlotTest {
    private class Resource : AutoCloseable {
        var closed = false
        override fun close() { closed = true }
    }

    @Test fun ticketIsSingleUseAndNotTransferableToAnotherId() {
        val slot = StartTicketSlot<Resource> { 100L }
        val resource = Resource()
        val id = slot.offer(resource)
        assertNull(slot.take(id + 1))
        assertSame(resource, slot.take(id))
        assertNull(slot.take(id))
        slot.cancel(id)
        assertFalse(resource.closed)
    }

    @Test fun expiredAndReplacedResourcesCloseWithoutAffectingSuccessor() {
        var time = 100L
        val slot = StartTicketSlot<Resource> { time }
        val first = Resource()
        val old = slot.offer(first)
        val second = Resource()
        val id = slot.offer(second)
        assertTrue(first.closed)
        slot.cancel(old)
        assertFalse(second.closed)
        time += StartTicketSlot.TTL_MS
        assertNull(slot.take(id))
        assertTrue(second.closed)
    }
}
