package com.queueless.network.multicast;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;

/**
 * Configuration constants and validation utilities for the QueueLess UDP Multicast
 * real-time announcement subsystem.
 *
 * <h2>Port &amp; Address Agreement</h2>
 * <ul>
 *   <li><strong>TCP Central Server:</strong> Port {@code 9090}</li>
 *   <li><strong>UDP Broadcast Discovery:</strong> Port {@code 8888}</li>
 *   <li><strong>UDP Multicast Announcements:</strong> Group {@code 230.0.0.1}, Port {@code 8889}</li>
 * </ul>
 */
public final class MulticastConfig {

    /**
     * Team-agreed IPv4 multicast group address for real-time queue announcements.
     */
    public static final String DEFAULT_MULTICAST_GROUP = "230.0.0.1";

    /**
     * Team-agreed UDP port for multicast queue announcements (distinct from TCP 9090 and discovery 8888).
     */
    public static final int DEFAULT_MULTICAST_PORT = 8889;

    /**
     * Default IP multicast Time-To-Live (TTL = 1 restricts packets to the local subnet).
     */
    public static final int DEFAULT_TTL = 1;

    /**
     * Maximum allowed size in bytes for an announcement datagram packet.
     */
    public static final int MAX_DATAGRAM_SIZE = 1024;

    /**
     * Character encoding used for all multicast announcement JSON payloads.
     */
    public static final Charset CHARSET = StandardCharsets.UTF_8;

    private MulticastConfig() {
        // Utility class
    }

    /**
     * Checks whether a port number is within the valid UDP port range (1–65535).
     *
     * @param port port number to inspect
     * @return {@code true} if between 1 and 65535
     */
    public static boolean isValidPort(int port) {
        return port >= 1 && port <= 65535;
    }

    /**
     * Validates a UDP port number, throwing {@link IllegalArgumentException} if out of range.
     *
     * @param port port number to validate
     * @return the validated port number
     */
    public static int validatePort(int port) {
        if (!isValidPort(port)) {
            throw new IllegalArgumentException("Multicast UDP port must be between 1 and 65535, got: " + port);
        }
        return port;
    }

    /**
     * Checks whether the given string is a valid IPv4/IPv6 multicast group address.
     *
     * @param groupAddress multicast IP address string
     * @return {@code true} if non-blank and resolves to a multicast address
     */
    public static boolean isValidMulticastGroup(String groupAddress) {
        if (groupAddress == null || groupAddress.isBlank()) {
            return false;
        }
        try {
            InetAddress address = InetAddress.getByName(groupAddress.trim());
            return address.isMulticastAddress();
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Resolves and validates a multicast group address string into an {@link InetAddress}.
     *
     * @param groupAddress multicast group IP string (e.g., {@code "230.0.0.1"})
     * @return resolved multicast {@link InetAddress}
     * @throws IllegalArgumentException if null, blank, unresolvable, or not a valid multicast address
     */
    public static InetAddress validateMulticastGroup(String groupAddress) {
        if (groupAddress == null || groupAddress.isBlank()) {
            throw new IllegalArgumentException("Multicast group address cannot be null or blank");
        }
        try {
            InetAddress address = InetAddress.getByName(groupAddress.trim());
            if (!address.isMulticastAddress()) {
                throw new IllegalArgumentException(
                        "Address '" + groupAddress + "' is not a valid multicast address (expected 224.0.0.0 to 239.255.255.255)");
            }
            return address;
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid multicast group address: " + groupAddress, e);
        }
    }

    /**
     * Validates that a provided {@link NetworkInterface} is operational and supports multicast.
     *
     * @param networkInterface network interface to validate
     * @throws IllegalArgumentException if the interface is null, down, or does not support multicast
     */
    public static void validateNetworkInterface(NetworkInterface networkInterface) {
        if (networkInterface == null) {
            throw new IllegalArgumentException("NetworkInterface cannot be null");
        }
        try {
            if (!networkInterface.isUp()) {
                throw new IllegalArgumentException(
                        "NetworkInterface '" + networkInterface.getName() + "' is not up/active");
            }
            if (!networkInterface.supportsMulticast()) {
                throw new IllegalArgumentException(
                        "NetworkInterface '" + networkInterface.getName() + "' does not support multicast");
            }
        } catch (SocketException e) {
            throw new IllegalArgumentException(
                    "Failed to query NetworkInterface '" + networkInterface.getName() + "': " + e.getMessage(), e);
        }
    }

    /**
     * Resolves a deterministic, active, multicast-capable IPv4 {@link NetworkInterface}
     * for local and LAN multicast transmission/reception.
     *
     * @return an active multicast-capable {@link NetworkInterface}
     * @throws SocketException if no suitable network interface can be found
     */
    public static NetworkInterface resolveDefaultNetworkInterface() throws SocketException {
        // 1. Prefer an active non-loopback multicast-capable interface with an IPv4 address
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        if (interfaces != null) {
            for (NetworkInterface nif : Collections.list(interfaces)) {
                if (nif.isUp() && !nif.isLoopback() && nif.supportsMulticast() && hasIpv4Address(nif)) {
                    return nif;
                }
            }
        }

        // 2. Fall back to loopback interface if it supports multicast (e.g. offline/CI environments)
        try {
            NetworkInterface loopback = NetworkInterface.getByInetAddress(InetAddress.getByName("127.0.0.1"));
            if (loopback != null && loopback.isUp() && loopback.supportsMulticast()) {
                return loopback;
            }
        } catch (IOException ignored) {
            // Fall through
        }

        // 3. Final scan: any active interface that supports multicast
        Enumeration<NetworkInterface> fallbackInterfaces = NetworkInterface.getNetworkInterfaces();
        if (fallbackInterfaces != null) {
            for (NetworkInterface nif : Collections.list(fallbackInterfaces)) {
                if (nif.isUp() && nif.supportsMulticast()) {
                    return nif;
                }
            }
        }

        throw new SocketException("No active multicast-capable network interface found on this host");
    }

    private static boolean hasIpv4Address(NetworkInterface nif) {
        Enumeration<InetAddress> addresses = nif.getInetAddresses();
        while (addresses.hasMoreElements()) {
            if (addresses.nextElement() instanceof Inet4Address) {
                return true;
            }
        }
        return false;
    }
}
