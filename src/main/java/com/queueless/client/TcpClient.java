package com.queueless.client;

import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.FrameReader;
import com.queueless.common.MessageProtocol.ProtocolException;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.Response;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Objects;

/**
 * Low-level TCP client responsible for managing a socket connection to the QueueLess central server
 * and exchanging newline-delimited UTF-8 JSON requests and responses.
 * <p>
 * Supports multiple sequential request/response interactions over a single persistent TCP connection,
 * configurable connection and read timeouts, automatic resource cleanup, and strict request-ID correlation.
 * </p>
 */
public class TcpClient implements AutoCloseable {

    public static final String DEFAULT_HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 9090;
    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 5_000;
    public static final int DEFAULT_READ_TIMEOUT_MS = 5_000;

    private final String host;
    private final int port;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;

    private Socket socket;
    private OutputStream outputStream;
    private FrameReader frameReader;

    /**
     * Creates a TCP client configured with the default localhost address ({@code 127.0.0.1:9090})
     * and default 5-second timeouts.
     */
    public TcpClient() {
        this(DEFAULT_HOST, DEFAULT_PORT, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);
    }

    /**
     * Creates a TCP client for the specified server host and port with default 5-second timeouts.
     *
     * @param host server hostname or IP address
     * @param port server TCP port (1-65535)
     */
    public TcpClient(String host, int port) {
        this(host, port, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);
    }

    /**
     * Creates a TCP client with custom server endpoint and timeout settings.
     *
     * @param host             server hostname or IP address
     * @param port             server TCP port (1-65535)
     * @param connectTimeoutMs connection establishment timeout in milliseconds
     * @param readTimeoutMs    socket read timeout ({@code SO_TIMEOUT}) in milliseconds
     */
    public TcpClient(String host, int port, int connectTimeoutMs, int readTimeoutMs) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Server host cannot be null or blank");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Server port must be between 1 and 65535, got: " + port);
        }
        if (connectTimeoutMs < 0) {
            throw new IllegalArgumentException("Connect timeout cannot be negative");
        }
        if (readTimeoutMs < 0) {
            throw new IllegalArgumentException("Read timeout cannot be negative");
        }
        this.host = host.trim();
        this.port = port;
        this.connectTimeoutMs = connectTimeoutMs;
        this.readTimeoutMs = readTimeoutMs;
    }

    /**
     * Establishes a TCP connection to the configured server endpoint.
     *
     * @throws TcpClientException if the connection is refused, times out, or fails due to an I/O error
     */
    public synchronized void connect() {
        if (isConnected()) {
            return;
        }
        Socket candidate = new Socket();
        try {
            candidate.setTcpNoDelay(true);
            candidate.setKeepAlive(true);
            candidate.setSoTimeout(readTimeoutMs);
            candidate.connect(new InetSocketAddress(host, port), connectTimeoutMs);
            this.socket = candidate;
            this.outputStream = candidate.getOutputStream();
            this.frameReader = new FrameReader(candidate.getInputStream());
        } catch (SocketTimeoutException ex) {
            closeQuietly(candidate);
            throw new TcpClientException(
                    "Connection to QueueLess server at " + host + ":" + port + " timed out after " + connectTimeoutMs + " ms",
                    ex
            );
        } catch (IOException ex) {
            closeQuietly(candidate);
            throw new TcpClientException(
                    "Failed to connect to QueueLess server at " + host + ":" + port + ": " + ex.getMessage(),
                    ex
            );
        }
    }

    /**
     * Checks whether the client currently holds an open TCP connection.
     *
     * @return {@code true} if connected and open, {@code false} otherwise
     */
    public synchronized boolean isConnected() {
        return socket != null
                && socket.isConnected()
                && !socket.isClosed()
                && !socket.isInputShutdown()
                && !socket.isOutputShutdown();
    }

    /**
     * Sends a validated request over the open TCP connection and waits for the matching server response.
     *
     * @param request the protocol request to send
     * @return the correlated protocol response from the server
     * @throws ProtocolException  if the request fails validation or the server returns malformed JSON
     * @throws TcpClientException if the client is not connected, a timeout occurs, the server disconnects,
     *                            or the response ID does not match the request ID
     */
    public synchronized Response sendRequest(Request request) {
        Objects.requireNonNull(request, "Request cannot be null");
        MessageProtocol.validateRequestPayload(request);

        if (!isConnected()) {
            throw new TcpClientException("TCP client is not connected to server " + host + ":" + port);
        }

        try {
            String requestJson = MessageProtocol.serializeRequest(request);
            MessageProtocol.writeFramedMessage(outputStream, requestJson);

            String rawResponse = frameReader.readFrame();
            if (rawResponse == null) {
                close();
                throw new TcpClientException("Server at " + host + ":" + port + " closed the connection before sending a response");
            }

            Response response = MessageProtocol.deserializeResponse(rawResponse);
            if (!request.getRequestId().equals(response.getRequestId())) {
                throw new TcpClientException(
                        "Response requestId mismatch: expected '" + request.getRequestId()
                                + "' but received '" + response.getRequestId() + "'"
                );
            }
            return response;
        } catch (SocketTimeoutException ex) {
            throw new TcpClientException(
                    "Timed out after " + readTimeoutMs + " ms waiting for response to request " + request.getRequestId(),
                    ex
            );
        } catch (IOException ex) {
            close();
            throw new TcpClientException(
                    "Communication failure with server at " + host + ":" + port + ": " + ex.getMessage(),
                    ex
            );
        }
    }

    /**
     * Closes the underlying TCP socket and releases associated stream resources.
     */
    @Override
    public synchronized void close() {
        closeQuietly(this.socket);
        this.socket = null;
        this.outputStream = null;
        this.frameReader = null;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    private static void closeQuietly(Socket socketToClose) {
        if (socketToClose != null && !socketToClose.isClosed()) {
            try {
                socketToClose.close();
            } catch (IOException ignored) {
                // Ignore secondary close failure
            }
        }
    }

    /**
     * Exception representing TCP connection, timeout, disconnection, or server-level errors.
     */
    public static class TcpClientException extends RuntimeException {
        public TcpClientException(String message) {
            super(message);
        }

        public TcpClientException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
