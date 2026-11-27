package com.queueless.queue;

import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.Response;

import java.util.Map;
import java.util.Objects;

/**
 * Queue-side protocol adapter for all nine queue operations plus PING.
 * Share one handler/QueueManager across server sessions. This class performs no
 * socket I/O, discovery or announcements; the server owns transport and invokes
 * its publisher after a successful CALL_NEXT_TOKEN response.
 *
 * <p>Call handle only after a complete UTF-8 frame has been deserialized.
 * Expected protocol, domain and arithmetic errors become correlated ERROR
 * responses. Payload fields must have their documented JSON string types.</p>
 */
public final class QueueRequestHandler {
    private static final System.Logger LOGGER = System.getLogger(QueueRequestHandler.class.getName());
    private final QueueManager queueManager;

    public QueueRequestHandler(QueueManager queueManager) {
        this.queueManager = Objects.requireNonNull(queueManager, "queueManager cannot be null");
    }

    public Response handle(Request request) {
        Objects.requireNonNull(request, "request cannot be null");
        try {
            MessageProtocol.validateRequestPayload(request);
            return switch (request.getType()) {
                case JOIN_QUEUE -> Response.success(request.getRequestId(), "Successfully joined queue",
                        queueManager.joinQueue(requiredString(request, "customerName"),
                                requiredString(request, "serviceId")).toPayload());
                case GET_TOKEN_INFO -> Response.success(request.getRequestId(), "Token info retrieved",
                        queueManager.getTokenInfo(requiredString(request, "tokenNumber")).toPayload());
                case GET_QUEUE_POSITION -> {
                    String token = requiredString(request, "tokenNumber");
                    yield Response.success(request.getRequestId(), "Queue position retrieved",
                            Map.of("tokenNumber", token, "position", queueManager.getQueuePosition(token)));
                }
                case GET_ESTIMATED_WAIT_TIME -> {
                    String token = requiredString(request, "tokenNumber");
                    int minutes = queueManager.getEstimatedWaitingTime(token, optionalString(request, "serviceId"));
                    yield Response.success(request.getRequestId(), "Estimated waiting time retrieved",
                            Map.of("tokenNumber", token, "estimatedWaitingTime", minutes));
                }
                case GET_QUEUE_STATUS -> Response.success(request.getRequestId(), "Queue status retrieved",
                        queueManager.getQueueStatus(requiredString(request, "serviceId")).toPayload());
                case GET_WAITING_QUEUE -> Response.success(request.getRequestId(), "Waiting queue retrieved",
                        queueManager.getWaitingQueue(requiredString(request, "serviceId")).toPayload());
                case CALL_NEXT_TOKEN -> Response.success(request.getRequestId(), "Token called",
                        queueManager.callNextToken(requiredString(request, "serviceId"),
                                requiredString(request, "counterId")).toPayload());
                case MARK_TOKEN_SERVED -> Response.success(request.getRequestId(), "Token marked as served",
                        queueManager.markTokenServed(requiredString(request, "tokenNumber"),
                                requiredString(request, "counterId")).toPayload());
                case SKIP_TOKEN -> Response.success(request.getRequestId(), "Token skipped",
                        queueManager.skipToken(requiredString(request, "tokenNumber"),
                                requiredString(request, "counterId"), optionalString(request, "reason")).toPayload());
                case PING -> Response.success(request.getRequestId(), "PONG", Map.of());
            };
        } catch (MessageProtocol.ProtocolException | IllegalArgumentException
                 | IllegalStateException | ArithmeticException ex) {
            return Response.error(request.getRequestId(), ex.getMessage());
        } catch (RuntimeException ex) {
            LOGGER.log(System.Logger.Level.ERROR, "Unexpected queue request failure", ex);
            return Response.error(request.getRequestId(), "Unable to process queue request");
        }
    }

    private String requiredString(Request request, String key) {
        Object value = request.getPayload().get(key);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new MessageProtocol.ProtocolException("payload." + key + " must be a non-blank string");
        }
        return text.trim();
    }

    private String optionalString(Request request, String key) {
        Object value = request.getPayload().get(key);
        if (value == null) {
            return null;
        }
        if (!(value instanceof String text)) {
            throw new MessageProtocol.ProtocolException("payload." + key + " must be a string when supplied");
        }
        return text;
    }
}
