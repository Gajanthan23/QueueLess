package com.queueless.network;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketAddress;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * UDP Multicast Listener providing subscription-based asynchronous announcement consumption
 * for customer client applications and waiting room displays.
 * <p>
 * Joins the designated Class D multicast group and listens for real-time announcements.
 * Provides fine-grained filtering subscriptions by:
 * <ul>
 *     <li>All announcements</li>
 *     <li>Specific {@link AnnouncementType} (e.g. {@code TOKEN_CALLED})</li>
 *     <li>Specific service queue (e.g. {@code "BILLING"})</li>
 *     <li>Specific token number (e.g. {@code "A012"} - notifies customer when their turn arrives)</li>
 * </ul>
 * Designed using modern Java networking APIs and robust multi-interface multicast group joining.
 * </p>
 */
public class MulticastListener implements AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger(MulticastListener.class.getName());

    private final MulticastConfig config;
    private final NetworkInterface networkInterface;
    private final List<SubscriptionEntry> subscriptions = new CopyOnWriteArrayList<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ExecutorService dispatchExecutor;

    private MulticastSocket socket;
    private Thread listenerThread;
    private InetSocketAddress groupSocketAddress;
    private NetworkInterface activeInterface;
    private Consumer<Throwable> errorHandler;

    /**
     * Subscription handle allowing clients to cancel their listener registration.
     */
    @FunctionalInterface
    public interface Subscription {
        /**
         * Cancels this active subscription.
         */
        void cancel();
    }

    private record SubscriptionEntry(
            AnnouncementType typeFilter,
            String serviceIdFilter,
            String tokenNumberFilter,
            Consumer<AnnouncementMessage> consumer
    ) {
        boolean matches(AnnouncementMessage message) {
            if (typeFilter != null && message.getType() != typeFilter) {
                return false;
            }
            if (serviceIdFilter != null && !serviceIdFilter.equalsIgnoreCase(message.getServiceId())) {
                return false;
            }
            if (tokenNumberFilter != null && !tokenNumberFilter.equalsIgnoreCase(message.getTokenNumber())) {
                return false;
            }
            return true;
        }
    }

    /**
     * Creates a {@link MulticastListener} with default group address ({@code 230.0.0.1}) and port ({@code 4446}).
     */
    public MulticastListener() {
        this(new MulticastConfig(), null);
    }

    /**
     * Creates a {@link MulticastListener} for a specific group address and port.
     *
     * @param groupAddress multicast group IP address (224.0.0.0 - 239.255.255.255)
     * @param port         multicast UDP port number
     */
    public MulticastListener(String groupAddress, int port) {
        this(new MulticastConfig(groupAddress, port), null);
    }

    /**
     * Creates a {@link MulticastListener} with custom configuration and specific network interface.
     *
     * @param config           multicast network parameters
     * @param networkInterface specific network interface to join the group on, or {@code null} for auto-detect
     */
    public MulticastListener(MulticastConfig config, NetworkInterface networkInterface) {
        this.config = Objects.requireNonNull(config, "MulticastConfig cannot be null");
        this.networkInterface = networkInterface;
        this.dispatchExecutor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "multicast-dispatch-worker");
            t.setDaemon(true);
            return t;
        });
    }

    // ================= Subscription API =================

    /**
     * Subscribes to receive all incoming multicast announcements.
     *
     * @param callback consumer invoked on each announcement
     * @return {@link Subscription} handle to unsubscribe
     */
    public Subscription subscribe(Consumer<AnnouncementMessage> callback) {
        return registerSubscription(null, null, null, callback);
    }

    /**
     * Subscribes to receive announcements matching a specific {@link AnnouncementType}.
     *
     * @param type     announcement type to filter for
     * @param callback consumer invoked on matching announcements
     * @return {@link Subscription} handle to unsubscribe
     */
    public Subscription subscribe(AnnouncementType type, Consumer<AnnouncementMessage> callback) {
        Objects.requireNonNull(type, "AnnouncementType filter cannot be null");
        return registerSubscription(type, null, null, callback);
    }

    /**
     * Subscribes to receive announcements for a specific service queue.
     *
     * @param serviceId service queue identifier (e.g. "REGISTRATION")
     * @param callback  consumer invoked on matching announcements
     * @return {@link Subscription} handle to unsubscribe
     */
    public Subscription subscribeToService(String serviceId, Consumer<AnnouncementMessage> callback) {
        Objects.requireNonNull(serviceId, "serviceId cannot be null");
        return registerSubscription(null, serviceId.trim(), null, callback);
    }

    /**
     * Subscribes to receive notifications for a customer's specific virtual token number.
     * <p>
     * Triggered when the token is called to a counter, served, or skipped.
     * </p>
     *
     * @param tokenNumber customer token number (e.g. "A014")
     * @param callback    consumer invoked when this token is called or updated
     * @return {@link Subscription} handle to unsubscribe
     */
    public Subscription subscribeToToken(String tokenNumber, Consumer<AnnouncementMessage> callback) {
        Objects.requireNonNull(tokenNumber, "tokenNumber cannot be null");
        return registerSubscription(null, null, tokenNumber.trim(), callback);
    }

    /**
     * Subscribes with compound filtering (type, serviceId, tokenNumber).
     *
     * @param type        type filter or null
     * @param serviceId   service filter or null
     * @param tokenNumber token filter or null
     * @param callback    consumer invoked on match
     * @return {@link Subscription} handle to unsubscribe
     */
    public Subscription subscribe(
            AnnouncementType type,
            String serviceId,
            String tokenNumber,
            Consumer<AnnouncementMessage> callback
    ) {
        String sId = (serviceId == null || serviceId.isBlank()) ? null : serviceId.trim();
        String tNum = (tokenNumber == null || tokenNumber.isBlank()) ? null : tokenNumber.trim();
        return registerSubscription(type, sId, tNum, callback);
    }

    private Subscription registerSubscription(
            AnnouncementType type,
            String serviceId,
            String tokenNumber,
            Consumer<AnnouncementMessage> callback
    ) {
        Objects.requireNonNull(callback, "Subscriber callback cannot be null");
        SubscriptionEntry entry = new SubscriptionEntry(type, serviceId, tokenNumber, callback);
        subscriptions.add(entry);
        return () -> subscriptions.remove(entry);
    }

    /**
     * Sets an error handler callback invoked when I/O or packet parsing errors occur.
     *
     * @param errorHandler error callback
     */
    public void setErrorHandler(Consumer<Throwable> errorHandler) {
        this.errorHandler = errorHandler;
    }

    // ================= Lifecycle Management =================

    /**
     * Starts listening for multicast announcements on a background daemon thread.
     *
     * @throws IOException if socket creation or multicast group joining fails
     */
    public synchronized void start() throws IOException {
        if (running.get()) {
            return;
        }

        InetAddress groupAddr = InetAddress.getByName(config.getGroupAddress());
        this.groupSocketAddress = new InetSocketAddress(groupAddr, config.getPort());

        // Create socket bound to the multicast port
        this.socket = new MulticastSocket(null);
        this.socket.setReuseAddress(true);
        try {
            this.socket.setLoopbackMode(false); // false enables local loopback
        } catch (SocketException ignored) {
        }
        this.socket.bind(new InetSocketAddress(config.getPort()));

        // Resolve suitable network interface to join multicast group
        if (this.networkInterface != null) {
            this.socket.joinGroup(groupSocketAddress, this.networkInterface);
            this.activeInterface = this.networkInterface;
        } else {
            List<NetworkInterface> candidates = getCandidateMulticastInterfaces();
            boolean joined = false;
            IOException lastEx = null;
            for (NetworkInterface candidate : candidates) {
                try {
                    this.socket.joinGroup(groupSocketAddress, candidate);
                    this.activeInterface = candidate;
                    joined = true;
                    LOGGER.info(() -> "Joined multicast group " + config.getGroupAddress()
                            + " on interface " + candidate.getName() + " (" + candidate.getDisplayName() + ")");
                    break;
                } catch (IOException e) {
                    lastEx = e;
                    LOGGER.log(Level.FINE, "Failed to join on interface " + candidate.getName() + ", trying next...", e);
                }
            }
            if (!joined) {
                try {
                    this.socket.joinGroup(groupSocketAddress, null);
                    LOGGER.info(() -> "Joined multicast group " + config.getGroupAddress() + " on default interface");
                } catch (IOException e) {
                    if (lastEx != null) throw lastEx;
                    throw e;
                }
            }
        }

        running.set(true);

        this.listenerThread = new Thread(this::listenLoop, "multicast-listener-" + config.getPort());
        this.listenerThread.setDaemon(true);
        this.listenerThread.start();

        LOGGER.info(() -> "MulticastListener started successfully on " + config.getGroupAddress() + ":" + config.getPort());
    }

    /**
     * Background packet reception loop.
     */
    private void listenLoop() {
        byte[] buffer = new byte[MulticastConfig.MAX_PACKET_SIZE];
        while (running.get() && !socket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);

                if (packet.getLength() == 0) {
                    continue;
                }

                AnnouncementMessage message;
                try {
                    message = AnnouncementMessage.fromBytes(packet.getData(), packet.getOffset(), packet.getLength());
                } catch (Exception parseEx) {
                    LOGGER.log(Level.FINE, "Failed to parse incoming multicast datagram", parseEx);
                    if (errorHandler != null) {
                        errorHandler.accept(parseEx);
                    }
                    continue;
                }

                dispatchMessage(message);

            } catch (SocketException se) {
                // Socket was closed during shutdown
                if (!running.get() || socket.isClosed()) {
                    break;
                }
                notifyError(se);
            } catch (Exception ex) {
                if (running.get() && !socket.isClosed()) {
                    notifyError(ex);
                }
            }
        }
    }

    /**
     * Dispatches announcement to matching subscribers.
     */
    private void dispatchMessage(AnnouncementMessage message) {
        for (SubscriptionEntry sub : subscriptions) {
            if (sub.matches(message)) {
                dispatchExecutor.submit(() -> {
                    try {
                        sub.consumer().accept(message);
                    } catch (Throwable t) {
                        LOGGER.log(Level.WARNING, "Subscriber threw exception while processing announcement", t);
                        if (errorHandler != null) {
                            errorHandler.accept(t);
                        }
                    }
                });
            }
        }
    }

    private void notifyError(Throwable t) {
        LOGGER.log(Level.WARNING, "MulticastListener exception in reception loop", t);
        if (errorHandler != null) {
            errorHandler.accept(t);
        }
    }

    /**
     * Checks whether an interface has at least one configured IPv4 address.
     */
    public static boolean hasIPv4Address(NetworkInterface iface) {
        if (iface == null) return false;
        Enumeration<InetAddress> addrs = iface.getInetAddresses();
        while (addrs.hasMoreElements()) {
            if (addrs.nextElement() instanceof Inet4Address) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasNonLinkLocalIPv4Address(NetworkInterface iface) {
        if (iface == null) return false;
        Enumeration<InetAddress> addrs = iface.getInetAddresses();
        while (addrs.hasMoreElements()) {
            InetAddress addr = addrs.nextElement();
            if (addr instanceof Inet4Address && !addr.isLinkLocalAddress() && !addr.isLoopbackAddress()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isVirtualInterface(NetworkInterface iface) {
        if (iface == null) return false;
        String name = (iface.getName() + " " + iface.getDisplayName()).toLowerCase();
        return name.contains("virtual") || name.contains("host-only")
                || name.contains("vmware") || name.contains("wsl") || name.contains("vethernet");
    }

    /**
     * Returns candidate multicast network interfaces that are up and have IPv4 configured,
     * prioritizing active physical network interfaces over virtual adapters and loopback.
     *
     * @return ordered list of candidate network interfaces
     */
    public static List<NetworkInterface> getCandidateMulticastInterfaces() {
        List<NetworkInterface> physicalReal = new ArrayList<>();
        List<NetworkInterface> virtualOrLinkLocal = new ArrayList<>();
        List<NetworkInterface> loopback = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces != null) {
                while (interfaces.hasMoreElements()) {
                    NetworkInterface iface = interfaces.nextElement();
                    try {
                        if (iface.isUp() && iface.supportsMulticast() && hasIPv4Address(iface)) {
                            if (iface.isLoopback()) {
                                loopback.add(iface);
                            } else if (isVirtualInterface(iface) || !hasNonLinkLocalIPv4Address(iface)) {
                                virtualOrLinkLocal.add(iface);
                            } else {
                                physicalReal.add(iface);
                            }
                        }
                    } catch (SocketException ignored) {
                    }
                }
            }
        } catch (SocketException ignored) {
        }
        List<NetworkInterface> all = new ArrayList<>(physicalReal);
        all.addAll(loopback);
        all.addAll(virtualOrLinkLocal);
        return all;
    }

    /**
     * Checks whether the listener is actively running.
     *
     * @return {@code true} if running, {@code false} otherwise
     */
    public boolean isRunning() {
        return running.get();
    }

    public MulticastConfig getConfig() {
        return config;
    }

    public NetworkInterface getActiveInterface() {
        return activeInterface;
    }

    public int getSubscriptionCount() {
        return subscriptions.size();
    }

    /**
     * Stops the listener, leaves the multicast group, and shuts down the worker thread.
     */
    public synchronized void stop() {
        if (running.compareAndSet(true, false)) {
            if (socket != null && !socket.isClosed()) {
                try {
                    if (activeInterface != null) {
                        socket.leaveGroup(groupSocketAddress, activeInterface);
                    } else {
                        socket.leaveGroup(groupSocketAddress, null);
                    }
                } catch (Exception ignored) {
                } finally {
                    socket.close();
                }
            }

            if (listenerThread != null && listenerThread.isAlive()) {
                listenerThread.interrupt();
            }

            dispatchExecutor.shutdownNow();
            LOGGER.info("MulticastListener stopped and group unjoined");
        }
    }

    @Override
    public void close() {
        stop();
    }
}
