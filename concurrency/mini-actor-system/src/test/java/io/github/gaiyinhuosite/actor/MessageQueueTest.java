package io.github.gaiyinhuosite.actor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(20)
class MessageQueueTest {

    @Test
    void dropOldestSkipsTheStopSignal() {
        MessageQueue<String> queue = new MessageQueue<>(Mailbox.bounded(1, Backpressure.DROP_OLDEST));
        Offer<String> first = queue.offer(Envelope.user("a", null, ActorRef.noSender()));
        assertEquals(Offer.Status.QUEUED, first.status());
        assertTrue(first.schedule());
        assertNull(first.evicted());
        assertFalse(queue.enqueueStop());

        Offer<String> replacement = queue.offer(Envelope.user("b", null, ActorRef.noSender()));
        assertEquals(Offer.Status.QUEUED, replacement.status());
        assertEquals("a", replacement.evicted().message());

        Envelope<String> stop = queue.take();
        assertTrue(stop.isStop());
        assertEquals("b", queue.take().message());
        assertNull(queue.take());
        assertEquals(0, queue.size());
    }

    @Test
    void rejectLeavesTheQueuedMessage() {
        MessageQueue<String> queue = new MessageQueue<>(Mailbox.bounded(1, Backpressure.REJECT));
        assertEquals(Offer.Status.QUEUED, queue.offer(Envelope.user("a", null, ActorRef.noSender())).status());
        assertEquals(Offer.Status.REJECTED, queue.offer(Envelope.user("b", null, ActorRef.noSender())).status());
        assertEquals("a", queue.take().message());
        assertNull(queue.take());
    }

    @Test
    void suspendHoldsSchedulingUntilResume() {
        MessageQueue<String> queue = new MessageQueue<>(Mailbox.unbounded());
        queue.suspend();
        Offer<String> offer = queue.offer(Envelope.user("a", null, ActorRef.noSender()));
        assertFalse(offer.schedule());
        assertEquals(1, queue.size());
        assertTrue(queue.resume());
        assertEquals("a", queue.take().message());
        assertNull(queue.take());
        assertThrows(IllegalStateException.class, queue::resume);
    }

    @Test
    void terminatedOfferIsRejectedAndDrainEmptiesTheQueue() {
        MessageQueue<String> queue = new MessageQueue<>(Mailbox.unbounded());
        queue.offer(Envelope.user("a", null, ActorRef.noSender()));
        assertEquals(1, queue.terminateAndDrain().size());
        assertEquals(Offer.Status.TERMINATED, queue.offer(Envelope.user("b", null, ActorRef.noSender())).status());
        assertFalse(queue.enqueueStop());
        assertEquals(0, queue.size());
    }
}
