package com.queueless.network.multicast;

import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.network.multicast.AnnouncementMessage.AnnouncementType;
import com.queueless.server.RequestHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration tests for {@link MulticastManager} and {@link MulticastListener},
 * including group membership, multiple subscribers, invalid datagram resilience,
 * and server {@link RequestHandler} integration.
 */
class MulticastIntegrationTest {

    private static final String TEST_GROUP = MulticastConfig.DEFAULT_MULTICAST_GROUP;
    private static final int TEST_PORT = 18889;

    @AfterEach
    void restoreRequestHandlerDefaults() {
        RequestHandler.reset();
        RequestHandler.setMulticastManager(MulticastManager.getInstance());
    }

    @Test
    @DisplayName("Publisher and listener start, join group, and shut down cleanly")
    void shouldStartJoinAndShutdownCleanly() {
        try (MulticastManager publisher = new MulticastManager(TEST_GROUP, TEST_PORT);
             MulticastListener listener = new MulticastListener(TEST_GROUP, TEST_PORT)) {

            assertFalse(publisher.isRunning());
            assertFalse(listener.isRunning());
            assertFalse(listener.isJoinedGroup());

            publisher.start();
            listener.start();

            assertTrue(publisher.isRunning());
            assertTrue(listener.isRunning());
            assertTrue(listener.isJoinedGroup());
            assertNotNull(publisher.getActiveInterface());
            assertNotNull(listener.getActiveInterface());

            // Duplicate start() must throw IllegalStateException
            assertThrows(IllegalStateException.class, publisher::start);
            assertThrows(IllegalStateException.class, listener::start);

            listener.stop();
            publisher.stop();

            assertFalse(listener.isRunning());
            assertFalse(listener.isJoinedGroup());
            assertFalse(publisher.isRunning());

            // Idempotent second stop()
            listener.stop();
            publisher.stop();
        }
    }

    @Test
    @DisplayName("Publisher transmits TOKEN_CALLED and COUNTER_ASSIGNED announcements to listener")
    void shouldSendAndReceiveAnnouncements() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(2);
        List<AnnouncementMessage> received = new CopyOnWriteArrayList<>();

        try (MulticastListener listener = new MulticastListener(TEST_GROUP, TEST_PORT);
             MulticastManager publisher = new MulticastManager(TEST_GROUP, TEST_PORT)) {

            listener.addCallback(msg -> {
                received.add(msg);
                latch.countDown();
            });
            listener.start();
            publisher.start();

            assertTrue(publisher.announce("A025", "REGISTRATION", "COUNTER_2"));
            assertTrue(publisher.announceCounterAssigned("B007", "CASHIER", "COUNTER_1"));

            assertTrue(latch.await(3, TimeUnit.SECONDS), "Listener should receive both multicast announcements");
            assertEquals(2, received.size());

            AnnouncementMessage first = received.get(0);
            assertEquals(AnnouncementType.TOKEN_CALLED, first.getType());
            assertEquals("A025", first.getTokenNumber());
            assertEquals("REGISTRATION", first.getServiceId());
            assertEquals("COUNTER_2", first.getCounterId());

            AnnouncementMessage second = received.get(1);
            assertEquals(AnnouncementType.COUNTER_ASSIGNED, second.getType());
            assertEquals("B007", second.getTokenNumber());
            assertEquals("CASHIER", second.getServiceId());
            assertEquals("COUNTER_1", second.getCounterId());
        }
    }

    @Test
    @DisplayName("Multiple subscribers joined to the same multicast group receive every announcement")
    void shouldDeliverAnnouncementsToMultipleSubscribers() throws InterruptedException {
        int port = TEST_PORT + 1;
        CountDownLatch latch1 = new CountDownLatch(1);
        CountDownLatch latch2 = new CountDownLatch(1);
        List<AnnouncementMessage> sub1Messages = new CopyOnWriteArrayList<>();
        List<AnnouncementMessage> sub2Messages = new CopyOnWriteArrayList<>();

        try (MulticastListener subscriber1 = new MulticastListener(TEST_GROUP, port);
             MulticastListener subscriber2 = new MulticastListener(TEST_GROUP, port);
             MulticastManager publisher = new MulticastManager(TEST_GROUP, port)) {

            subscriber1.addCallback(msg -> {
                sub1Messages.add(msg);
                latch1.countDown();
            });
            subscriber2.addCallback(msg -> {
                sub2Messages.add(msg);
                latch2.countDown();
            });

            subscriber1.start();
            subscriber2.start();
            publisher.start();

            assertTrue(publisher.announce("A001", "REGISTRATION", "COUNTER_1"));

            assertTrue(latch1.await(3, TimeUnit.SECONDS), "Subscriber 1 should receive the announcement");
            assertTrue(latch2.await(3, TimeUnit.SECONDS), "Subscriber 2 should receive the announcement");
            assertEquals(1, sub1Messages.size());
            assertEquals(1, sub2Messages.size());
            assertEquals(sub1Messages.get(0), sub2Messages.get(0));
        }
    }

    @Test
    @DisplayName("Listener ignores malformed and oversized datagrams and continues receiving valid announcements")
    void shouldSurviveInvalidAndOversizedDatagrams() throws IOException, InterruptedException {
        int port = TEST_PORT + 2;
        CountDownLatch validLatch = new CountDownLatch(1);
        List<AnnouncementMessage> validMessages = new CopyOnWriteArrayList<>();

        try (MulticastListener listener = new MulticastListener(TEST_GROUP, port);
             MulticastManager publisher = new MulticastManager(TEST_GROUP, port)) {

            listener.addCallback(msg -> {
                validMessages.add(msg);
                validLatch.countDown();
            });
            listener.start();
            publisher.start();

            // 1. Send malformed JSON datagram
            publisher.sendRawBytes("{\"broken\":true".getBytes(MulticastConfig.CHARSET));

            // 2. Send JSON with unknown announcement type
            publisher.sendRawBytes(
                    "{\"type\":\"INVALID_TYPE\",\"tokenNumber\":\"A001\",\"serviceId\":\"REGISTRATION\",\"counterId\":\"C1\"}"
                            .getBytes(MulticastConfig.CHARSET));

            // 3. Send oversized datagram (> 1024 bytes)
            byte[] oversized = new byte[MulticastConfig.MAX_DATAGRAM_SIZE + 50];
            publisher.sendRawBytes(oversized);

            // 4. Send valid announcement
            assertTrue(publisher.announce("A099", "REGISTRATION", "COUNTER_3"));

            assertTrue(validLatch.await(3, TimeUnit.SECONDS), "Valid announcement after invalid packets must be delivered");
            assertEquals(1, validMessages.size());
            assertEquals("A099", validMessages.get(0).getTokenNumber());
            assertTrue(listener.getInvalidMessageCount() >= 3, "Invalid/oversized packets must be counted and discarded");
        }
    }

    @Test
    @DisplayName("Publishing when MulticastManager is stopped returns false without throwing")
    void shouldReturnFalseWhenPublishingWhileStopped() {
        MulticastManager publisher = new MulticastManager(TEST_GROUP, TEST_PORT + 3);
        assertFalse(publisher.isRunning());
        assertFalse(publisher.announce("A001", "REGISTRATION", "COUNTER_1"));
        assertEquals(0, publisher.getPublishedCount());
        assertEquals(1, publisher.getFailedSendCount());
    }

    @Test
    @DisplayName("RequestHandler broadcasts TOKEN_CALLED on successful CALL_NEXT_TOKEN and sends nothing when CALL_NEXT_TOKEN fails")
    void shouldBroadcastOnlyWhenCallNextTokenSucceeds() throws InterruptedException {
        int port = TEST_PORT + 4;
        CountDownLatch announcementLatch = new CountDownLatch(1);
        List<AnnouncementMessage> announcements = new CopyOnWriteArrayList<>();

        try (MulticastListener listener = new MulticastListener(TEST_GROUP, port);
             MulticastManager publisher = new MulticastManager(TEST_GROUP, port)) {

            listener.addCallback(msg -> {
                announcements.add(msg);
                announcementLatch.countDown();
            });
            listener.start();
            publisher.start();

            RequestHandler.reset();
            RequestHandler.setMulticastManager(publisher);

            // 1. CALL_NEXT_TOKEN on empty REGISTRATION queue fails -> must NOT send multicast announcement
            Response failedCall = RequestHandler.handle(new Request(
                    "fail-call-1",
                    RequestType.CALL_NEXT_TOKEN,
                    Map.of("serviceId", "REGISTRATION", "counterId", "COUNTER_1")
            ));
            assertTrue(failedCall.isError());
            assertEquals(0, publisher.getPublishedCount(), "Failed CALL_NEXT_TOKEN must not publish an announcement");

            // 2. Join queue and perform successful CALL_NEXT_TOKEN -> must send TOKEN_CALLED announcement
            Response joined = RequestHandler.handle(new Request(
                    "join-1",
                    RequestType.JOIN_QUEUE,
                    Map.of("customerName", "Dehami", "serviceId", "REGISTRATION")
            ));
            assertTrue(joined.isSuccess());

            Response successCall = RequestHandler.handle(new Request(
                    "call-1",
                    RequestType.CALL_NEXT_TOKEN,
                    Map.of("serviceId", "REGISTRATION", "counterId", "COUNTER_1")
            ));
            assertTrue(successCall.isSuccess());
            assertEquals(1, publisher.getPublishedCount());

            assertTrue(announcementLatch.await(3, TimeUnit.SECONDS), "Listener should receive the TOKEN_CALLED announcement");
            assertEquals(1, announcements.size());
            AnnouncementMessage msg = announcements.get(0);
            assertEquals(AnnouncementType.TOKEN_CALLED, msg.getType());
            assertEquals("A001", msg.getTokenNumber());
            assertEquals("REGISTRATION", msg.getServiceId());
            assertEquals("COUNTER_1", msg.getCounterId());
        }
    }
}
