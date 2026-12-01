package com.queueless.network;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Objects;

/**
 * Configuration parameters and defaults for the QueueLess UDP Multicast announcement network.
 * <p>
 * In UDP Multicast, sender applications (e.g. QueueLess central server) transmit announcement packets
 * to a designated Class D multicast group IP address (within {@code 224.0.0.0} to {@code 239.255.255.255}).
 * Any listening client application (e.g., customer mobile apps, waiting room display screens) that has
 * joined the group receives the announcement simultaneously without multiplying server bandwidth.
 * </p>
 */
public final class MulticastConfig {

    /**
     * Default IPv4 multicast group address for QueueLess announcements.
     * <p>
     * {@code 230.0.0.1} is within the administratively scoped, site-local multicast range
     * (RFC 2365 / RFC 5771).
     * </p>
     */
    public static final String DEFAULT_GROUP_ADDRESS = "230.0.0.1";

    /**
     * Default UDP port used for broadcasting and receiving multicast announcements.
     */
    public static final int DEFAULT_PORT = 4446;

    /**
     * Maximum allowed UDP datagram payload size (in bytes) for multicast announcements (4 KiB).
     * Keeps packets well under standard Ethernet MTU without UDP fragmentation.
     */
    public static final int MAX_PACKET_SIZE = 4096;

    /**
     * Default Time-To-Live (TTL) for multicast datagrams.
     * Value {@code 1} limits datagrams to the local subnet/LAN segment, preventing leakage onto the internet.
     */
    public static final int DEFAULT_TTL = 1;

    private final String groupAddress;
    private final int port;
    private final int timeToLive;

    /**
     * Creates a {@link MulticastConfig} with default settings ({@code 230.0.0.1:4446}, TTL 1).
     */
    public MulticastConfig() {
        this(DEFAULT_GROUP_ADDRESS, DEFAULT_PORT, DEFAULT_TTL);
    }

    /**
     * Creates a {@link MulticastConfig} with custom group address and port, using default TTL (1).
     *
     * @param groupAddress multicast IP address (must be in range 224.0.0.0 to 239.255.255.255)
     * @param port         multicast UDP port number (1 to 65535)
     */
    public MulticastConfig(String groupAddress, int port) {
        this(groupAddress, port, DEFAULT_TTL);
    }

    /**
     * Creates a fully specified {@link MulticastConfig}.
     *
     * @param groupAddress multicast IP address (must be in range 224.0.0.0 to 239.255.255.255)
     * @param port         multicast UDP port number (1 to 65535)
     * @param timeToLive   datagram Time-To-Live (0 to 255)
     */
    public MulticastConfig(String groupAddress, int port, int timeToLive) {
        this.groupAddress = validateMulticastAddress(groupAddress);
        this.port = validatePort(port);
        this.timeToLive = validateTtl(timeToLive);
    }

    public String getGroupAddress() {
        return groupAddress;
    }

    public int getPort() {
        return port;
    }

    public int getTimeToLive() {
        return timeToLive;
    }

    /**
     * Validates that the provided IP address is a valid Class D multicast address.
     *
     * @param address IP address string
     * @return validated IP address string
     * @throws IllegalArgumentException if the address is null, malformed, or not in the multicast range
     */
    public static String validateMulticastAddress(String address) {
        if (address == null || address.isBlank()) {
            throw new IllegalArgumentException("Multicast group address cannot be null or blank");
        }
        try {
            InetAddress inetAddress = InetAddress.getByName(address.trim());
            if (!inetAddress.isMulticastAddress()) {
                throw new IllegalArgumentException("Address '" + address + "' is not a valid Class D multicast address (224.0.0.0 - 239.255.255.255)");
            }
            return address.trim();
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("Invalid multicast group host name or IP address: " + address, e);
        }
    }

    /**
     * Validates that the port number is within the valid TCP/UDP port range (1 - 65535).
     *
     * @param port port number
     * @return validated port number
     * @throws IllegalArgumentException if port is outside the valid range
     */
    public static int validatePort(int port) {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Multicast port must be between 1 and 65535: " + port);
        }
        return port;
    }

    /**
     * Validates that the TTL is within the valid range (0 - 255).
     *
     * @param ttl TTL value
     * @return validated TTL value
     * @throws IllegalArgumentException if TTL is outside the valid range
     */
    public static int validateTtl(int ttl) {
        if (ttl < 0 || ttl > 255) {
            throw new IllegalArgumentException("Multicast TTL must be between 0 and 255: " + ttl);
        }
        return ttl;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MulticastConfig that)) return false;
        return port == that.port && timeToLive == that.timeToLive && Objects.equals(groupAddress, that.groupAddress);
    }

    @Override
    public int hashCode() {
        return Objects.hash(groupAddress, port, timeToLive);
    }

    @Override
    public String toString() {
        return "MulticastConfig{" +
                "groupAddress='" + groupAddress + '\'' +
                ", port=" + port +
                ", timeToLive=" + timeToLive +
                '}';
    }
}
