package com.queueless.network.multicast;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.StandardSocketOptions;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Client-side UDP Multicast subscriber that joins the configured multicast group,
 * listens for real-time queue announcements on a background daemon thread, validates
 * incoming JSON payloads, and notifies registered callbacks.
 *
 * <p>Multiple {@code MulticastListener} instances can run simultaneously on the same host
 * and port (via {@code SO_REUSEADDR}) to support multiple customer display windows.</p>
 */
public class MulticastListener implements Runnable, AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger(MulticastListener.class.getName());

    private final String groupAddress;
    private final InetAddress groupInetAddress;
    private final int port;
    private final NetworkInterface configuredInterface;

    private final List<Consumer<AnnouncementMessage>> callbacks = new CopyOnWriteArrayList<>();
    private final AtomicInteger receivedCount = new AtomicInteger(0);
    private final AtomicInteger invalidMessageCount = new AtomicInteger(0);

    private MulticastSocket socket;
    private InetSocketAddress groupSocketAddress;
    private NetworkInterface activeInterface;
    private Thread workerThread;
    private volatile boolean running = false;
    private volatile boolean joinedGroup = false;

    /**
     * Creates a {@code MulticastListener} for the default group ({@value MulticastConfig#DEFAULT_MULTICAST_GROUP})
     * and port ({@value MulticastConfig#DEFAULT_MULTICAST_PORT}).
     */
    public MulticastListener() {
        this(MulticastConfig.DEFAULT_MULTICAST_GROUP, MulticastConfig.DEFAULT_MULTICAST_PORT, null);
    }

    /**
     * Creates a {@code MulticastListener} for the default group and port with an initial announcement callback.
     *
     * @param callback consumer invoked whenever a valid {@link AnnouncementMessage} arrives
     */
    public MulticastListener(Consumer<AnnouncementMessage> callback) {
        this(MulticastConfig.DEFAULT_MULTICAST_GROUP, MulticastConfig.DEFAULT_MULTICAST_PORT, null);
        addCallback(callback);
    }

    /**
     * Creates a {@code MulticastListener} for a custom multicast group and port.
     *
     * @param groupAddress multicast group IPv4 address (224.0.0.0–239.255.255.255)
     * @param port         UDP multicast port (1–65535)
     */
    public MulticastListener(String groupAddress, int port) {
        this(groupAddress, port, null);
    }

    /**
     * Creates a {@code MulticastListener} with custom group, port, and explicit network interface.
     *
     * @param groupAddress     multicast group IPv4 address
     * @param port             UDP multicast port (1–65535)
     * @param networkInterface explicit network interface to join on, or {@code null} for auto-resolution
     */
    public MulticastListener(String groupAddress, int port, NetworkInterface networkInterface) {
        this.groupInetAddress = MulticastConfig.validateMulticastGroup(groupAddress);
        this.groupAddress = groupAddress.trim();
        this.port = MulticastConfig.validatePort(port);
        if (networkInterface != null) {
            MulticastConfig.validateNetworkInterface(networkInterface);
        }
        this.configuredInterface = networkInterface;
    }

    /**
     * Registers a callback to be notified when a valid {@link AnnouncementMessage} is received.
     *
     * @param callback non-null callback consumer
     */
    public void addCallback(Consumer<AnnouncementMessage> callback) {
        Objects.requireNonNull(callback, "callback cannot be null");
        callbacks.add(callback);
    }

    /**
     * Removes a previously registered callback.
     *
     * @param callback callback to remove
     * @return {@code true} if removed
     */
    public boolean removeCallback(Consumer<AnnouncementMessage> callback) {
        return callbacks.remove(callback);
    }

    /**
     * Binds the multicast socket, joins the configured multicast group, and starts the
     * background receiver thread.
     *
     * @throws IllegalStateException if already running or if binding/joining the multicast group fails
     */
    public synchronized void start() {
        if (running) {
            throw new IllegalStateException("MulticastListener is already running on " + groupAddress + ":" + port);
        }

        if (workerThread != null && workerThread.isAlive()) {
            try {
                workerThread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (workerThread.isAlive()) {
                throw new IllegalStateException("Cannot start MulticastListener: previous worker thread is still alive");
            }
        }

        MulticastSocket candidate = null;
        try {
            this.activeInterface = configuredInterface != null
                    ? configuredInterface
                    : MulticastConfig.resolveDefaultNetworkInterface();
            MulticastConfig.validateNetworkInterface(this.activeInterface);

            candidate = new MulticastSocket(null);
            candidate.setReuseAddress(true);
            candidate.setOption(StandardSocketOptions.IP_MULTICAST_LOOP, true);
            candidate.setOption(StandardSocketOptions.IP_MULTICAST_IF, this.activeInterface);
            candidate.bind(new InetSocketAddress(port));

            this.groupSocketAddress = new InetSocketAddress(groupInetAddress, port);
            candidate.joinGroup(this.groupSocketAddress, this.activeInterface);

            this.socket = candidate;
            this.joinedGroup = true;
            this.running = true;

            workerThread = new Thread(this, "MulticastListener-Worker-" + port);
            workerThread.setDaemon(true);
            workerThread.start();

            LOGGER.info("[MulticastListener] Joined group " + groupAddress + ":" + port
                    + " on interface " + activeInterface.getName());
        } catch (Exception e) {
            if (candidate != null && !candidate.isClosed()) {
                candidate.close();
            }
            this.socket = null;
            this.joinedGroup = false;
            this.running = false;
            throw new IllegalStateException(
                    "Failed to start MulticastListener for " + groupAddress + ":" + port + ": " + e.getMessage(), e);
        }
    }

    /**
     * Leaves the multicast group, closes the socket, and stops the background listener thread.
     * Safe to call multiple times.
     */
    public synchronized void stop() {
        if (!running && socket == null) {
            return;
        }
        running = false;

        if (socket != null && !socket.isClosed()) {
            if (joinedGroup && groupSocketAddress != null && activeInterface != null) {
                try {
                    socket.leaveGroup(groupSocketAddress, activeInterface);
                } catch (IOException e) {
                    LOGGER.log(Level.FINE, "[MulticastListener] Error leaving multicast group", e);
                }
            }
            joinedGroup = false;
            socket.close();
        }
        socket = null;

        if (workerThread != null && workerThread.isAlive()) {
            workerThread.interrupt();
            try {
                workerThread.join(1000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        LOGGER.info("[MulticastListener] Stopped listener for group " + groupAddress + ":" + port);
    }

    @Override
    public void run() {
        // Allocate 1 byte beyond MAX_DATAGRAM_SIZE to detect and drop oversized packets
        byte[] receiveBuffer = new byte[MulticastConfig.MAX_DATAGRAM_SIZE + 1];

        while (running) {
            try {
                DatagramPacket packet = new DatagramPacket(receiveBuffer, receiveBuffer.length);
                socket.receive(packet);

                if (packet.getLength() > MulticastConfig.MAX_DATAGRAM_SIZE) {
                    invalidMessageCount.incrementAndGet();
                    LOGGER.warning("[MulticastListener] Ignored oversized multicast datagram (" + packet.getLength() + " bytes)");
                    continue;
                }

                String rawJson = new String(
                        packet.getData(),
                        packet.getOffset(),
                        packet.getLength(),
                        MulticastConfig.CHARSET
                ).trim();

                AnnouncementMessage announcement;
                try {
                    announcement = AnnouncementMessage.fromJson(rawJson);
                } catch (IllegalArgumentException ex) {
                    invalidMessageCount.incrementAndGet();
                    LOGGER.warning("[MulticastListener] Ignored invalid announcement payload: " + ex.getMessage());
                    continue;
                }

                receivedCount.incrementAndGet();
                notifyCallbacks(announcement);

            } catch (SocketException e) {
                if (!running) {
                    break;
                }
            } catch (IOException ignored) {
                // Ignore transient packet error while running
            }
        }
    }

    private void notifyCallbacks(AnnouncementMessage announcement) {
        for (Consumer<AnnouncementMessage> callback : callbacks) {
            try {
                callback.accept(announcement);
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, "[MulticastListener] Callback threw exception", e);
            }
        }
    }

    @Override
    public void close() {
        stop();
    }

    public boolean isRunning() {
        return running && socket != null && !socket.isClosed();
    }

    public boolean isJoinedGroup() {
        return joinedGroup && isRunning();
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

    public int getReceivedCount() {
        return receivedCount.get();
    }

    public int getInvalidMessageCount() {
        return invalidMessageCount.get();
    }
}
