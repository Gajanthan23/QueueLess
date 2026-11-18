package com.queueless.client;

import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.FrameReader;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.Response;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Lightweight, test-only mock TCP server for testing {@link TcpClient},
 * {@link CustomerClient}, and {@link StaffClient} independently of the production NIO server.
 */
class MockTcpServer implements AutoCloseable {

    private final ServerSocket serverSocket;
    private final ExecutorService executor;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final List<Request> receivedRequests = new CopyOnWriteArrayList<>();

    private volatile Function<Request, Response> requestHandler = MockTcpServer::defaultHandler;
    private volatile boolean splitResponseIntoChunks = false;
    private volatile boolean disconnectImmediatelyOnRequest = false;
    private volatile long responseDelayMs = 0L;

    MockTcpServer() throws IOException {
        this.serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        this.executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "mock-tcp-server-worker");
            t.setDaemon(true);
            return t;
        });
        this.executor.submit(this::acceptLoop);
    }

    int getPort() {
        return serverSocket.getLocalPort();
    }

    String getHost() {
        return "127.0.0.1";
    }

    List<Request> getReceivedRequests() {
        return receivedRequests;
    }

    void setRequestHandler(Function<Request, Response> requestHandler) {
        this.requestHandler = requestHandler;
    }

    void setSplitResponseIntoChunks(boolean splitResponseIntoChunks) {
        this.splitResponseIntoChunks = splitResponseIntoChunks;
    }

    void setDisconnectImmediatelyOnRequest(boolean disconnectImmediatelyOnRequest) {
        this.disconnectImmediatelyOnRequest = disconnectImmediatelyOnRequest;
    }

    void setResponseDelayMs(long responseDelayMs) {
        this.responseDelayMs = responseDelayMs;
    }

    private void acceptLoop() {
        while (running.get() && !serverSocket.isClosed()) {
            try {
                Socket clientSocket = serverSocket.accept();
                executor.submit(() -> handleClient(clientSocket));
            } catch (IOException ignored) {
                if (!running.get()) {
                    break;
                }
            }
        }
    }

    private void handleClient(Socket clientSocket) {
        try (Socket socket = clientSocket) {
            socket.setTcpNoDelay(true);
            FrameReader reader = new FrameReader(socket.getInputStream());
            OutputStream outputStream = socket.getOutputStream();

            String rawFrame;
            while (running.get() && (rawFrame = reader.readFrame()) != null) {
                Request request = MessageProtocol.deserializeRequest(rawFrame);
                receivedRequests.add(request);

                if (disconnectImmediatelyOnRequest) {
                    socket.close();
                    return;
                }

                if (responseDelayMs > 0) {
                    Thread.sleep(responseDelayMs);
                }

                Response response = requestHandler.apply(request);
                String framedResponse = MessageProtocol.serializeFramedResponse(response);
                byte[] bytes = framedResponse.getBytes(StandardCharsets.UTF_8);

                if (splitResponseIntoChunks && bytes.length > 10) {
                    int firstSplit = bytes.length / 3;
                    int secondSplit = (bytes.length * 2) / 3;
                    outputStream.write(bytes, 0, firstSplit);
                    outputStream.flush();
                    Thread.sleep(20);
                    outputStream.write(bytes, firstSplit, secondSplit - firstSplit);
                    outputStream.flush();
                    Thread.sleep(20);
                    outputStream.write(bytes, secondSplit, bytes.length - secondSplit);
                    outputStream.flush();
                } else {
                    outputStream.write(bytes);
                    outputStream.flush();
                }
            }
        } catch (Exception ignored) {
            // Client disconnected or server shutting down
        }
    }

    private static Response defaultHandler(Request request) {
        String reqId = request.getRequestId();
        Map<String, Object> payload = new LinkedHashMap<>();
        return switch (request.getType()) {
            case JOIN_QUEUE -> {
                payload.put("tokenNumber", "A025");
                payload.put("serviceId", request.getPayloadString("serviceId"));
                payload.put("position", 5);
                payload.put("estimatedWaitingTime", 20);
                yield Response.success(reqId, "Successfully joined queue", payload);
            }
            case GET_TOKEN_INFO -> {
                payload.put("tokenNumber", request.getPayloadString("tokenNumber"));
                payload.put("serviceId", "REGISTRATION");
                payload.put("status", "WAITING");
                payload.put("position", 3);
                yield Response.success(reqId, "Token info retrieved", payload);
            }
            case GET_QUEUE_POSITION -> {
                payload.put("tokenNumber", request.getPayloadString("tokenNumber"));
                payload.put("position", 3);
                yield Response.success(reqId, "Queue position retrieved", payload);
            }
            case GET_ESTIMATED_WAIT_TIME -> {
                payload.put("tokenNumber", request.getPayloadString("tokenNumber"));
                payload.put("estimatedWaitingTime", 12);
                yield Response.success(reqId, "Estimated waiting time retrieved", payload);
            }
            case GET_QUEUE_STATUS -> {
                payload.put("serviceId", request.getPayloadString("serviceId"));
                payload.put("waitingCount", 4);
                payload.put("currentToken", "A021");
                yield Response.success(reqId, "Queue status retrieved", payload);
            }
            case GET_WAITING_QUEUE -> {
                payload.put("serviceId", request.getPayloadString("serviceId"));
                payload.put("waitingCount", 3);
                payload.put("waitingTokens", List.of("A023", "A024", "A025"));
                yield Response.success(reqId, "Waiting queue retrieved", payload);
            }
            case CALL_NEXT_TOKEN -> {
                payload.put("serviceId", request.getPayloadString("serviceId"));
                payload.put("counterId", request.getPayloadString("counterId"));
                payload.put("calledToken", "A023");
                yield Response.success(reqId, "Next token called", payload);
            }
            case MARK_TOKEN_SERVED -> {
                payload.put("tokenNumber", request.getPayloadString("tokenNumber"));
                payload.put("counterId", request.getPayloadString("counterId"));
                payload.put("tokenStatus", "SERVED");
                yield Response.success(reqId, "Token marked as served", payload);
            }
            case SKIP_TOKEN -> {
                payload.put("tokenNumber", request.getPayloadString("tokenNumber"));
                payload.put("counterId", request.getPayloadString("counterId"));
                payload.put("tokenStatus", "SKIPPED");
                yield Response.success(reqId, "Token skipped", payload);
            }
            case PING -> Response.success(reqId, "PONG", payload);
        };
    }

    @Override
    public void close() {
        running.set(false);
        try {
            serverSocket.close();
        } catch (IOException ignored) {
            // Ignore close failure
        }
        executor.shutdownNow();
    }
}
