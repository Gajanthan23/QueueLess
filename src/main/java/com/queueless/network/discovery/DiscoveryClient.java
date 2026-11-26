package com.queueless.network.discovery;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Client-side UDP broadcast discovery component for the QueueLess system.
 * <p>
 * Emits discovery broadcast probes on the local area network, listens for unicast responses
 * from active {@link DiscoveryServer} instances, validates responses against protocol rules,
 * extracts the server's IP address and actual TCP listening port, and provides a seamless hand-off
 * to {@code CustomerClient} and {@code StaffClient}.
 * </p>
 * <p>
 * In accordance with protocol safety specifications:
 * <ul>
 *   <li>Discovery failure <b>never</b> connects to localhost automatically.</li>
 *   <li>Fallback to a default endpoint is strictly optional and caller-controlled.</li>
 *   <li>All retry attempts are strictly budgeted within the total discovery deadline.</li>
 * </ul>
 * </p>
 */
public class DiscoveryClient {

    private final int discoveryPort;
    private final String broadcastAddress;
    private final int totalTimeoutMs;
    private final int maxAttempts;

    /**
     * Creates a DiscoveryClient with default protocol parameters:
     * port {@value DiscoveryConfig#DEFAULT_DISCOVERY_PORT},
     * broadcast address {@value DiscoveryConfig#DEFAULT_BROADCAST_ADDRESS},
     * deadline {@value DiscoveryConfig#DEFAULT_TOTAL_TIMEOUT_MS} ms,
     * and {@value DiscoveryConfig#DEFAULT_MAX_ATTEMPTS} retry attempts.
     */
    public DiscoveryClient() {
        this(DiscoveryConfig.DEFAULT_DISCOVERY_PORT,
                DiscoveryConfig.DEFAULT_BROADCAST_ADDRESS,
                DiscoveryConfig.DEFAULT_TOTAL_TIMEOUT_MS,
                DiscoveryConfig.DEFAULT_MAX_ATTEMPTS);
    }

    /**
     * Creates a DiscoveryClient for a specific UDP discovery port with default timeouts.
     *
     * @param discoveryPort UDP port on which server discovery listeners are running
     */
    public DiscoveryClient(int discoveryPort) {
        this(discoveryPort,
                DiscoveryConfig.DEFAULT_BROADCAST_ADDRESS,
                DiscoveryConfig.DEFAULT_TOTAL_TIMEOUT_MS,
                DiscoveryConfig.DEFAULT_MAX_ATTEMPTS);
    }

    /**
     * Creates a DiscoveryClient with custom discovery port and total timeout deadline.
     *
     * @param discoveryPort  UDP discovery port
     * @param totalTimeoutMs cumulative deadline across all retry attempts in milliseconds
     */
    public DiscoveryClient(int discoveryPort, int totalTimeoutMs) {
        this(discoveryPort,
                DiscoveryConfig.DEFAULT_BROADCAST_ADDRESS,
                totalTimeoutMs,
                DiscoveryConfig.DEFAULT_MAX_ATTEMPTS);
    }

    /**
     * Creates a DiscoveryClient with full custom configuration.
     *
     * @param discoveryPort    UDP discovery port
     * @param broadcastAddress broadcast target address (e.g., "255.255.255.255")
     * @param totalTimeoutMs   cumulative timeout deadline in milliseconds
     * @param maxAttempts      maximum probe attempts within the deadline (minimum 1)
     */
    public DiscoveryClient(int discoveryPort, String broadcastAddress, int totalTimeoutMs, int maxAttempts) {
        if (discoveryPort < 1 || discoveryPort > 65535) {
            throw new IllegalArgumentException("Discovery port must be between 1 and 65535, but was: " + discoveryPort);
        }
        if (broadcastAddress == null || broadcastAddress.isBlank()) {
            throw new IllegalArgumentException("Broadcast address cannot be null or blank");
        }
        if (totalTimeoutMs <= 0) {
            throw new IllegalArgumentException("Total timeout must be positive, but was: " + totalTimeoutMs);
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("Max attempts must be at least 1, but was: " + maxAttempts);
        }

        this.discoveryPort = discoveryPort;
        this.broadcastAddress = broadcastAddress.trim();
        this.totalTimeoutMs = totalTimeoutMs;
        this.maxAttempts = maxAttempts;
    }

    /**
     * Broadcasts discovery probes and awaits the first responsive server.
     * <p>
     * Distributes the {@code totalTimeoutMs} deadline evenly across {@code maxAttempts}.
     * Returns an empty {@link Optional} if no server responds before the deadline expires.
     * </p>
     *
     * @return an {@link Optional} containing the discovered server endpoint, or empty if timed out
     */
    public Optional<DiscoveryResult> discoverServer() {
        long overallDeadline = System.currentTimeMillis() + totalTimeoutMs;
        byte[] requestBytes = DiscoveryConfig.buildRequestPayload().getBytes(DiscoveryConfig.CHARSET);
        byte[] receiveBuffer = new byte[DiscoveryConfig.MAX_DATAGRAM_SIZE + 1];

        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);

            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                long now = System.currentTimeMillis();
                long remainingTotal = overallDeadline - now;
                if (remainingTotal <= 0) {
                    break;
                }

                // Allocate an equal share of remaining time to this attempt (at least 100ms)
                int attemptsLeft = maxAttempts - attempt + 1;
                int attemptTimeout = (int) Math.max(100, Math.min(remainingTotal, remainingTotal / attemptsLeft));
                socket.setSoTimeout(attemptTimeout);

                long probeStartTime = System.currentTimeMillis();

                // Send broadcast probe
                sendBroadcastProbes(socket, requestBytes);

                // Await response within this attempt's timeout window
                while (System.currentTimeMillis() < probeStartTime + attemptTimeout) {
                    try {
                        DatagramPacket responsePacket = new DatagramPacket(receiveBuffer, receiveBuffer.length);
                        socket.receive(responsePacket);

                        // Reject oversized packets
                        if (responsePacket.getLength() > DiscoveryConfig.MAX_DATAGRAM_SIZE) {
                            continue;
                        }

                        String responseMessage = new String(
                                responsePacket.getData(),
                                responsePacket.getOffset(),
                                responsePacket.getLength(),
                                DiscoveryConfig.CHARSET
                        ).trim();

                        if (!DiscoveryConfig.isValidResponse(responseMessage)) {
                            continue;
                        }

                        // Determine server coordinates
                        Integer tcpPort = DiscoveryConfig.extractTcpPort(responseMessage);
                        if (tcpPort == null) {
                            continue;
                        }

                        String advertisedAddr = DiscoveryConfig.extractAdvertisedAddress(responseMessage);
                        String serverHost = (advertisedAddr != null && !advertisedAddr.isBlank())
                                ? advertisedAddr
                                : responsePacket.getAddress().getHostAddress();

                        String serverName = DiscoveryConfig.extractServerName(responseMessage);
                        long latency = Math.max(0, System.currentTimeMillis() - probeStartTime);

                        return Optional.of(new DiscoveryResult(serverHost, tcpPort, serverName, latency, false));

                    } catch (SocketTimeoutException e) {
                        // Attempt timeout expired; proceed to next retry attempt
                        break;
                    } catch (IOException ignored) {
                        // Transient I/O error; continue listening within attempt window
                    }
                }
            }
        } catch (IOException e) {
            // Socket creation or broadcast configuration failure
            return Optional.empty();
        }

        return Optional.empty();
    }

    /**
     * Broadcasts discovery probes with caller-controlled fallback coordinates.
     * <p>
     * If live discovery resolves a server, its coordinates are returned.
     * If discovery times out, returns a fallback {@link DiscoveryResult} initialized
     * with the caller's specified default host and port.
     * </p>
     *
     * @param defaultHost fallback host to use if discovery fails
     * @param defaultPort fallback TCP port to use if discovery fails
     * @return DiscoveryResult with live or fallback coordinates
     */
    public DiscoveryResult discoverWithFallback(String defaultHost, int defaultPort) {
        Optional<DiscoveryResult> liveResult = discoverServer();
        return liveResult.orElseGet(() -> DiscoveryResult.createFallback(defaultHost, defaultPort));
    }

    /**
     * Discovers all active QueueLess servers on the local network within the default deadline.
     *
     * @return list of all distinct discovered servers
     */
    public List<DiscoveryResult> discoverAllServers() {
        return discoverAllServers(totalTimeoutMs);
    }

    /**
     * Discovers all active QueueLess servers on the local network within the specified timeout.
     *
     * @param listenTimeoutMs time window in milliseconds to collect server responses
     * @return list of all distinct discovered servers
     */
    public List<DiscoveryResult> discoverAllServers(int listenTimeoutMs) {
        if (listenTimeoutMs <= 0) {
            return Collections.emptyList();
        }

        Map<String, DiscoveryResult> discoveredMap = new LinkedHashMap<>();
        byte[] requestBytes = DiscoveryConfig.buildRequestPayload().getBytes(DiscoveryConfig.CHARSET);
        byte[] receiveBuffer = new byte[DiscoveryConfig.MAX_DATAGRAM_SIZE + 1];
        long deadline = System.currentTimeMillis() + listenTimeoutMs;

        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            socket.setSoTimeout(Math.min(500, listenTimeoutMs));

            long startTime = System.currentTimeMillis();
            sendBroadcastProbes(socket, requestBytes);

            while (System.currentTimeMillis() < deadline) {
                try {
                    DatagramPacket responsePacket = new DatagramPacket(receiveBuffer, receiveBuffer.length);
                    socket.receive(responsePacket);

                    if (responsePacket.getLength() > DiscoveryConfig.MAX_DATAGRAM_SIZE) {
                        continue;
                    }

                    String responseMessage = new String(
                            responsePacket.getData(),
                            responsePacket.getOffset(),
                            responsePacket.getLength(),
                            DiscoveryConfig.CHARSET
                    ).trim();

                    if (!DiscoveryConfig.isValidResponse(responseMessage)) {
                        continue;
                    }

                    Integer tcpPort = DiscoveryConfig.extractTcpPort(responseMessage);
                    if (tcpPort == null) {
                        continue;
                    }

                    String advertisedAddr = DiscoveryConfig.extractAdvertisedAddress(responseMessage);
                    String serverHost = (advertisedAddr != null && !advertisedAddr.isBlank())
                            ? advertisedAddr
                            : responsePacket.getAddress().getHostAddress();

                    String serverName = DiscoveryConfig.extractServerName(responseMessage);
                    long latency = Math.max(0, System.currentTimeMillis() - startTime);

                    DiscoveryResult result = new DiscoveryResult(serverHost, tcpPort, serverName, latency, false);
                    discoveredMap.put(result.toEndpointString(), result);

                } catch (SocketTimeoutException ignored) {
                    // Small internal receive slice expired; loop check deadline
                } catch (IOException ignored) {
                    // Ignore transient read errors
                }
            }
        } catch (IOException ignored) {
            // Socket error
        }

        return new ArrayList<>(discoveredMap.values());
    }

    /**
     * Emits the discovery broadcast packet to the configured broadcast address,
     * as well as to broadcast addresses of all active non-loopback network interfaces
     * to guarantee reachability across multi-homed or virtual network adapters.
     *
     * @param socket       the active datagram socket
     * @param requestBytes the UTF-8 discovery request payload
     */
    private void sendBroadcastProbes(DatagramSocket socket, byte[] requestBytes) {
        // 1. Send to configured broadcast target (e.g. 255.255.255.255 or 127.0.0.1)
        InetAddress target = null;
        try {
            target = InetAddress.getByName(broadcastAddress);
            DatagramPacket packet = new DatagramPacket(requestBytes, requestBytes.length, target, discoveryPort);
            socket.send(packet);
        } catch (IOException ignored) {
            // Fall through to interface-specific broadcast
        }

        // Only scan all network interfaces if performing a global broadcast (255.255.255.255).
        // If an explicit target (such as loopback "127.0.0.1" or a specific unicast address)
        // was configured, do not leak discovery probes to other network interfaces.
        if (target != null && (target.isLoopbackAddress() || !DiscoveryConfig.DEFAULT_BROADCAST_ADDRESS.equals(broadcastAddress))) {
            return;
        }

        // 2. Also send to each active network interface's specific broadcast address
        // (Ensures transmission on Windows machines with multiple physical/virtual adapters)
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces != null) {
                while (interfaces.hasMoreElements()) {
                    NetworkInterface networkInterface = interfaces.nextElement();
                    if (!networkInterface.isUp() || networkInterface.isLoopback()) {
                        continue;
                    }

                    for (InterfaceAddress interfaceAddress : networkInterface.getInterfaceAddresses()) {
                        InetAddress broadcast = interfaceAddress.getBroadcast();
                        if (broadcast != null) {
                            try {
                                DatagramPacket packet = new DatagramPacket(
                                        requestBytes,
                                        requestBytes.length,
                                        broadcast,
                                        discoveryPort
                                );
                                socket.send(packet);
                            } catch (IOException ignored) {
                                // Ignore send errors on individual subnets
                            }
                        }
                    }
                }
            }
        } catch (SocketException ignored) {
            // Ignore interface enumeration errors
        }
    }

    public int getDiscoveryPort() {
        return discoveryPort;
    }

    public String getBroadcastAddress() {
        return broadcastAddress;
    }

    public int getTotalTimeoutMs() {
        return totalTimeoutMs;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }
}
