package com.netscope.discovery;

import com.netscope.monitoring.SentinelReportPublishedEvent;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InProcessNetScopeEventHubTest {

    @Test
    void publishesInOrderToAllSubscribersAndReplaysAfterCursor() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(8, 8);
        try {
            BlockingQueue<SequencedNetScopeEvent> first = new LinkedBlockingQueue<>();
            BlockingQueue<SequencedNetScopeEvent> second = new LinkedBlockingQueue<>();
            NetScopeEventSubscription firstSubscription = hub.subscribe(first::add);
            NetScopeEventSubscription secondSubscription = hub.subscribe(second::add);

            hub.publish(event(1));
            hub.publish(event(2));

            assertEquals(List.of(1L, 2L), takeSequences(first, 2));
            assertEquals(List.of(1L, 2L), takeSequences(second, 2));
            assertTrue(firstSubscription.isOpen());
            assertTrue(secondSubscription.isOpen());

            BlockingQueue<SequencedNetScopeEvent> replayQueue = new LinkedBlockingQueue<>();
            hub.subscribe(1L, replayQueue::add);
            hub.publish(event(3));

            assertEquals(List.of(2L, 3L), takeSequences(replayQueue, 2));
        } finally {
            hub.close();
        }
    }

    @Test
    void subscribingWithoutCursorReceivesOnlyFutureEvents() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(8, 8);
        try {
            hub.publish(event(1));
            hub.publish(event(2));
            BlockingQueue<SequencedNetScopeEvent> received = new LinkedBlockingQueue<>();

            hub.subscribe(received::add);
            hub.publish(event(3));

            assertEquals(List.of(3L), takeSequences(received, 1));
            assertNull(received.poll(100, TimeUnit.MILLISECONDS));
        } finally {
            hub.close();
        }
    }

    @Test
    void reportsUnavailableReplayForStaleOrFutureCursor() {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(2, 2);
        try {
            hub.publish(event(1));
            hub.publish(event(2));
            hub.publish(event(3));

            EventReplayUnavailableException stale = assertThrows(
                    EventReplayUnavailableException.class,
                    () -> hub.subscribe(0L, ignored -> { }));
            assertEquals(0L, stale.requestedLastEventId());
            assertEquals(2L, stale.oldestRetainedSequence());
            assertEquals(3L, stale.latestSequence());

            EventReplayUnavailableException future = assertThrows(
                    EventReplayUnavailableException.class,
                    () -> hub.subscribe(4L, ignored -> { }));
            assertEquals(4L, future.requestedLastEventId());
            assertEquals(2L, future.oldestRetainedSequence());
            assertEquals(3L, future.latestSequence());

            assertThrows(IllegalArgumentException.class,
                    () -> hub.subscribe(-1L, ignored -> { }));
        } finally {
            hub.close();
        }

        InProcessNetScopeEventHub empty = new InProcessNetScopeEventHub(2, 2);
        try {
            empty.subscribe(0L, ignored -> { }).close();
            assertThrows(EventReplayUnavailableException.class,
                    () -> empty.subscribe(1L, ignored -> { }));
        } finally {
            empty.close();
        }
    }

    @Test
    void concurrentPublishersProduceUniqueOrderedSequences() throws Exception {
        int producerCount = 4;
        int eventsPerProducer = 100;
        int totalEvents = producerCount * eventsPerProducer;
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(totalEvents, totalEvents);
        try {
            BlockingQueue<SequencedNetScopeEvent> received = new LinkedBlockingQueue<>();
            hub.subscribe(received::add);
            CountDownLatch start = new CountDownLatch(1);
            List<Thread> producers = new ArrayList<>();
            for (int producer = 0; producer < producerCount; producer++) {
                int producerIndex = producer;
                Thread thread = new Thread(() -> {
                    await(start);
                    for (int i = 1; i <= eventsPerProducer; i++) {
                        hub.publish(event((long) producerIndex * eventsPerProducer + i));
                    }
                }, "test-event-producer-" + producer);
                producers.add(thread);
                thread.start();
            }

            start.countDown();
            for (Thread producer : producers) {
                producer.join(2_000);
                assertFalse(producer.isAlive());
            }

            List<Long> expected = LongStream.rangeClosed(1, totalEvents).boxed().toList();
            assertEquals(expected, takeSequences(received, totalEvents));
        } finally {
            hub.close();
        }
    }

    @Test
    void replayAndLiveEventsArriveWithoutGapsOrDuplicates() throws Exception {
        int totalEvents = 400;
        int firstBatch = 200;
        int cursor = 100;
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(totalEvents, totalEvents);
        try {
            CountDownLatch firstBatchPublished = new CountDownLatch(1);
            CountDownLatch resume = new CountDownLatch(1);
            Thread producer = new Thread(() -> {
                for (int i = 1; i <= firstBatch; i++) {
                    hub.publish(event(i));
                }
                firstBatchPublished.countDown();
                await(resume);
                for (int i = firstBatch + 1; i <= totalEvents; i++) {
                    hub.publish(event(i));
                }
            }, "test-replay-producer");
            producer.start();
            assertTrue(firstBatchPublished.await(2, TimeUnit.SECONDS));

            BlockingQueue<SequencedNetScopeEvent> received = new LinkedBlockingQueue<>();
            hub.subscribe((long) cursor, received::add);
            resume.countDown();
            producer.join(2_000);
            assertFalse(producer.isAlive());

            List<Long> expected = LongStream.rangeClosed(cursor + 1L, totalEvents).boxed().toList();
            assertEquals(expected, takeSequences(received, totalEvents - cursor));
            assertNull(received.poll(100, TimeUnit.MILLISECONDS));
        } finally {
            hub.close();
        }
    }

    @Test
    void slowSubscriberIsDisconnectedWithoutBlockingPublishing() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(8, 2);
        try {
            CountDownLatch slowStarted = new CountDownLatch(1);
            CountDownLatch slowInterrupted = new CountDownLatch(1);
            NetScopeEventSubscription slow = hub.subscribe(event -> {
                slowStarted.countDown();
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException exception) {
                    slowInterrupted.countDown();
                    Thread.currentThread().interrupt();
                }
            });

            hub.publish(event(1));
            assertTrue(slowStarted.await(1, TimeUnit.SECONDS));

            Thread publisher = new Thread(() -> {
                for (long i = 2; i <= 10; i++) {
                    hub.publish(event(i));
                }
            }, "test-slow-subscriber-publisher");
            publisher.setDaemon(true);
            publisher.start();
            publisher.join(1_000);

            assertFalse(publisher.isAlive(), "publishing must not wait for a slow subscriber");
            assertTrue(slowInterrupted.await(1, TimeUnit.SECONDS));
            assertFalse(slow.isOpen());

            BlockingQueue<SequencedNetScopeEvent> received = new LinkedBlockingQueue<>();
            hub.subscribe(received::add);
            hub.publish(event(11));
            assertEquals(List.of(11L), takeSequences(received, 1));
        } finally {
            hub.close();
        }
    }

    @Test
    void listenerFailureDoesNotAffectOtherSubscribersAndCloseStopsDelivery() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(8, 8);
        try {
            CountDownLatch failingListenerCalls = new CountDownLatch(2);
            hub.subscribe(event -> {
                failingListenerCalls.countDown();
                throw new IllegalStateException("listener failed");
            });
            BlockingQueue<SequencedNetScopeEvent> received = new LinkedBlockingQueue<>();
            NetScopeEventSubscription subscription = hub.subscribe(received::add);

            hub.publish(event(1));
            hub.publish(event(2));

            assertTrue(failingListenerCalls.await(1, TimeUnit.SECONDS));
            assertEquals(List.of(1L, 2L), takeSequences(received, 2));

            subscription.close();
            assertFalse(subscription.isOpen());
            hub.publish(event(3));
            assertNull(received.poll(100, TimeUnit.MILLISECONDS));
        } finally {
            hub.close();
        }
    }

    @Test
    void closeDisconnectsSubscribersRejectsFurtherUseAndInterruptsBlockingListener()
            throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(4, 4);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        NetScopeEventSubscription subscription = hub.subscribe(event -> {
            started.countDown();
            try {
                new CountDownLatch(1).await();
            } catch (InterruptedException exception) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
            }
        });
        hub.publish(event(1));
        assertTrue(started.await(1, TimeUnit.SECONDS));

        assertTimeoutPreemptively(Duration.ofSeconds(1), hub::close);

        assertFalse(subscription.isOpen());
        assertTrue(interrupted.await(1, TimeUnit.SECONDS));
        assertThrows(IllegalStateException.class, () -> hub.publish(event(2)));
        assertThrows(IllegalStateException.class, () -> hub.subscribe(ignored -> { }));
        hub.close();
    }

    @Test
    void validatesConstructorAndArguments() {
        assertThrows(IllegalArgumentException.class,
                () -> new InProcessNetScopeEventHub(0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new InProcessNetScopeEventHub(1, 0));

        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub();
        try {
            assertThrows(NullPointerException.class, () -> hub.publish(null));
            assertThrows(NullPointerException.class, () -> hub.subscribe(null));
            assertThrows(NullPointerException.class, () -> hub.subscribe(0L, null));
        } finally {
            hub.close();
        }
    }

    private static SentinelReportPublishedEvent event(long reportId) {
        return new SentinelReportPublishedEvent(
                new UUID(0L, reportId),
                Instant.EPOCH.plusSeconds(reportId),
                reportId,
                0);
    }

    private static List<Long> takeSequences(
            BlockingQueue<SequencedNetScopeEvent> queue, int count) throws InterruptedException {
        List<Long> sequences = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            SequencedNetScopeEvent event = queue.poll(2, TimeUnit.SECONDS);
            assertNotNull(event, "timed out waiting for event " + (i + 1) + " of " + count);
            sequences.add(event.sequence());
        }
        return sequences;
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(2, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out waiting for test latch");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for test latch", exception);
        }
    }
}
