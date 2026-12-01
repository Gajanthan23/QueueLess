package com.queueless.client;

import com.queueless.network.AnnouncementMessage;
import com.queueless.network.AnnouncementType;
import com.queueless.network.MulticastConfig;
import com.queueless.network.MulticastPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration tests verifying {@link CustomerClient} multicast subscription capabilities.
 */
class CustomerClientMulticastTest {

    private static final String TEST_GROUP = "230.0.0.1";
    private static final int TEST_PORT = 4446;

    private CustomerClient customerClient;
    private MulticastPublisher publisher;

    @BeforeEach
    void setUp() throws IOException {
        customerClient = new CustomerClient();
        publisher = new MulticastPublisher(new MulticastConfig(TEST_GROUP, TEST_PORT));
    }

    @AfterEach
    void tearDown() {
        if (customerClient != null) {
            customerClient.close();
        }
        if (publisher != null) {
            publisher.close();
        }
    }

    @Test
    @DisplayName("CustomerClient starts announcement listener and receives token call notification")
    void shouldReceiveTokenAnnouncementInCustomerClient() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<AnnouncementMessage> messageRef = new AtomicReference<>();

        // Customer Alice joins queue and subscribes to her assigned token "A050"
        customerClient.subscribeToTokenAnnouncements("A050", msg -> {
            messageRef.set(msg);
            latch.countDown();
        });

        assertNotNull(customerClient.getMulticastListener());
        assertTrue(customerClient.getMulticastListener().isRunning());

        Thread.sleep(150);

        // Staff calls token A050
        publisher.publishTokenCalled("REGISTRATION", "A050", "COUNTER-1");

        boolean received = latch.await(2, TimeUnit.SECONDS);
        assertTrue(received, "CustomerClient should receive token announcement");

        AnnouncementMessage announcement = messageRef.get();
        assertNotNull(announcement);
        assertEquals(AnnouncementType.TOKEN_CALLED, announcement.getType());
        assertEquals("A050", announcement.getTokenNumber());
        assertEquals("COUNTER-1", announcement.getCounterId());
        assertEquals("REGISTRATION", announcement.getServiceId());
    }

    @Test
    @DisplayName("CustomerClient close cleans up multicast listener")
    void shouldCleanUpMulticastListenerOnClose() throws Exception {
        customerClient.startAnnouncementListener();
        assertNotNull(customerClient.getMulticastListener());
        assertTrue(customerClient.getMulticastListener().isRunning());

        customerClient.close();
        assertNull(customerClient.getMulticastListener());
    }
}
