package com.queueless.server;

import com.queueless.network.discovery.DiscoveryServer;
import com.queueless.network.multicast.MulticastConfig;
import com.queueless.network.multicast.MulticastManager;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Entry point for the QueueLess Central Server application.
 *
 * <h2>Startup sequence</h2>
 * <ol>
 *   <li>Starts the <strong>UDP Broadcast discovery responder</strong> ({@link DiscoveryServer})
 *       on a background daemon thread so that customer and staff clients can locate this
 *       server on the LAN without a hardcoded IP address.</li>
 *   <li>Starts the <strong>UDP Multicast announcer</strong> ({@link MulticastManager}) so that
 *       token-called notifications are broadcast to subscribed customer clients when staff
 *       calls a token.</li>
 *   <li>Starts the <strong>Java NIO TCP server</strong> ({@link NioServer}) on the main thread.
 *       This call blocks until the server is stopped.</li>
 * </ol>
 *
 * <h2>Configuration</h2>
 * <ul>
 *   <li>TCP port: {@value NioServer#DEFAULT_TCP_PORT} (team-agreed default)</li>
 *   <li>UDP discovery port: {@value com.queueless.network.discovery.DiscoveryConfig#DEFAULT_DISCOVERY_PORT}</li>
 *   <li>UDP multicast group: {@value MulticastConfig#DEFAULT_MULTICAST_GROUP} port
 *       {@value MulticastConfig#DEFAULT_MULTICAST_PORT}</li>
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

        // ── Start UDP Broadcast discovery responder (Umesha's module) ───────────
        DiscoveryServer discoveryServer = new DiscoveryServer(NioServer.DEFAULT_TCP_PORT, "QueueLessCentralServer");
        try {
            discoveryServer.start();
            LOGGER.info("UDP discovery responder started on port " + discoveryServer.getBoundPort());
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "UDP discovery responder failed to start — automatic discovery disabled", e);
        }

        // ── Start UDP Multicast announcer (Dehami's module) ─────────────────────
        MulticastManager multicastManager = MulticastManager.getInstance();
        try {
            multicastManager.start();
            LOGGER.info("UDP multicast announcer started on "
                    + multicastManager.getGroupAddress() + ":" + multicastManager.getPort());
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Multicast announcer failed to start — announcements disabled", e);
        }

        // ── Start Java NIO TCP server (blocks until stop() is called) ───────────
        NioServer server = new NioServer();

        // Graceful shutdown on Ctrl+C or JVM exit
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOGGER.info("Shutdown signal received — stopping servers...");
            if (discoveryServer.isRunning()) {
                discoveryServer.stop();
                LOGGER.info("UDP discovery responder stopped.");
            }
            if (multicastManager.isRunning()) {
                multicastManager.stop();
                LOGGER.info("UDP multicast announcer stopped.");
            }
            server.stop();
        }, "shutdown-hook"));

        try {
            server.start(); // blocks here
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "NIO server encountered a fatal error", e);
            if (discoveryServer.isRunning()) {
                discoveryServer.stop();
            }
            if (multicastManager.isRunning()) {
                multicastManager.stop();
            }
            System.exit(1);
        }
    }
}
