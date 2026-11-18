package com.queueless.server;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Entry point for the QueueLess Central Server application.
 *
 * <h2>Startup sequence</h2>
 * <ol>
 *   <li>Starts a <strong>UDP Broadcast discovery responder</strong> on a background daemon thread
 *       so that customer and staff clients can locate this server on the LAN without a
 *       hardcoded IP address.
 *       <br><em>(TODO Umesha – wire {@code DiscoveryServer} here once merged)</em></li>
 *   <li>Starts the <strong>UDP Multicast announcer</strong> so that token-called notifications
 *       can be broadcast to subscribed customer clients when staff calls a token.
 *       <br><em>(TODO Dehami – wire {@code MulticastManager} here once merged)</em></li>
 *   <li>Starts the <strong>Java NIO TCP server</strong> ({@link NioServer}) on the main thread.
 *       This call blocks until the server is stopped.</li>
 * </ol>
 *
 * <h2>Configuration</h2>
 * <ul>
 *   <li>TCP port: {@value NioServer#DEFAULT_TCP_PORT} (team-agreed default)</li>
 *   <li>UDP discovery port: 9191 (Umesha's module — configure there)</li>
 *   <li>UDP multicast group: 239.1.1.1 port 9292 (Dehami's module — configure there)</li>
 * </ul>
 *
 * @author Tharusha – Java NIO Central Server
 */
public class QueueLessServer {

    private static final Logger LOGGER = Logger.getLogger(QueueLessServer.class.getName());

    /**
     * Launches the QueueLess Central Server.
     *
     * @param args command-line arguments (unused; port is configured via {@link NioServer#DEFAULT_TCP_PORT})
     */
    public static void main(String[] args) {
        LOGGER.info("=== QueueLess Central Server Starting ===");

        // ── TODO (Umesha): Start UDP Broadcast discovery responder ──────────────
        // Thread discoveryThread = new Thread(new DiscoveryServer(NioServer.DEFAULT_TCP_PORT), "udp-discovery");
        // discoveryThread.setDaemon(true);
        // discoveryThread.start();
        // LOGGER.info("UDP discovery responder started (Umesha's module).");

        // ── TODO (Dehami): Start UDP Multicast announcer ────────────────────────
        // try {
        //     MulticastManager.getInstance().start();
        //     LOGGER.info("UDP multicast announcer started (Dehami's module).");
        // } catch (Exception e) {
        //     LOGGER.log(Level.WARNING, "Multicast announcer failed to start — announcements disabled", e);
        // }

        // ── Start Java NIO TCP server (blocks until stop() is called) ───────────
        NioServer server = new NioServer();

        // Graceful shutdown on Ctrl+C or JVM exit
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOGGER.info("Shutdown signal received — stopping NIO server...");
            server.stop();
        }, "shutdown-hook"));

        try {
            server.start(); // blocks here
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "NIO server encountered a fatal error", e);
            System.exit(1);
        }
    }
}

