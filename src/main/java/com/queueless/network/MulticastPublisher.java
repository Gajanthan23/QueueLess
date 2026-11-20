package com.queueless.network;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * UDP Multicast Publisher for distributing queue announcements in real-time.
 * <p>
 * Invoked by server-side event handlers (e.g. when staff calls the next token, when counters
 * are assigned, or when queue metrics change) to broadcast {@link AnnouncementMessage} payloads
 * to the configured Class D multicast group address.
 * </p>
 */
public class MulticastPublisher implements AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger(MulticastPublisher.class.getName());

    private final MulticastConfig config;
    private final InetAddress groupInetAddress;
    private final DatagramSocket socket;
    private volatile boolean closed = false;

    /**
     * Creates a {@link MulticastPublisher} with default group address ({@code 230.0.0.1}) and port ({@code 4446}).
     *
     * @throws IOException if network socket creation or address resolution fails
     */
    public MulticastPublisher() throws IOException {
        this(new MulticastConfig());
    }

    /**
     * Creates a {@link MulticastPublisher} with specified group address and port.
     *
     * @param groupAddress multicast group IP address (224.0.0.0 - 239.255.255.255)
     * @param port         multicast UDP port number
     * @throws IOException if network socket creation or address resolution fails
     */
    public MulticastPublisher(String groupAddress, int port) throws IOException {
        this(new MulticastConfig(groupAddress, port));
    }

    /**
     * Creates a {@link MulticastPublisher} using the provided {@link MulticastConfig}.
     *
     * @param config multicast network configuration
     * @throws IOException if network socket creation or address resolution fails
     */
    public MulticastPublisher(MulticastConfig config) throws IOException {
        this.config = Objects.requireNonNull(config, "MulticastConfig cannot be null");
        this.groupInetAddress = InetAddress.getByName(config.getGroupAddress());
        this.socket = createSocket();
        LOGGER.info(() -> "MulticastPublisher initialized for " + config.getGroupAddress() + ":" + config.getPort());
    }

    /**
     * Factory hook to instantiate and configure the underlying datagram socket.
     *
     * @return configured datagram socket
     * @throws IOException if socket creation or interface selection fails
     */
    protected DatagramSocket createSocket() throws IOException {
        MulticastSocket ms = new MulticastSocket();
        ms.setReuseAddress(true);
        try {
            ms.setLoopbackMode(false); // false enables local loopback of multicast packets
        } catch (SocketException ignored) {
        }
        try {
            ms.setTimeToLive(config.getTimeToLive());
        } catch (IOException ignored) {
        }
        List<NetworkInterface> candidates = MulticastListener.getCandidateMulticastInterfaces();
        if (!candidates.isEmpty()) {
            try {
                ms.setNetworkInterface(candidates.get(0));
            } catch (SocketException ignored) {
            }
        }
        return ms;
    }

    /**
     * Publishes an {@link AnnouncementMessage} to the configured multicast group.
     *
     * @param message announcement message to distribute
     * @throws IOException if the publisher is closed or a network transmission error occurs
     */
    public synchronized void publish(AnnouncementMessage message) throws IOException {
        Objects.requireNonNull(message, "AnnouncementMessage cannot be null");
        if (closed) {
            throw new IOException("Cannot publish message: MulticastPublisher has been closed");
        }

        byte[] payloadBytes = message.toBytes();
        if (payloadBytes.length > MulticastConfig.MAX_PACKET_SIZE) {
            throw new IllegalArgumentException("Announcement payload size (" + payloadBytes.length
                    + " bytes) exceeds maximum datagram size of " + MulticastConfig.MAX_PACKET_SIZE + " bytes");
        }

        DatagramPacket packet = new DatagramPacket(
                payloadBytes,
                payloadBytes.length,
                groupInetAddress,
                config.getPort()
        );

        socket.send(packet);
        LOGGER.fine(() -> "Published announcement [" + message.getType() + "] ID: " + message.getAnnouncementId());
    }

    // ================= Convenience Publishing Methods =================

    /**
     * Broadcasts a token-called notification when staff calls the next customer token to a counter.
     *
     * @param serviceId   service queue identifier (e.g. "REGISTRATION")
     * @param tokenNumber called virtual token number (e.g. "A015")
     * @param counterId   assigned service counter (e.g. "COUNTER-2")
     * @return the published {@link AnnouncementMessage}
     * @throws IOException if transmission fails
     */
    public AnnouncementMessage publishTokenCalled(String serviceId, String tokenNumber, String counterId) throws IOException {
        AnnouncementMessage message = AnnouncementMessage.tokenCalled(serviceId, tokenNumber, counterId);
        publish(message);
        return message;
    }

    /**
     * Broadcasts a token-called notification with custom announcement text.
     *
     * @param serviceId     service queue identifier
     * @param tokenNumber   called virtual token number
     * @param counterId     assigned service counter
     * @param customMessage custom announcement text
     * @return the published {@link AnnouncementMessage}
     * @throws IOException if transmission fails
     */
    public AnnouncementMessage publishTokenCalled(String serviceId, String tokenNumber, String counterId, String customMessage) throws IOException {
        AnnouncementMessage message = AnnouncementMessage.tokenCalled(serviceId, tokenNumber, counterId, customMessage);
        publish(message);
        return message;
    }

    /**
     * Broadcasts a counter assignment or counter status update.
     *
     * @param serviceId service queue identifier
     * @param counterId service counter identifier
     * @param staffName staff member assigned
     * @return the published {@link AnnouncementMessage}
     * @throws IOException if transmission fails
     */
    public AnnouncementMessage publishCounterAssigned(String serviceId, String counterId, String staffName) throws IOException {
        AnnouncementMessage message = AnnouncementMessage.counterAssigned(serviceId, counterId, staffName);
        publish(message);
        return message;
    }

    /**
     * Broadcasts queue metrics and waiting status to waiting customers and displays.
     *
     * @param serviceId    service queue identifier
     * @param waitingCount current number of customers in line
     * @param currentToken currently serving token number
     * @param summaryText  human-readable status note
     * @return the published {@link AnnouncementMessage}
     * @throws IOException if transmission fails
     */
    public AnnouncementMessage publishQueueAnnouncement(String serviceId, int waitingCount, String currentToken, String summaryText) throws IOException {
        AnnouncementMessage message = AnnouncementMessage.queueAnnouncement(serviceId, waitingCount, currentToken, summaryText);
        publish(message);
        return message;
    }

    /**
     * Broadcasts a token served notification when service at a counter is finished.
     *
     * @param serviceId   service queue identifier
     * @param tokenNumber completed virtual token number
     * @param counterId   counter identifier
     * @return the published {@link AnnouncementMessage}
     * @throws IOException if transmission fails
     */
    public AnnouncementMessage publishTokenServed(String serviceId, String tokenNumber, String counterId) throws IOException {
        AnnouncementMessage message = AnnouncementMessage.tokenServed(serviceId, tokenNumber, counterId);
        publish(message);
        return message;
    }

    /**
     * Broadcasts a token skipped notification when a customer does not appear.
     *
     * @param serviceId   service queue identifier
     * @param tokenNumber skipped virtual token number
     * @param counterId   counter identifier
     * @param reason      reason for skipping
     * @return the published {@link AnnouncementMessage}
     * @throws IOException if transmission fails
     */
    public AnnouncementMessage publishTokenSkipped(String serviceId, String tokenNumber, String counterId, String reason) throws IOException {
        AnnouncementMessage message = AnnouncementMessage.tokenSkipped(serviceId, tokenNumber, counterId, reason);
        publish(message);
        return message;
    }

    public MulticastConfig getConfig() {
        return config;
    }

    public boolean isClosed() {
        return closed;
    }

    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            try {
                if (!socket.isClosed()) {
                    socket.close();
                }
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, "Error closing multicast publisher socket", e);
            }
            LOGGER.info("MulticastPublisher stopped and socket closed");
        }
    }
}
