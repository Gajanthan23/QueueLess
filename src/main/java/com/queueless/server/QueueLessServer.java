package com.queueless.server;

import com.queueless.network.discovery.DiscoveryConfig;
import com.queueless.network.discovery.DiscoveryServer;
import com.queueless.network.multicast.MulticastConfig;
import com.queueless.network.multicast.MulticastManager;

import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Entry point and lifecycle coordinator for the QueueLess Central Server application.
 *
 * <h2>Startup sequence</h2>
 * <ol>
 *   <li>Binds the <strong>Java NIO TCP server</strong> ({@link NioServer}) and retrieves its
 *       <strong>actual bound TCP port</strong> ({@link NioServer#getBoundPort()}).</li>
 *   <li>Starts a single <strong>UDP Broadcast discovery responder</strong> ({@link DiscoveryServer})
 *       advertising that exact bound TCP port on a background daemon thread so customer and staff
 *       clients can locate this server on the LAN without a hardcoded IP address.</li>
 *   <li>Starts the <strong>UDP Multicast announcer</strong> ({@link MulticastManager}) so that
 *       token-called notifications are broadcast to subscribed customer clients when staff
 *       calls a token.</li>
 *   <li>Enters the blocking NIO selector event loop until {@link #stop()} is called.</li>
 * </ol>
 *
 * <h2>Configuration</h2>
 * <ul>
 *   <li>TCP port: {@value NioServer#DEFAULT_TCP_PORT} (configurable via constructor or {@code --tcp-port})</li>
 *   <li>UDP discovery port: {@value DiscoveryConfig#DEFAULT_DISCOVERY_PORT} (configurable via constructor or {@code --discovery-port})</li>
 *   <li>UDP multicast group: {@value MulticastConfig#DEFAULT_MULTICAST_GROUP} port
 *       {@value MulticastConfig#DEFAULT_MULTICAST_PORT}</li>
 * </ul>
 *
 * @author Tharusha – Java NIO Central Server
 * @author Umesha – UDP Broadcast Discovery Integration
 */
public class QueueLessServer implements AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger(QueueLessServer.class.getName());

    private final int configuredTcpPort;
    private final int configuredDiscoveryPort;
    private final String serverName;

    private NioServer nioServer;
    private DiscoveryServer discoveryServer;
    private volatile boolean started = false;

    /**
     * Creates a {@code QueueLessServer} with default TCP port ({@value NioServer#DEFAULT_TCP_PORT})
     * and default UDP discovery port ({@value DiscoveryConfig#DEFAULT_DISCOVERY_PORT}).
     */
    public QueueLessServer() {
        this(NioServer.DEFAULT_TCP_PORT, DiscoveryConfig.DEFAULT_DISCOVERY_PORT, DiscoveryConfig.DEFAULT_SERVER_NAME);
    }

    /**
     * Creates a {@code QueueLessServer} with custom TCP and UDP discovery ports.
     *
     * @param tcpPort       TCP port for {@link NioServer} (1–65535)
     * @param discoveryPort UDP discovery port for {@link DiscoveryServer} (0–65535; 0 for ephemeral)
     */
    public QueueLessServer(int tcpPort, int discoveryPort) {
        this(tcpPort, discoveryPort, DiscoveryConfig.DEFAULT_SERVER_NAME);
    }

    /**
     * Creates a {@code QueueLessServer} with custom TCP port, UDP discovery port, and server name.
     *
     * @param tcpPort       TCP port for {@link NioServer} (1–65535)
     * @param discoveryPort UDP discovery port for {@link DiscoveryServer} (0–65535)
     * @param serverName    human-readable server identifier advertised over UDP discovery
     */
    public QueueLessServer(int tcpPort, int discoveryPort, String serverName) {
        this.configuredTcpPort = DiscoveryConfig.validatePort(tcpPort);
        if (discoveryPort < 0 || discoveryPort > 65535) {
            throw new IllegalArgumentException("Discovery port must be between 0 and 65535, got: " + discoveryPort);
        }
        this.configuredDiscoveryPort = discoveryPort;
        this.serverName = (serverName == null || serverName.isBlank())
                ? DiscoveryConfig.DEFAULT_SERVER_NAME
                : serverName.trim();
    }

    /**
     * Binds the NIO server, starts the UDP discovery responder advertising the actual bound TCP port,
     * starts the UDP multicast announcer, and enters the blocking NIO event loop.
     *
     * @throws IllegalStateException if this server instance is already running
     * @throws IOException           if the NIO TCP server fails to bind or run
     */
    public void start() throws IOException {
        synchronized (this) {
            if (started) {
                throw new IllegalStateException("QueueLessServer is already started");
            }
            started = true;

            // 1. Initialize and bind NioServer first so we advertise its actual bound TCP port.
            //    If binding fails (e.g. port already in use) release everything so start() can be retried.
            int actualBoundTcpPort;
            try {
                nioServer = new NioServer(configuredTcpPort);
                actualBoundTcpPort = nioServer.bind();
            } catch (IOException | RuntimeException e) {
                stop();
                throw e;
            }

            // 2. Start single UDP Broadcast discovery responder (avoid duplicate responders)
            if (discoveryServer == null || !discoveryServer.isRunning()) {
                discoveryServer = new DiscoveryServer(configuredDiscoveryPort, actualBoundTcpPort, serverName);
                try {
                    discoveryServer.start();
                    LOGGER.info("UDP discovery responder started on UDP port " + discoveryServer.getBoundPort()
                            + " advertising TCP port " + discoveryServer.getActualTcpPort());
                } catch (Exception e) {
                    LOGGER.log(Level.WARNING, "UDP discovery responder failed to start — automatic discovery disabled", e);
                }
            }

            // 3. Start UDP Multicast announcer if not already running
            MulticastManager multicastManager = MulticastManager.getInstance();
            if (!multicastManager.isRunning()) {
                try {
                    multicastManager.start();
                    LOGGER.info("UDP multicast announcer started on "
                            + multicastManager.getGroupAddress() + ":" + multicastManager.getPort());
                } catch (Exception e) {
                    LOGGER.log(Level.WARNING, "Multicast announcer failed to start — announcements disabled", e);
                }
            }
        }

        try {
            // 4. Enter blocking NIO event loop outside synchronized monitor so stop() can run
            nioServer.start();
        } finally {
            stop();
        }
    }

    /**
     * Gracefully stops the UDP discovery responder, UDP multicast announcer, and Java NIO TCP server.
     * Safe to invoke multiple times.
     */
    public synchronized void stop() {
        if (!started && nioServer == null && discoveryServer == null) {
            return;
        }
        started = false;

        if (discoveryServer != null && discoveryServer.isRunning()) {
            discoveryServer.stop();
            LOGGER.info("UDP discovery responder stopped.");
        }

        MulticastManager multicastManager = MulticastManager.getInstance();
        if (multicastManager.isRunning()) {
            multicastManager.stop();
            LOGGER.info("UDP multicast announcer stopped.");
        }

        if (nioServer != null) {
            nioServer.stop();
        }
    }

    @Override
    public void close() {
        stop();
    }

    public boolean isRunning() {
        return started && nioServer != null && nioServer.isRunning();
    }

    public int getActualTcpPort() {
        return nioServer != null ? nioServer.getBoundPort() : configuredTcpPort;
    }

    public int getActualDiscoveryPort() {
        return discoveryServer != null ? discoveryServer.getBoundPort() : configuredDiscoveryPort;
    }

    public NioServer getNioServer() {
        return nioServer;
    }

    public DiscoveryServer getDiscoveryServer() {
        return discoveryServer;
    }

    /**
     * Launches the QueueLess Central Server.
     *
     * @param args optional command-line arguments ({@code --tcp-port <port>}, {@code --discovery-port <port>})
     */
    public static void main(String[] args) {
        System.out.println("QueueLess Central Server initialized. Ready to configure queue management and network services.");
        LOGGER.info("=== QueueLess Central Server Starting ===");

        int tcpPort = NioServer.DEFAULT_TCP_PORT;
        int discoveryPort = DiscoveryConfig.DEFAULT_DISCOVERY_PORT;

        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                if ("--tcp-port".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                    tcpPort = Integer.parseInt(args[++i]);
                } else if ("--discovery-port".equalsIgnoreCase(args[i]) && i + 1 < args.length) {
                    discoveryPort = Integer.parseInt(args[++i]);
                }
            }
        }

        QueueLessServer server = new QueueLessServer(tcpPort, discoveryPort);

        // Graceful shutdown on Ctrl+C or JVM exit
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOGGER.info("Shutdown signal received — stopping QueueLessServer...");
            server.stop();
        }, "shutdown-hook"));

        try {
            server.start(); // blocks here
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "QueueLessServer encountered a fatal error", e);
            server.stop();
            System.exit(1);
        }
    }
}
