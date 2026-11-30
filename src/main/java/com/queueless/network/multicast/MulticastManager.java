package com.queueless.network.multicast;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.StandardSocketOptions;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Server-side UDP Multicast publisher for broadcasting real-time queue announcements
 * (such as {@link AnnouncementMessage.AnnouncementType#TOKEN_CALLED} and
 * {@link AnnouncementMessage.AnnouncementType#COUNTER_ASSIGNED}) to subscribed clients.
 *
 * <p>Designed to be fast, non-blocking, and fault-tolerant so that calling
 * {@link #announce(String, String, String)} from the NIO server never blocks or crashes
 * the selector event loop.</p>
 */
public class MulticastManager implements AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger(MulticastManager.class.getName());

    private static final MulticastManager INSTANCE = new MulticastManager();

    private final String groupAddress;
    private final InetAddress groupInetAddress;
    private final int port;
    private final NetworkInterface configuredInterface;

    private MulticastSocket socket;
    private NetworkInterface activeInterface;
    private volatile boolean running = false;

    private final AtomicInteger publishedCount = new AtomicInteger(0);
    private final AtomicInteger failedSendCount = new AtomicInteger(0);

    /**
     * Returns the shared singleton {@code MulticastManager} configured with the team-agreed
     * default group ({@value MulticastConfig#DEFAULT_MULTICAST_GROUP}) and port
     * ({@value MulticastConfig#DEFAULT_MULTICAST_PORT}).
     *
     * @return singleton {@link MulticastManager} instance
     */
    public static MulticastManager getInstance() {
        return INSTANCE;
    }

    /**
     * Creates a {@code MulticastManager} using default multicast group ({@code 230.0.0.1})
     * and UDP port ({@code 8889}).
     */
    public MulticastManager() {
        this(MulticastConfig.DEFAULT_MULTICAST_GROUP, MulticastConfig.DEFAULT_MULTICAST_PORT, null);
    }

    /**
     * Creates a {@code MulticastManager} for a custom multicast group and port.
     *
     * @param groupAddress multicast group IPv4 address (224.0.0.0–239.255.255.255)
     * @param port         UDP multicast port (1–65535)
     */
    public MulticastManager(String groupAddress, int port) {
        this(groupAddress, port, null);
    }

    /**
     * Creates a {@code MulticastManager} with explicit multicast group, port, and network interface.
     *
     * @param groupAddress     multicast group IPv4 address
     * @param port             UDP multicast port (1–65535)
     * @param networkInterface explicit network interface to transmit on, or {@code null} for auto-resolution
     */
    public MulticastManager(String groupAddress, int port, NetworkInterface networkInterface) {
        this.groupInetAddress = MulticastConfig.validateMulticastGroup(groupAddress);
        this.groupAddress = groupAddress.trim();
        this.port = MulticastConfig.validatePort(port);
        if (networkInterface != null) {
            MulticastConfig.validateNetworkInterface(networkInterface);
        }
        this.configuredInterface = networkInterface;
    }

    /**
     * Initializes the underlying {@link MulticastSocket} and prepares the publisher for sending
     * announcements.
     *
     * @throws IllegalStateException if the publisher is already running or socket initialization fails
     */
    public synchronized void start() {
        if (running) {
            throw new IllegalStateException("MulticastManager is already running for " + groupAddress + ":" + port);
        }

        MulticastSocket candidate = null;
        try {
            this.activeInterface = configuredInterface != null
                    ? configuredInterface
                    : MulticastConfig.resolveDefaultNetworkInterface();
            MulticastConfig.validateNetworkInterface(this.activeInterface);

            candidate = new MulticastSocket();
            candidate.setTimeToLive(MulticastConfig.DEFAULT_TTL);
            candidate.setOption(StandardSocketOptions.IP_MULTICAST_IF, this.activeInterface);
            candidate.setOption(StandardSocketOptions.IP_MULTICAST_LOOP, true);

            this.socket = candidate;
            this.running = true;
            LOGGER.info("[MulticastManager] Started publisher for group " + groupAddress + ":" + port
                    + " on interface " + activeInterface.getName());
        } catch (Exception e) {
            if (candidate != null && !candidate.isClosed()) {
                candidate.close();
            }
            this.socket = null;
            this.running = false;
            throw new IllegalStateException(
                    "Failed to start MulticastManager for " + groupAddress + ":" + port + ": " + e.getMessage(), e);
        }
    }

    /**
     * Publishes a {@link AnnouncementMessage.AnnouncementType#TOKEN_CALLED} announcement datagram.
     *
     * <p>If the publisher is not running or a socket error occurs, the error is logged and
     * {@code false} is returned without throwing an exception onto the caller's thread.</p>
     *
     * @param tokenNumber called virtual token number (e.g., {@code "A025"})
     * @param serviceId   service queue identifier (e.g., {@code "REGISTRATION"})
     * @param counterId   staff counter identifier (e.g., {@code "COUNTER_2"})
     * @return {@code true} if the datagram was transmitted, {@code false} otherwise
     */
    public boolean announce(String tokenNumber, String serviceId, String counterId) {
        return publish(AnnouncementMessage.tokenCalled(tokenNumber, serviceId, counterId));
    }

    /**
     * Publishes a {@link AnnouncementMessage.AnnouncementType#COUNTER_ASSIGNED} announcement datagram.
     *
     * @param tokenNumber assigned virtual token number
     * @param serviceId   service queue identifier
     * @param counterId   staff counter identifier
     * @return {@code true} if the datagram was transmitted, {@code false} otherwise
     */
    public boolean announceCounterAssigned(String tokenNumber, String serviceId, String counterId) {
        return publish(AnnouncementMessage.counterAssigned(tokenNumber, serviceId, counterId));
    }

    /**
     * Serializes and transmits an {@link AnnouncementMessage} as a UTF-8 UDP multicast datagram.
     *
     * @param message announcement message to broadcast
     * @return {@code true} if sent successfully, {@code false} if not running or an I/O error occurred
     * @throws IllegalArgumentException if {@code message} is null or exceeds {@link MulticastConfig#MAX_DATAGRAM_SIZE}
     */
    public synchronized boolean publish(AnnouncementMessage message) {
        Objects.requireNonNull(message, "AnnouncementMessage cannot be null");

        byte[] payloadBytes = message.toJson().getBytes(MulticastConfig.CHARSET);
        if (payloadBytes.length > MulticastConfig.MAX_DATAGRAM_SIZE) {
            throw new IllegalArgumentException(
                    "Serialized announcement exceeds maximum datagram size of " + MulticastConfig.MAX_DATAGRAM_SIZE + " bytes");
        }

        if (!isRunning()) {
            failedSendCount.incrementAndGet();
            LOGGER.fine("[MulticastManager] Cannot publish announcement — publisher is not running");
            return false;
        }

        try {
            DatagramPacket packet = new DatagramPacket(payloadBytes, payloadBytes.length, groupInetAddress, port);
            socket.send(packet);
            publishedCount.incrementAndGet();
            return true;
        } catch (IOException e) {
            failedSendCount.incrementAndGet();
            LOGGER.log(Level.WARNING, "[MulticastManager] Failed to send multicast announcement: " + e.getMessage(), e);
            return false;
        }
    }

    /**
     * Sends raw bytes directly to the configured multicast group and port (intended for testing
     * listener resilience against malformed or oversized packets).
     *
     * @param rawBytes raw byte array to transmit
     * @throws IOException if the underlying socket fails to send
     */
    synchronized void sendRawBytes(byte[] rawBytes) throws IOException {
        if (!isRunning()) {
            throw new IllegalStateException("MulticastManager is not running");
        }
        DatagramPacket packet = new DatagramPacket(rawBytes, rawBytes.length, groupInetAddress, port);
        socket.send(packet);
    }

    /**
     * Stops the publisher and releases the underlying {@link MulticastSocket}.
     * Safe to invoke multiple times.
     */
    public synchronized void stop() {
        if (!running && socket == null) {
            return;
        }
        running = false;
        if (socket != null && !socket.isClosed()) {
            socket.close();
        }
        socket = null;
        LOGGER.info("[MulticastManager] Publisher stopped for group " + groupAddress + ":" + port);
    }

    @Override
    public void close() {
        stop();
    }

    public boolean isRunning() {
        return running && socket != null && !socket.isClosed();
    }

    public String getGroupAddress() {
        return groupAddress;
    }

    public int getPort() {
        return port;
    }

    public NetworkInterface getActiveInterface() {
        return activeInterface;
    }

    public int getPublishedCount() {
        return publishedCount.get();
    }

    public int getFailedSendCount() {
        return failedSendCount.get();
    }
}
