package com.queueless.network.discovery;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketException;

/**
 * Server-side UDP broadcast discovery listener for the QueueLess system.
 * <p>
 * Listens on a dedicated UDP discovery port for incoming {@code DISCOVERY_REQUEST} broadcast
 * packets from clients, validates them against {@link DiscoveryConfig}, and responds with a
 * direct unicast {@code DISCOVERY_RESPONSE} packet containing the central server's actual
 * TCP listening port.
 * </p>
 * <p>
 * This class runs on its own background daemon thread to ensure it never blocks or contends
 * with Tharusha's Java NIO selector thread.
 * </p>
 */
public class DiscoveryServer implements Runnable, AutoCloseable {

    private final int discoveryPort;
    private final int actualTcpPort;
    private final String serverName;
    private final String advertisedAddress;

    private DatagramSocket socket;
    private Thread workerThread;
    private volatile boolean running = false;

    /**
     * Creates a DiscoveryServer advertising the specified actual TCP listening port,
     * using the default discovery port ({@value DiscoveryConfig#DEFAULT_DISCOVERY_PORT})
     * and default server name ({@value DiscoveryConfig#DEFAULT_SERVER_NAME}).
     *
     * @param actualTcpPort the actual TCP port on which the central NIO server is accepting connections
     */
    public DiscoveryServer(int actualTcpPort) {
        this(DiscoveryConfig.DEFAULT_DISCOVERY_PORT, actualTcpPort, DiscoveryConfig.DEFAULT_SERVER_NAME, null);
    }

    /**
     * Creates a DiscoveryServer with a custom server name and actual TCP listening port,
     * using the default discovery port ({@value DiscoveryConfig#DEFAULT_DISCOVERY_PORT}).
     *
     * @param actualTcpPort the actual TCP port on which the central NIO server is accepting connections
     * @param serverName    human-readable server name
     */
    public DiscoveryServer(int actualTcpPort, String serverName) {
        this(DiscoveryConfig.DEFAULT_DISCOVERY_PORT, actualTcpPort, serverName, null);
    }

    /**
     * Creates a DiscoveryServer with a custom discovery port, actual TCP listening port, and server name.
     *
     * @param discoveryPort UDP port on which to listen for discovery broadcasts (e.g. 8888, or 0 for ephemeral)
     * @param actualTcpPort the actual TCP port on which the central NIO server is accepting connections
     * @param serverName    human-readable server name
     */
    public DiscoveryServer(int discoveryPort, int actualTcpPort, String serverName) {
        this(discoveryPort, actualTcpPort, serverName, null);
    }

    /**
     * Creates a DiscoveryServer with full configuration options including an explicitly advertised address.
     *
     * @param discoveryPort     UDP port on which to listen for discovery broadcasts (use 0 for dynamic ephemeral port)
     * @param actualTcpPort     the actual TCP port on which the central NIO server is accepting connections
     * @param serverName        human-readable server name (defaults to {@value DiscoveryConfig#DEFAULT_SERVER_NAME} if blank)
     * @param advertisedAddress optional explicit IP or hostname to advertise (nullable)
     */
    public DiscoveryServer(int discoveryPort, int actualTcpPort, String serverName, String advertisedAddress) {
        if (discoveryPort < 0 || discoveryPort > 65535) {
            throw new IllegalArgumentException("Discovery port must be between 0 and 65535, but was: " + discoveryPort);
        }
        this.discoveryPort = discoveryPort;
        this.actualTcpPort = DiscoveryConfig.validatePort(actualTcpPort);
        this.serverName = (serverName == null || serverName.isBlank()) ? DiscoveryConfig.DEFAULT_SERVER_NAME : serverName.trim();
        this.advertisedAddress = (advertisedAddress != null && !advertisedAddress.isBlank()) ? advertisedAddress.trim() : null;
    }

    /**
     * Starts the discovery listener on a background daemon thread.
     *
     * @throws IllegalStateException if the server is already running, or if socket binding fails
     */
    public synchronized void start() {
        if (running) {
            throw new IllegalStateException("DiscoveryServer is already running on UDP port " + getBoundPort());
        }

        // Guard against restart while a previous worker thread is still shutting down.
        if (workerThread != null && workerThread.isAlive()) {
            try {
                workerThread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (workerThread.isAlive()) {
                throw new IllegalStateException(
                        "Cannot start DiscoveryServer: previous listener thread is still running");
            }
        }

        try {
            socket = new DatagramSocket(null);
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(discoveryPort));
            running = true;

            workerThread = new Thread(this, "DiscoveryServer-Listener-" + socket.getLocalPort());
            workerThread.setDaemon(true);
            workerThread.start();
        } catch (IOException e) {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
            running = false;
            throw new IllegalStateException("Failed to bind UDP DiscoveryServer to port " + discoveryPort, e);
        }
    }

    /**
     * Signals the listener loop to stop and closes the underlying {@link DatagramSocket}.
     * Safe to call multiple times.
     */
    public synchronized void stop() {
        if (!running) {
            return;
        }
        running = false;

        if (socket != null && !socket.isClosed()) {
            socket.close();
        }

        if (workerThread != null && workerThread.isAlive()) {
            workerThread.interrupt();
            try {
                workerThread.join(1000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Returns whether the discovery listener is currently running and listening for datagrams.
     *
     * @return {@code true} if running, {@code false} otherwise
     */
    public boolean isRunning() {
        return running && socket != null && !socket.isClosed();
    }

    /**
     * Returns the actual bound UDP port. If initialized with port {@code 0}, returns the assigned ephemeral port.
     *
     * @return the bound UDP port, or configured discovery port if not yet bound
     */
    public int getBoundPort() {
        if (socket != null && socket.isBound()) {
            return socket.getLocalPort();
        }
        return discoveryPort;
    }

    /**
     * Returns the configured actual TCP port being advertised.
     *
     * @return the actual TCP listening port
     */
    public int getActualTcpPort() {
        return actualTcpPort;
    }

    /**
     * Returns the server name.
     *
     * @return the server name
     */
    public String getServerName() {
        return serverName;
    }

    /**
     * Returns the advertised IP/hostname, or {@code null} if using packet source IP.
     *
     * @return the advertised address, or null
     */
    public String getAdvertisedAddress() {
        return advertisedAddress;
    }

    @Override
    public void run() {
        // Allocate buffer one byte larger than the protocol maximum so we can
        // detect (and reject) oversized datagrams that were silently truncated.
        byte[] receiveBuffer = new byte[DiscoveryConfig.MAX_DATAGRAM_SIZE + 1];

        while (running) {
            try {
                DatagramPacket packet = new DatagramPacket(receiveBuffer, receiveBuffer.length);
                socket.receive(packet);

                // Reject packets that exceed the protocol maximum datagram size.
                // A datagram filling the entire oversized buffer was likely truncated.
                if (packet.getLength() > DiscoveryConfig.MAX_DATAGRAM_SIZE) {
                    continue;
                }

                String message = new String(
                        packet.getData(),
                        packet.getOffset(),
                        packet.getLength(),
                        DiscoveryConfig.CHARSET
                ).trim();

                // Validate request; ignore invalid or foreign packets safely
                if (!DiscoveryConfig.isValidRequest(message)) {
                    continue;
                }

                // Build compliant unicast JSON response
                String responsePayload = DiscoveryConfig.buildResponsePayload(serverName, actualTcpPort, advertisedAddress);
                byte[] responseBytes = responsePayload.getBytes(DiscoveryConfig.CHARSET);

                DatagramPacket responsePacket = new DatagramPacket(
                        responseBytes,
                        responseBytes.length,
                        packet.getAddress(),
                        packet.getPort()
                );

                socket.send(responsePacket);

            } catch (SocketException e) {
                // Expected when socket is closed during stop(); the volatile
                // running flag is the canonical shutdown signal.
                if (!running) {
                    break;
                }
            } catch (IOException ignored) {
                // Ignore transient packet read/send error and keep listening
            }
        }
    }

    @Override
    public void close() {
        stop();
    }
}
