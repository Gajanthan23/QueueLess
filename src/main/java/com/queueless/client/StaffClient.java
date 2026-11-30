package com.queueless.client;

import com.queueless.client.TcpClient.TcpClientException;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.network.discovery.DiscoveryClient;
import com.queueless.network.discovery.DiscoveryResult;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Entry point and high-level TCP client API for the QueueLess Staff Client application.
 * <p>
 * Enables service counter staff to discover or connect to the central server, inspect waiting queues,
 * call the next customer token, mark tokens as served, skip absent tokens, and query queue status.
 * </p>
 */
public class StaffClient implements AutoCloseable {

    private final TcpClient tcpClient;
    private String lastServerError;

    /**
     * Creates a StaffClient using the default server endpoint ({@code 127.0.0.1:9090}).
     */
    public StaffClient() {
        this(new TcpClient());
    }

    /**
     * Creates a StaffClient configured for a specific server host and port.
     *
     * @param host server hostname or IP address
     * @param port server TCP port
     */
    public StaffClient(String host, int port) {
        this(new TcpClient(host, port));
    }

    /**
     * Creates a StaffClient with custom host, port, and timeout configuration.
     *
     * @param host             server hostname or IP address
     * @param port             server TCP port
     * @param connectTimeoutMs connection timeout in milliseconds
     * @param readTimeoutMs    socket read timeout in milliseconds
     */
    public StaffClient(String host, int port, int connectTimeoutMs, int readTimeoutMs) {
        this(new TcpClient(host, port, connectTimeoutMs, readTimeoutMs));
    }

    /**
     * Creates a StaffClient wrapping an existing {@link TcpClient} instance.
     *
     * @param tcpClient underlying TCP client transport
     */
    public StaffClient(TcpClient tcpClient) {
        this.tcpClient = Objects.requireNonNull(tcpClient, "tcpClient cannot be null");
    }

    /**
     * Creates an unconnected {@code StaffClient} from a resolved {@link DiscoveryResult}.
     *
     * @param discoveryResult discovered or fallback server endpoint
     * @return new {@code StaffClient} configured with the discovered host and TCP port
     */
    public static StaffClient fromDiscoveryResult(DiscoveryResult discoveryResult) {
        Objects.requireNonNull(discoveryResult, "discoveryResult cannot be null");
        return new StaffClient(discoveryResult.getHost(), discoveryResult.getTcpPort());
    }

    /**
     * Discovers an active QueueLess server on the local network using a default
     * {@link DiscoveryClient} and establishes a TCP connection.
     *
     * @return connected {@code StaffClient}
     * @throws TcpClientException if discovery times out or the TCP connection fails
     */
    public static StaffClient discoverAndConnect() {
        return discoverAndConnect(new DiscoveryClient());
    }

    /**
     * Discovers an active QueueLess server using the supplied {@link DiscoveryClient}
     * and establishes a TCP connection without hardcoding any server IP address.
     *
     * @param discoveryClient configured UDP discovery client
     * @return connected {@code StaffClient}
     * @throws TcpClientException if discovery times out or the TCP connection fails
     */
    public static StaffClient discoverAndConnect(DiscoveryClient discoveryClient) {
        Objects.requireNonNull(discoveryClient, "discoveryClient cannot be null");
        Optional<DiscoveryResult> resultOpt = discoveryClient.discoverServer();
        if (resultOpt.isEmpty()) {
            throw new TcpClientException(
                    "UDP broadcast discovery timed out after " + discoveryClient.getTotalTimeoutMs()
                            + " ms: no active QueueLess server found on the local network");
        }
        StaffClient client = fromDiscoveryResult(resultOpt.get());
        client.connect();
        return client;
    }

    /**
     * Attempts UDP broadcast server discovery using a default {@link DiscoveryClient},
     * falling back to the caller-supplied manual host and TCP port if discovery times out,
     * and establishes a TCP connection.
     *
     * @param fallbackHost manual fallback server hostname or IP address
     * @param fallbackPort manual fallback server TCP port
     * @return connected {@code StaffClient}
     * @throws TcpClientException if the TCP connection fails
     */
    public static StaffClient discoverAndConnectWithFallback(String fallbackHost, int fallbackPort) {
        return discoverAndConnectWithFallback(new DiscoveryClient(), fallbackHost, fallbackPort);
    }

    /**
     * Attempts UDP broadcast server discovery using the supplied {@link DiscoveryClient},
     * falling back to the caller-supplied manual host and TCP port if discovery times out,
     * and establishes a TCP connection.
     *
     * @param discoveryClient configured UDP discovery client
     * @param fallbackHost    manual fallback server hostname or IP address
     * @param fallbackPort    manual fallback server TCP port
     * @return connected {@code StaffClient}
     * @throws TcpClientException if the TCP connection fails
     */
    public static StaffClient discoverAndConnectWithFallback(
            DiscoveryClient discoveryClient,
            String fallbackHost,
            int fallbackPort
    ) {
        Objects.requireNonNull(discoveryClient, "discoveryClient cannot be null");
        DiscoveryResult endpoint = discoveryClient.discoverWithFallback(fallbackHost, fallbackPort);
        StaffClient client = fromDiscoveryResult(endpoint);
        client.connect();
        return client;
    }

    /**
     * Connects to the QueueLess central server.
     *
     * @throws TcpClientException if connection establishment fails
     */
    public void connect() {
        tcpClient.connect();
    }

    /**
     * Checks whether the staff client is currently connected to the server.
     *
     * @return {@code true} if connected, {@code false} otherwise
     */
    public boolean isConnected() {
        return tcpClient.isConnected();
    }

    /**
     * Sends a {@link RequestType#GET_WAITING_QUEUE} request for the specified service.
     *
     * @param serviceId identifier of the service queue (e.g., {@code "REGISTRATION"})
     * @return the server's {@link Response} containing waiting tokens and queue length
     */
    public Response requestWaitingQueue(String serviceId) {
        requireNonBlank(serviceId, "serviceId");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("serviceId", serviceId.trim());

        return executeRequest(new Request(RequestType.GET_WAITING_QUEUE, payload));
    }

    /**
     * Sends a {@link RequestType#CALL_NEXT_TOKEN} request for a service counter.
     *
     * @param serviceId identifier of the service queue
     * @param counterId identifier of the staff counter (e.g., {@code "COUNTER-1"})
     * @return the server's {@link Response} containing the called token details
     */
    public Response callNextToken(String serviceId, String counterId) {
        requireNonBlank(serviceId, "serviceId");
        requireNonBlank(counterId, "counterId");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("serviceId", serviceId.trim());
        payload.put("counterId", counterId.trim());

        return executeRequest(new Request(RequestType.CALL_NEXT_TOKEN, payload));
    }

    /**
     * Sends a {@link RequestType#MARK_TOKEN_SERVED} request once a customer has been served.
     *
     * @param tokenNumber token number that was served
     * @param counterId   identifier of the staff counter
     * @return the server's {@link Response} confirming completion
     */
    public Response markTokenServed(String tokenNumber, String counterId) {
        requireNonBlank(tokenNumber, "tokenNumber");
        requireNonBlank(counterId, "counterId");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tokenNumber", tokenNumber.trim());
        payload.put("counterId", counterId.trim());

        return executeRequest(new Request(RequestType.MARK_TOKEN_SERVED, payload));
    }

    /**
     * Sends a {@link RequestType#SKIP_TOKEN} request when a customer does not appear at the counter.
     *
     * @param tokenNumber token number to skip
     * @param counterId   identifier of the staff counter
     * @return the server's {@link Response} confirming the token was skipped
     */
    public Response skipToken(String tokenNumber, String counterId) {
        return skipToken(tokenNumber, counterId, null);
    }

    /**
     * Sends a {@link RequestType#SKIP_TOKEN} request with an optional reason.
     *
     * @param tokenNumber token number to skip
     * @param counterId   identifier of the staff counter
     * @param reason      optional reason for skipping the token (may be null)
     * @return the server's {@link Response} confirming the token was skipped
     */
    public Response skipToken(String tokenNumber, String counterId, String reason) {
        requireNonBlank(tokenNumber, "tokenNumber");
        requireNonBlank(counterId, "counterId");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tokenNumber", tokenNumber.trim());
        payload.put("counterId", counterId.trim());
        if (reason != null && !reason.isBlank()) {
            payload.put("reason", reason.trim());
        }

        return executeRequest(new Request(RequestType.SKIP_TOKEN, payload));
    }

    /**
     * Sends a {@link RequestType#GET_QUEUE_STATUS} request for the specified service queue.
     *
     * @param serviceId identifier of the service queue
     * @return the server's {@link Response} containing queue status metrics
     */
    public Response requestQueueStatus(String serviceId) {
        requireNonBlank(serviceId, "serviceId");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("serviceId", serviceId.trim());

        return executeRequest(new Request(RequestType.GET_QUEUE_STATUS, payload));
    }

    /**
     * Verifies that a server response succeeded, throwing a {@link TcpClientException} if the server
     * returned an {@code ERROR} status.
     *
     * @param response the server response to verify
     * @return the same response if successful
     * @throws TcpClientException if the response has {@code ERROR} status
     */
    public Response requireSuccess(Response response) {
        Objects.requireNonNull(response, "response cannot be null");
        if (response.isError()) {
            throw new TcpClientException("Server returned error for request "
                    + response.getRequestId() + ": " + response.getMessage());
        }
        return response;
    }

    /**
     * Returns the error message from the most recent request if it resulted in a server error,
     * or {@code null} if the last request succeeded.
     *
     * @return last server error message or {@code null}
     */
    public String getLastServerError() {
        return lastServerError;
    }

    /**
     * Returns the underlying {@link TcpClient} instance.
     *
     * @return underlying TCP client
     */
    public TcpClient getTcpClient() {
        return tcpClient;
    }

    /**
     * Closes the underlying TCP connection.
     */
    @Override
    public void close() {
        tcpClient.close();
    }

    private Response executeRequest(Request request) {
        Response response = tcpClient.sendRequest(request);
        if (response.isError()) {
            this.lastServerError = response.getMessage();
        } else {
            this.lastServerError = null;
        }
        return response;
    }

    private static void requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " cannot be null or blank");
        }
    }

    /**
     * Launches the QueueLess Staff Client application.
     *
     * @param args command-line arguments (not currently used)
     */
    public static void main(String[] args) {
        System.out.println("QueueLess Staff Client initialized. Ready to manage service counter queues.");
    }
}
