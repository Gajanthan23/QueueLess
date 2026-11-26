package com.queueless.network.discovery;

import java.util.Objects;

/**
 * Immutable data holder representing the outcome of a server discovery operation.
 * <p>
 * Contains the discovered server's IP address (or hostname), the actual active TCP service port,
 * the server's instance name, the round-trip latency in milliseconds, and a flag indicating
 * whether the endpoint was resolved via live UDP broadcast or via caller-configured fallback.
 * </p>
 * <p>
 * The coordinates provided by {@link #getHost()} and {@link #getTcpPort()} directly satisfy
 * the connection constructors for {@code CustomerClient(host, port)} and {@code StaffClient(host, port)}.
 * </p>
 */
public final class DiscoveryResult {

    private final String host;
    private final int tcpPort;
    private final String serverName;
    private final long responseTimeMs;
    private final boolean fallback;

    /**
     * Constructs a DiscoveryResult for a live-discovered server.
     *
     * @param host           the IP address or hostname of the discovered server
     * @param tcpPort        the active TCP service port on which the server accepts connections
     * @param serverName     the human-readable name of the server instance
     * @param responseTimeMs the round-trip discovery latency in milliseconds
     * @throws IllegalArgumentException if host is null/blank, or port is invalid
     */
    public DiscoveryResult(String host, int tcpPort, String serverName, long responseTimeMs) {
        this(host, tcpPort, serverName, responseTimeMs, false);
    }

    /**
     * Constructs a DiscoveryResult with an explicit fallback indicator.
     *
     * @param host           the IP address or hostname of the server
     * @param tcpPort        the TCP service port
     * @param serverName     the server instance name
     * @param responseTimeMs the round-trip latency in milliseconds (0 for fallback)
     * @param fallback       {@code true} if generated from caller fallback, {@code false} if live-discovered
     * @throws IllegalArgumentException if host is null/blank, or port is invalid
     */
    public DiscoveryResult(String host, int tcpPort, String serverName, long responseTimeMs, boolean fallback) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Host cannot be null or blank");
        }
        this.host = host.trim();
        this.tcpPort = DiscoveryConfig.validatePort(tcpPort);
        this.serverName = (serverName == null || serverName.isBlank()) ? DiscoveryConfig.DEFAULT_SERVER_NAME : serverName.trim();
        this.responseTimeMs = Math.max(0, responseTimeMs);
        this.fallback = fallback;
    }

    /**
     * Creates a fallback DiscoveryResult pointing to localhost and default TCP port 9090.
     *
     * @return fallback DiscoveryResult for 127.0.0.1:9090
     */
    public static DiscoveryResult createDefaultFallback() {
        return new DiscoveryResult("127.0.0.1", 9090, "DefaultFallback", 0, true);
    }

    /**
     * Creates a fallback DiscoveryResult with caller-specified coordinates.
     *
     * @param host fallback host address
     * @param port fallback TCP port
     * @return fallback DiscoveryResult
     */
    public static DiscoveryResult createFallback(String host, int port) {
        return new DiscoveryResult(host, port, "ConfiguredFallback", 0, true);
    }

    /**
     * Returns the discovered server IP address or hostname.
     *
     * @return server host address
     */
    public String getHost() {
        return host;
    }

    /**
     * Returns the actual active TCP listening port advertised by the central server.
     *
     * @return TCP service port
     */
    public int getTcpPort() {
        return tcpPort;
    }

    /**
     * Convenience alias for {@link #getTcpPort()}.
     *
     * @return TCP service port
     */
    public int getPort() {
        return tcpPort;
    }

    /**
     * Returns the server instance identifier.
     *
     * @return server name
     */
    public String getServerName() {
        return serverName;
    }

    /**
     * Returns the round-trip network response latency in milliseconds.
     *
     * @return latency in milliseconds
     */
    public long getResponseTimeMs() {
        return responseTimeMs;
    }

    /**
     * Returns whether this result was resolved via caller fallback rather than live UDP discovery.
     *
     * @return {@code true} if fallback coordinates, {@code false} if live broadcast discovery
     */
    public boolean isFallback() {
        return fallback;
    }

    /**
     * Returns the endpoint formatted as {@code "host:port"}.
     *
     * @return formatted endpoint string
     */
    public String toEndpointString() {
        return host + ":" + tcpPort;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DiscoveryResult that = (DiscoveryResult) o;
        return tcpPort == that.tcpPort &&
                fallback == that.fallback &&
                Objects.equals(host, that.host) &&
                Objects.equals(serverName, that.serverName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(host, tcpPort, serverName, fallback);
    }

    @Override
    public String toString() {
        return "DiscoveryResult{" +
                "host='" + host + '\'' +
                ", tcpPort=" + tcpPort +
                ", serverName='" + serverName + '\'' +
                ", responseTimeMs=" + responseTimeMs +
                ", fallback=" + fallback +
                '}';
    }
}
