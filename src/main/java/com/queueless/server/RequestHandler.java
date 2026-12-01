package com.queueless.server;

import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.network.multicast.MulticastManager;
import com.queueless.queue.QueueManager;
import com.queueless.queue.QueueRequestHandler;

import java.util.Map;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * Routes validated {@link Request} messages from the NIO server transport layer to the
 * shared {@link QueueRequestHandler} and {@link QueueManager}.
 *
 * <h2>Queue Manager Lifecycle</h2>
 * <p>A single shared {@link QueueManager} and {@link QueueRequestHandler} instance is maintained
 * for the lifetime of the server and reused across all connected client sessions. Services are
 * configured using {@link #DEFAULT_SERVICE_PREFIXES} and {@link #DEFAULT_AVERAGE_SERVICE_TIME_MINUTES}
 * unless a custom {@link QueueManager} is explicitly configured on server startup.</p>
 *
 * <h2>Multicast Integration</h2>
 * <p>When a {@link RequestType#CALL_NEXT_TOKEN} request succeeds, the active
 * {@link MulticastManager} broadcasts a {@code TOKEN_CALLED} announcement to the configured
 * UDP multicast group ({@code 230.0.0.1:8889}). Failed queue operations never trigger
 * multicast announcements.</p>
 *
 * @author Tharusha – Java NIO Central Server
 * @author Madhushan – Queue Management Integration
 * @author Dehami – UDP Multicast Announcements Integration
 */
public final class RequestHandler {

    private static final Logger LOGGER = Logger.getLogger(RequestHandler.class.getName());

    /**
     * Default service identifiers and unique uppercase token prefixes configured at server startup.
     */
    public static final Map<String, String> DEFAULT_SERVICE_PREFIXES = Map.of(
            "REGISTRATION", "A",
            "CASHIER", "B",
            "ADVISORY", "C"
    );

    /**
     * Default average service time per customer in minutes.
     */
    public static final int DEFAULT_AVERAGE_SERVICE_TIME_MINUTES = 5;

    private static volatile QueueManager sharedQueueManager = createDefaultQueueManager();
    private static volatile QueueRequestHandler sharedQueueRequestHandler =
            new QueueRequestHandler(sharedQueueManager);
    private static volatile MulticastManager sharedMulticastManager = MulticastManager.getInstance();

    private RequestHandler() {
        // Utility class — not instantiated
    }

    /**
     * Creates a new {@link QueueManager} initialized with the default service prefixes and
     * default average service time.
     *
     * @return a new default-configured {@link QueueManager}
     */
    public static QueueManager createDefaultQueueManager() {
        return new QueueManager(DEFAULT_SERVICE_PREFIXES, DEFAULT_AVERAGE_SERVICE_TIME_MINUTES);
    }

    /**
     * Configures the shared server-wide {@link QueueManager} and its corresponding
     * {@link QueueRequestHandler}.
     *
     * @param queueManager the shared queue manager to use for the server's lifetime
     */
    public static synchronized void configure(QueueManager queueManager) {
        Objects.requireNonNull(queueManager, "queueManager cannot be null");
        sharedQueueManager = queueManager;
        sharedQueueRequestHandler = new QueueRequestHandler(queueManager);
    }

    /**
     * Configures the {@link MulticastManager} used to publish real-time announcements
     * when {@link RequestType#CALL_NEXT_TOKEN} succeeds.
     *
     * @param multicastManager multicast publisher instance (or {@code null} to disable)
     */
    public static synchronized void setMulticastManager(MulticastManager multicastManager) {
        sharedMulticastManager = multicastManager;
    }

    /**
     * Returns the configured {@link MulticastManager}.
     *
     * @return active multicast manager
     */
    public static MulticastManager getMulticastManager() {
        return sharedMulticastManager;
    }

    /**
     * Resets the shared server-wide {@link QueueManager} to a fresh default instance.
     */
    public static synchronized void reset() {
        configure(createDefaultQueueManager());
    }

    /**
     * Returns the active shared {@link QueueManager}.
     *
     * @return shared queue manager
     */
    public static QueueManager getQueueManager() {
        return sharedQueueManager;
    }

    /**
     * Returns the active shared {@link QueueRequestHandler}.
     *
     * @return shared queue request handler
     */
    public static QueueRequestHandler getQueueRequestHandler() {
        return sharedQueueRequestHandler;
    }

    /**
     * Dispatches {@code request} to the shared {@link QueueRequestHandler} and returns
     * the correlated protocol {@link Response}.
     *
     * <p>This method never throws: any domain, validation, or unexpected runtime error is
     * converted into a correlated {@code ERROR} response so the NIO selector loop is never
     * interrupted.</p>
     *
     * @param request a parsed {@link Request}
     * @return a correlated {@link Response} to send back to the client
     */
    public static Response handle(Request request) {
        return handle(request, sharedQueueRequestHandler);
    }

    /**
     * Dispatches {@code request} to the specified {@link QueueRequestHandler} instance.
     *
     * @param request             a parsed {@link Request}
     * @param queueRequestHandler the queue request handler to execute against
     * @return a correlated {@link Response} to send back to the client
     */
    public static Response handle(Request request, QueueRequestHandler queueRequestHandler) {
        if (request == null) {
            return Response.error("unknown", "Request cannot be null");
        }
        QueueRequestHandler activeHandler = queueRequestHandler != null
                ? queueRequestHandler
                : sharedQueueRequestHandler;

        try {
            Response response = activeHandler.handle(request);

            if (request.getType() == RequestType.CALL_NEXT_TOKEN && response.isSuccess()) {
                String calledToken = response.getPayloadString("calledToken");
                String serviceId = response.getPayloadString("serviceId");
                String counterId = response.getPayloadString("counterId");
                LOGGER.info("[RequestHandler] CALL_NEXT_TOKEN succeeded — token="
                        + calledToken + ", service=" + serviceId + ", counter=" + counterId);

                MulticastManager publisher = sharedMulticastManager;
                if (publisher != null && publisher.isRunning()) {
                    publisher.announce(calledToken, serviceId, counterId);
                }
            }

            return response;
        } catch (Exception e) {
            LOGGER.severe("[RequestHandler] Unexpected error handling " + request.getType() + ": " + e.getMessage());
            return Response.error(request.getRequestId(), "Internal server error: " + e.getMessage());
        }
    }
}
