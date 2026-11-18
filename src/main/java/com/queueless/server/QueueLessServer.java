package com.queueless.server;

/**
 * Entry point for the QueueLess Central Server application.
 * <p>
 * This server will manage virtual queues, generate tokens, handle multiple concurrent
 * client connections via Java NIO, respond to UDP broadcast discovery requests,
 * and publish real-time queue announcements over UDP multicast.
 * </p>
 */
public class QueueLessServer {

    /**
     * Launches the QueueLess Central Server application.
     *
     * @param args command-line arguments (not currently used)
     */
    public static void main(String[] args) {
        System.out.println("QueueLess Central Server initialized. Ready to configure queue management and network services.");
    }
}
