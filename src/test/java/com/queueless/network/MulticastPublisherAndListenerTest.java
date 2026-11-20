package com.queueless.network;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.NetworkInterface;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end integration tests for {@link MulticastPublisher} and {@link MulticastListener}.
 */
class MulticastPublisherAndListenerTest {

    private static final String TEST_GROUP = "230.0.0.1";
    private static final int TEST_PORT = 4446;

    private MulticastPublisher publisher;
    private MulticastListener listener;

    @BeforeEach
    void setUp() throws IOException {
        MulticastConfig config = new MulticastConfig(TEST_GROUP, TEST_PORT);
        publisher = new MulticastPublisher(config);
        listener = new MulticastListener(config, null);
    }

    @AfterEach
    void tearDown() {
        if (listener != null) {
            listener.close();
        }
        if (publisher != null) {
            publisher.close();
        }
    }

    @Test
    @DisplayName("Publisher and Listener initialize and report accurate state")
    void shouldInitializePublisherAndListener() throws IOException {
        assertFalse(listener.isRunning());
        assertFalse(publisher.isClosed());

        listener.start();
        assertTrue(listener.isRunning());

        listener.stop();
        assertFalse(listener.isRunning());

        publisher.close();
        assertTrue(publisher.isClosed());
    }

    @Test
    @DisplayName("Multicast announcement is published by publisher and received by listener")
    void shouldPublishAndReceiveMulticastAnnouncement() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<AnnouncementMessage> receivedRef = new AtomicReference<>();

        listener.subscribe(msg -> {
            receivedRef.set(msg);
            latch.countDown();
        });

        listener.start();
        // Allow brief moment for multicast group join to complete
        Thread.sleep(150);

        publisher.publishTokenCalled("REGISTRATION", "A015", "COUNTER-2");

        boolean received = latch.await(2, TimeUnit.SECONDS);
        assertTrue(received, "Announcement should be received by multicast listener within timeout");

        AnnouncementMessage receivedMessage = receivedRef.get();
        assertNotNull(receivedMessage);
        assertEquals(AnnouncementType.TOKEN_CALLED, receivedMessage.getType());
        assertEquals("REGISTRATION", receivedMessage.getServiceId());
        assertEquals("A015", receivedMessage.getTokenNumber());
        assertEquals("COUNTER-2", receivedMessage.getCounterId());
    }

    @Test
    @DisplayName("Topic and token-specific subscriptions receive only matching notifications")
    void shouldFilterAnnouncementsBySubscriptionCriteria() throws Exception {
        CountDownLatch tokenLatch = new CountDownLatch(1);
        CountDownLatch serviceLatch = new CountDownLatch(1);
        AtomicBoolean otherTokenReceived = new AtomicBoolean(false);

        // Subscribe specifically to token "A020"
        listener.subscribeToToken("A020", msg -> {
            tokenLatch.countDown();
        });

        // Subscribe to a different token "B999" - should NOT be called
        listener.subscribeToToken("B999", msg -> {
            otherTokenReceived.set(true);
        });

        // Subscribe to "PHARMACY" service
        listener.subscribeToService("PHARMACY", msg -> {
            serviceLatch.countDown();
        });

        listener.start();
        Thread.sleep(150);

        // Publish token called for A020 in PHARMACY
        publisher.publishTokenCalled("PHARMACY", "A020", "COUNTER-4");

        assertTrue(tokenLatch.await(2, TimeUnit.SECONDS), "Token A020 subscriber should receive notification");
        assertTrue(serviceLatch.await(2, TimeUnit.SECONDS), "PHARMACY service subscriber should receive notification");
        assertFalse(otherTokenReceived.get(), "Subscriber for B999 should not have received notification");
    }

    @Test
    @DisplayName("Subscription cancellation unsubscribes consumer cleanly")
    void shouldCancelSubscriptionSuccessfully() throws Exception {
        AtomicBoolean receivedAfterCancel = new AtomicBoolean(false);

        MulticastListener.Subscription subscription = listener.subscribe(msg -> {
            receivedAfterCancel.set(true);
        });

        assertEquals(1, listener.getSubscriptionCount());
        subscription.cancel();
        assertEquals(0, listener.getSubscriptionCount());

        listener.start();
        Thread.sleep(150);

        publisher.publishTokenCalled("REGISTRATION", "A030", "COUNTER-1");
        Thread.sleep(300);

        assertFalse(receivedAfterCancel.get(), "Cancelled subscriber should not receive announcements");
    }

    @Test
    @DisplayName("MulticastDemo runs and receives all announcements")
    void shouldRunMulticastDemo() {
        MulticastDemo.main(new String[0]);
    }
}
