package com.queueless.network;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Interactive demonstration application for UDP Multicast Announcements.
 */
public class MulticastDemo {

    public static void main(String[] args) {
        System.out.println("==========================================================");
        System.out.println("   QueueLess UDP Multicast Announcement Interactive Demo  ");
        System.out.println("==========================================================");

        try (MulticastPublisher publisher = new MulticastPublisher();
             MulticastListener listener = new MulticastListener()) {

            CountDownLatch latch = new CountDownLatch(5);

            listener.setErrorHandler(t -> {
                System.err.println("LISTENER_ERROR: " + t.getMessage());
                t.printStackTrace();
            });

            // 1. Subscribe to display announcements
            listener.subscribe(announcement -> {
                System.out.println("\n>>> [MULTICAST RECEIVED VIA UDP]");
                System.out.println("    Type      : " + announcement.getType());
                System.out.println("    Service   : " + announcement.getServiceId());
                System.out.println("    Token     : " + announcement.getTokenNumber());
                System.out.println("    Counter   : " + announcement.getCounterId());
                System.out.println("    Message   : " + announcement.getMessage());
                System.out.println("----------------------------------------------------------");
                latch.countDown();
            });

            // 2. Start listener
            listener.start();
            System.out.println("Multicast Listener is running on " + listener.getConfig().getGroupAddress()
                    + ":" + listener.getConfig().getPort()
                    + " (Active Interface: " + (listener.getActiveInterface() != null ? listener.getActiveInterface().getDisplayName() : "Default") + ")");

            Thread.sleep(300);

            // 3. Publish demo announcements
            System.out.println("\n[Publish 1] Token Called Announcement...");
            publisher.publishTokenCalled("REGISTRATION", "A014", "COUNTER-1");

            System.out.println("[Publish 2] Queue Metrics Announcement...");
            publisher.publishQueueAnnouncement("REGISTRATION", 8, "A014", "Estimated wait time is 15 minutes");

            System.out.println("[Publish 3] Counter Assigned Announcement...");
            publisher.publishCounterAssigned("BILLING", "COUNTER-2", "Nimal Perera");

            System.out.println("[Publish 4] Token Served Announcement...");
            publisher.publishTokenServed("REGISTRATION", "A014", "COUNTER-1");

            System.out.println("[Publish 5] Token Skipped Announcement...");
            publisher.publishTokenSkipped("REGISTRATION", "A015", "COUNTER-1", "CUSTOMER_NO_SHOW");

            boolean completed = latch.await(3, TimeUnit.SECONDS);
            if (completed) {
                System.out.println("\n>>> SUCCESS: All 5 multicast announcements received successfully!");
            } else {
                System.out.println("\n>>> Received " + (5 - latch.getCount()) + " of 5 announcements.");
            }

        } catch (Exception e) {
            System.err.println("Error running Multicast Demo: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
