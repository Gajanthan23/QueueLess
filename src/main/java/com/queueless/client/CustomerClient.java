package com.queueless.client;

import com.queueless.client.TcpClient.TcpClientException;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.network.AnnouncementMessage;
import com.queueless.network.MulticastConfig;
import com.queueless.network.MulticastListener;
import com.queueless.network.discovery.DiscoveryClient;
import com.queueless.network.discovery.DiscoveryResult;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Entry point and high-level TCP client API for the QueueLess Customer Client application.
 * <p>
 * Enables customers to discover or connect to the QueueLess server, join virtual service queues,
 * query token information, check current queue positions and estimated waiting times,
 * and inspect overall service queue status.
 * </p>
 */
public class CustomerClient implements AutoCloseable {

    private final TcpClient tcpClient;
    private String lastServerError;
    private MulticastListener multicastListener;

    /**
     * Creates a CustomerClient using the default server endpoint ({@code 127.0.0.1:9090}).
     */
    public CustomerClient() {
        this(new TcpClient());
    }

    /**
     * Creates a CustomerClient configured for a specific server host and port.
     *
     * @param host server hostname or IP address
     * @param port server TCP port
     */
    public CustomerClient(String host, int port) {
        this(new TcpClient(host, port));
    }

    /**
     * Creates a CustomerClient with custom host, port, and timeout configuration.
     *
     * @param host             server hostname or IP address
     * @param port             server TCP port
     * @param connectTimeoutMs connection timeout in milliseconds
     * @param readTimeoutMs    socket read timeout in milliseconds
     */
    public CustomerClient(String host, int port, int connectTimeoutMs, int readTimeoutMs) {
        this(new TcpClient(host, port, connectTimeoutMs, readTimeoutMs));
    }

    /**
     * Creates a CustomerClient wrapping an existing {@link TcpClient} instance.
     *
     * @param tcpClient underlying TCP client transport
     */
    public CustomerClient(TcpClient tcpClient) {
        this.tcpClient = Objects.requireNonNull(tcpClient, "tcpClient cannot be null");
    }

    /**
     * Creates an unconnected {@code CustomerClient} from a resolved {@link DiscoveryResult}.
     *
     * @param discoveryResult discovered or fallback server endpoint
     * @return new {@code CustomerClient} configured with the discovered host and TCP port
     */
    public static CustomerClient fromDiscoveryResult(DiscoveryResult discoveryResult) {
        Objects.requireNonNull(discoveryResult, "discoveryResult cannot be null");
        return new CustomerClient(discoveryResult.getHost(), discoveryResult.getTcpPort());
    }

    /**
     * Discovers an active QueueLess server on the local network using a default
     * {@link DiscoveryClient} and establishes a TCP connection.
     *
     * @return connected {@code CustomerClient}
     * @throws TcpClientException if discovery times out or the TCP connection fails
     */
    public static CustomerClient discoverAndConnect() {
        return discoverAndConnect(new DiscoveryClient());
    }

    /**
     * Discovers an active QueueLess server using the supplied {@link DiscoveryClient}
     * and establishes a TCP connection without hardcoding any server IP address.
     *
     * @param discoveryClient configured UDP discovery client
     * @return connected {@code CustomerClient}
     * @throws TcpClientException if discovery times out or the TCP connection fails
     */
    public static CustomerClient discoverAndConnect(DiscoveryClient discoveryClient) {
        Objects.requireNonNull(discoveryClient, "discoveryClient cannot be null");
        Optional<DiscoveryResult> resultOpt = discoveryClient.discoverServer();
        if (resultOpt.isEmpty()) {
            throw new TcpClientException(
                    "UDP broadcast discovery timed out after " + discoveryClient.getTotalTimeoutMs()
                            + " ms: no active QueueLess server found on the local network");
        }
        CustomerClient client = fromDiscoveryResult(resultOpt.get());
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
     * @return connected {@code CustomerClient}
     * @throws TcpClientException if the TCP connection fails
     */
    public static CustomerClient discoverAndConnectWithFallback(String fallbackHost, int fallbackPort) {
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
     * @return connected {@code CustomerClient}
     * @throws TcpClientException if the TCP connection fails
     */
    public static CustomerClient discoverAndConnectWithFallback(
            DiscoveryClient discoveryClient,
            String fallbackHost,
            int fallbackPort
    ) {
        Objects.requireNonNull(discoveryClient, "discoveryClient cannot be null");
        DiscoveryResult endpoint = discoveryClient.discoverWithFallback(fallbackHost, fallbackPort);
        CustomerClient client = fromDiscoveryResult(endpoint);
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
     * Checks whether the customer client is currently connected to the server.
     *
     * @return {@code true} if connected, {@code false} otherwise
     */
    public boolean isConnected() {
        return tcpClient.isConnected();
    }

    /**
     * Sends a {@link RequestType#JOIN_QUEUE} request for the specified customer and service.
     *
     * @param customerName full name or identifier of the customer
     * @param serviceId    identifier of the target service queue (e.g., {@code "REGISTRATION"})
     * @return the server's {@link Response} containing token details or error description
     */
    public Response joinQueue(String customerName, String serviceId) {
        requireNonBlank(customerName, "customerName");
        requireNonBlank(serviceId, "serviceId");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("customerName", customerName.trim());
        payload.put("serviceId", serviceId.trim());

        return executeRequest(new Request(RequestType.JOIN_QUEUE, payload));
    }

    /**
     * Sends a {@link RequestType#GET_TOKEN_INFO} request for the given virtual token number.
     *
     * @param tokenNumber assigned virtual token number (e.g., {@code "A025"})
     * @return the server's {@link Response} containing token metadata
     */
    public Response requestTokenInfo(String tokenNumber) {
        requireNonBlank(tokenNumber, "tokenNumber");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tokenNumber", tokenNumber.trim());

        return executeRequest(new Request(RequestType.GET_TOKEN_INFO, payload));
    }

    /**
     * Sends a {@link RequestType#GET_QUEUE_POSITION} request for the given token number.
     *
     * @param tokenNumber assigned virtual token number
     * @return the server's {@link Response} containing the current position in the queue
     */
    public Response requestQueuePosition(String tokenNumber) {
        requireNonBlank(tokenNumber, "tokenNumber");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tokenNumber", tokenNumber.trim());

        return executeRequest(new Request(RequestType.GET_QUEUE_POSITION, payload));
    }

    /**
     * Sends a {@link RequestType#GET_ESTIMATED_WAIT_TIME} request for the given token number.
     *
     * @param tokenNumber assigned virtual token number
     * @return the server's {@link Response} containing the estimated waiting time in minutes
     */
    public Response requestEstimatedWaitingTime(String tokenNumber) {
        requireNonBlank(tokenNumber, "tokenNumber");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tokenNumber", tokenNumber.trim());

        return executeRequest(new Request(RequestType.GET_ESTIMATED_WAIT_TIME, payload));
    }

    /**
     * Sends a {@link RequestType#GET_ESTIMATED_WAIT_TIME} request for a token and service.
     *
     * @param tokenNumber assigned virtual token number
     * @param serviceId   service identifier
     * @return the server's {@link Response} containing the estimated waiting time
     */
    public Response requestEstimatedWaitingTime(String tokenNumber, String serviceId) {
        requireNonBlank(tokenNumber, "tokenNumber");
        requireNonBlank(serviceId, "serviceId");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tokenNumber", tokenNumber.trim());
        payload.put("serviceId", serviceId.trim());

        return executeRequest(new Request(RequestType.GET_ESTIMATED_WAIT_TIME, payload));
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
     * Starts listening for real-time UDP multicast announcements using the default multicast configuration.
     *
     * @return the active {@link MulticastListener}
     * @throws IOException if joining the multicast group fails
     */
    public synchronized MulticastListener startAnnouncementListener() throws IOException {
        return startAnnouncementListener(new MulticastConfig());
    }

    /**
     * Starts listening for real-time UDP multicast announcements using custom configuration.
     *
     * @param config multicast group and port settings
     * @return the active {@link MulticastListener}
     * @throws IOException if joining the multicast group fails
     */
    public synchronized MulticastListener startAnnouncementListener(MulticastConfig config) throws IOException {
        if (multicastListener == null || !multicastListener.isRunning()) {
            multicastListener = new MulticastListener(config, null);
            multicastListener.start();
        }
        return multicastListener;
    }

    /**
     * Subscribes to all real-time queue announcements distributed over UDP multicast.
     * Automatically initializes the multicast listener if not already started.
     *
     * @param callback consumer invoked on incoming announcements
     * @return subscription handle to cancel
     * @throws IOException if starting the multicast listener fails
     */
    public synchronized MulticastListener.Subscription subscribeToAnnouncements(Consumer<AnnouncementMessage> callback) throws IOException {
        startAnnouncementListener();
        return multicastListener.subscribe(callback);
    }

    /**
     * Subscribes to real-time announcements specifically matching the customer's virtual token number.
     * Notifies customer when their token is called to a counter, served, or skipped.
     * Automatically initializes the multicast listener if not already started.
     *
     * @param tokenNumber customer token number to monitor (e.g. "A014")
     * @param callback    consumer invoked when this token is announced
     * @return subscription handle to cancel
     * @throws IOException if starting the multicast listener fails
     */
    public synchronized MulticastListener.Subscription subscribeToTokenAnnouncements(String tokenNumber, Consumer<AnnouncementMessage> callback) throws IOException {
        requireNonBlank(tokenNumber, "tokenNumber");
        startAnnouncementListener();
        return multicastListener.subscribeToToken(tokenNumber, callback);
    }

    /**
     * Subscribes to real-time announcements for a specific service queue.
     * Automatically initializes the multicast listener if not already started.
     *
     * @param serviceId service queue identifier to monitor (e.g. "REGISTRATION")
     * @param callback  consumer invoked on matching announcements
     * @return subscription handle to cancel
     * @throws IOException if starting the multicast listener fails
     */
    public synchronized MulticastListener.Subscription subscribeToServiceAnnouncements(String serviceId, Consumer<AnnouncementMessage> callback) throws IOException {
        requireNonBlank(serviceId, "serviceId");
        startAnnouncementListener();
        return multicastListener.subscribeToService(serviceId, callback);
    }

    /**
     * Stops and releases the UDP multicast announcement listener if active.
     */
    public synchronized void stopAnnouncementListener() {
        if (multicastListener != null) {
            try {
                multicastListener.close();
            } finally {
                multicastListener = null;
            }
        }
    }

    /**
     * Returns the active {@link MulticastListener}, or {@code null} if not started.
     *
     * @return active multicast listener or null
     */
    public synchronized MulticastListener getMulticastListener() {
        return multicastListener;
    }

    /**
     * Closes the underlying TCP connection and stops any active multicast listener.
     */
    @Override
    public void close() {
        stopAnnouncementListener();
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
     * Launches the QueueLess Customer Client application.
     *
     * @param args command-line arguments (not currently used)
     */
    public static void main(String[] args) {
        System.out.println("QueueLess Customer Client initialized. Ready to connect to the virtual queue service.");
    }
}
