package com.queueless.server;

import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.Response;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Routes a validated {@link Request} to the correct queue-management operation and
 * constructs the matching {@link Response}.
 *
 * <h2>Stub / placeholder behaviour</h2>
 * <p>The queue-management module ({@code com.queueless.queue.QueueManager}) is owned by
 * <strong>Madhushan</strong> and is not yet available. Until that module is merged, every
 * handler returns a clearly-labelled {@code SUCCESS} stub response so that:
 * <ul>
 *   <li>The NIO server compiles and runs end-to-end.</li>
 *   <li>Gajanthan's TCP client integration tests can exercise the full network path.</li>
 *   <li>Stress tests can run without real queue logic.</li>
 * </ul>
 * When Madhushan's branch is merged, replace each {@code stubPayload(...)} call with the
 * real {@code QueueManager.getInstance().xxx()} call and remove the stub helper.</p>
 *
 * <h2>Multicast hook</h2>
 * <p>The {@link com.queueless.server.RequestHandler#handle(Request) handle} method contains
 * a clearly-marked hook point for Dehami's multicast announcer. When the
 * {@code CALL_NEXT_TOKEN} request is processed successfully the announcer should be called
 * here so that all subscribed customers receive the token-called notification.</p>
 *
 * @author Tharusha – Java NIO Central Server
 */
public class RequestHandler {

    private static final Logger LOGGER = Logger.getLogger(RequestHandler.class.getName());

    private RequestHandler() {
        // Utility class — not instantiated
    }

    /**
     * Dispatches {@code request} to the appropriate handler and returns a protocol response.
     *
     * <p>This method never throws: any unexpected exception is caught and converted into an
     * {@code ERROR} response so the NIO selector loop is never interrupted by handler bugs.</p>
     *
     * @param request a fully validated {@link Request} (validation is done by {@link ClientHandler})
     * @return a {@link Response} to send back to the client
     */
    public static Response handle(Request request) {
        try {
            return switch (request.getType()) {

                // ── Customer operations ──────────────────────────────────────────────

                case JOIN_QUEUE -> handleJoinQueue(request);

                case GET_TOKEN_INFO -> handleGetTokenInfo(request);

                case GET_QUEUE_POSITION -> handleGetQueuePosition(request);

                case GET_ESTIMATED_WAIT_TIME -> handleGetEstimatedWaitTime(request);

                case GET_QUEUE_STATUS -> handleGetQueueStatus(request);

                // ── Staff operations ─────────────────────────────────────────────────

                case GET_WAITING_QUEUE -> handleGetWaitingQueue(request);

                case CALL_NEXT_TOKEN -> handleCallNextToken(request);

                case MARK_TOKEN_SERVED -> handleMarkTokenServed(request);

                case SKIP_TOKEN -> handleSkipToken(request);

                // ── Diagnostic ───────────────────────────────────────────────────────

                case PING -> Response.success(request.getRequestId(), "PONG", Collections.emptyMap());
            };

        } catch (Exception e) {
            LOGGER.severe("[RequestHandler] Unexpected error handling " + request.getType() + ": " + e.getMessage());
            return Response.error(request.getRequestId(), "Internal server error: " + e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Customer handlers
    // ─────────────────────────────────────────────────────────────────────────────

    /**
     * Handles {@code JOIN_QUEUE}.
     *
     * <p><strong>TODO (Madhushan):</strong> Replace stub with:
     * {@code QueueManager.getInstance().joinQueue(customerName, serviceId)}</p>
     *
     * <p>Expected response payload keys:
     * {@code tokenNumber} (String), {@code serviceId} (String),
     * {@code position} (Integer), {@code estimatedWaitingTime} (Integer, minutes).</p>
     */
    private static Response handleJoinQueue(Request request) {
        String customerName = request.getPayloadString("customerName");
        String serviceId    = request.getPayloadString("serviceId");

        LOGGER.info("[RequestHandler] JOIN_QUEUE — customer=" + customerName + ", service=" + serviceId);

        // ── STUB: replace with QueueManager call when Madhushan's module is ready ──
        Map<String, Object> payload = stubPayload(
                "tokenNumber",        "A001",
                "serviceId",          serviceId,
                "position",           1,
                "estimatedWaitingTime", 4
        );
        return Response.success(request.getRequestId(), "Successfully joined queue [STUB]", payload);
    }

    /**
     * Handles {@code GET_TOKEN_INFO}.
     *
     * <p><strong>TODO (Madhushan):</strong> Replace stub with:
     * {@code QueueManager.getInstance().getTokenInfo(tokenNumber)}</p>
     *
     * <p>Expected response payload keys:
     * {@code tokenNumber} (String), {@code serviceId} (String),
     * {@code status} (String), {@code position} (Integer).</p>
     */
    private static Response handleGetTokenInfo(Request request) {
        String tokenNumber = request.getPayloadString("tokenNumber");

        LOGGER.info("[RequestHandler] GET_TOKEN_INFO — token=" + tokenNumber);

        Map<String, Object> payload = stubPayload(
                "tokenNumber", tokenNumber,
                "serviceId",   "REGISTRATION",
                "status",      "WAITING",
                "position",    1
        );
        return Response.success(request.getRequestId(), "Token info retrieved [STUB]", payload);
    }

    /**
     * Handles {@code GET_QUEUE_POSITION}.
     *
     * <p><strong>TODO (Madhushan):</strong> Replace stub with:
     * {@code QueueManager.getInstance().getQueuePosition(tokenNumber)}</p>
     *
     * <p>Expected response payload keys: {@code tokenNumber} (String), {@code position} (Integer).</p>
     */
    private static Response handleGetQueuePosition(Request request) {
        String tokenNumber = request.getPayloadString("tokenNumber");

        LOGGER.info("[RequestHandler] GET_QUEUE_POSITION — token=" + tokenNumber);

        Map<String, Object> payload = stubPayload(
                "tokenNumber", tokenNumber,
                "position",    1
        );
        return Response.success(request.getRequestId(), "Queue position retrieved [STUB]", payload);
    }

    /**
     * Handles {@code GET_ESTIMATED_WAIT_TIME}.
     *
     * <p><strong>TODO (Madhushan):</strong> Replace stub with:
     * {@code QueueManager.getInstance().getEstimatedWaitTime(tokenNumber)}</p>
     *
     * <p>Expected response payload keys:
     * {@code tokenNumber} (String), {@code estimatedWaitingTime} (Integer, minutes).</p>
     */
    private static Response handleGetEstimatedWaitTime(Request request) {
        String tokenNumber = request.getPayloadString("tokenNumber");

        LOGGER.info("[RequestHandler] GET_ESTIMATED_WAIT_TIME — token=" + tokenNumber);

        Map<String, Object> payload = stubPayload(
                "tokenNumber",          tokenNumber,
                "estimatedWaitingTime", 4
        );
        return Response.success(request.getRequestId(), "Estimated wait time retrieved [STUB]", payload);
    }

    /**
     * Handles {@code GET_QUEUE_STATUS}.
     *
     * <p><strong>TODO (Madhushan):</strong> Replace stub with:
     * {@code QueueManager.getInstance().getQueueStatus(serviceId)}</p>
     *
     * <p>Expected response payload keys:
     * {@code serviceId} (String), {@code waitingCount} (Integer), {@code currentToken} (String).</p>
     */
    private static Response handleGetQueueStatus(Request request) {
        String serviceId = request.getPayloadString("serviceId");

        LOGGER.info("[RequestHandler] GET_QUEUE_STATUS — service=" + serviceId);

        Map<String, Object> payload = stubPayload(
                "serviceId",    serviceId,
                "waitingCount", 0,
                "currentToken", "NONE"
        );
        return Response.success(request.getRequestId(), "Queue status retrieved [STUB]", payload);
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Staff handlers
    // ─────────────────────────────────────────────────────────────────────────────

    /**
     * Handles {@code GET_WAITING_QUEUE}.
     *
     * <p><strong>TODO (Madhushan):</strong> Replace stub with:
     * {@code QueueManager.getInstance().getWaitingQueue(serviceId)}</p>
     *
     * <p>Expected response payload keys:
     * {@code serviceId} (String), {@code waitingCount} (Integer),
     * {@code waitingTokens} (List&lt;String&gt;).</p>
     */
    private static Response handleGetWaitingQueue(Request request) {
        String serviceId = request.getPayloadString("serviceId");

        LOGGER.info("[RequestHandler] GET_WAITING_QUEUE — service=" + serviceId);

        Map<String, Object> payload = stubPayload(
                "serviceId",    serviceId,
                "waitingCount", 0,
                "waitingTokens", Collections.emptyList()
        );
        return Response.success(request.getRequestId(), "Waiting queue retrieved [STUB]", payload);
    }

    /**
     * Handles {@code CALL_NEXT_TOKEN}.
     *
     * <p><strong>TODO (Madhushan):</strong> Replace stub with:
     * {@code QueueManager.getInstance().callNextToken(serviceId, counterId)}</p>
     *
     * <p><strong>TODO (Dehami):</strong> After a successful call, trigger the multicast announcer:
     * {@code MulticastManager.getInstance().announce(calledToken, serviceId, counterId)}</p>
     *
     * <p>Expected response payload keys:
     * {@code serviceId} (String), {@code counterId} (String), {@code calledToken} (String).</p>
     */
    private static Response handleCallNextToken(Request request) {
        String serviceId = request.getPayloadString("serviceId");
        String counterId = request.getPayloadString("counterId");

        LOGGER.info("[RequestHandler] CALL_NEXT_TOKEN — service=" + serviceId + ", counter=" + counterId);

        // ── STUB: replace with QueueManager call ──
        String calledToken = "A001";
        Map<String, Object> payload = stubPayload(
                "serviceId",   serviceId,
                "counterId",   counterId,
                "calledToken", calledToken
        );

        // ── DEHAMI HOOK: uncomment and wire when multicast module is merged ──
        // MulticastManager.getInstance().announce(calledToken, serviceId, counterId);

        return Response.success(request.getRequestId(), "Token called [STUB]", payload);
    }

    /**
     * Handles {@code MARK_TOKEN_SERVED}.
     *
     * <p><strong>TODO (Madhushan):</strong> Replace stub with:
     * {@code QueueManager.getInstance().markTokenServed(tokenNumber, counterId)}</p>
     *
     * <p>Expected response payload keys:
     * {@code tokenNumber} (String), {@code counterId} (String), {@code tokenStatus} ("SERVED").</p>
     */
    private static Response handleMarkTokenServed(Request request) {
        String tokenNumber = request.getPayloadString("tokenNumber");
        String counterId   = request.getPayloadString("counterId");

        LOGGER.info("[RequestHandler] MARK_TOKEN_SERVED — token=" + tokenNumber + ", counter=" + counterId);

        Map<String, Object> payload = stubPayload(
                "tokenNumber", tokenNumber,
                "counterId",   counterId,
                "tokenStatus", "SERVED"
        );
        return Response.success(request.getRequestId(), "Token marked as served [STUB]", payload);
    }

    /**
     * Handles {@code SKIP_TOKEN}.
     *
     * <p><strong>TODO (Madhushan):</strong> Replace stub with:
     * {@code QueueManager.getInstance().skipToken(tokenNumber, counterId, reason)}</p>
     *
     * <p>Expected response payload keys:
     * {@code tokenNumber} (String), {@code counterId} (String), {@code tokenStatus} ("SKIPPED").</p>
     */
    private static Response handleSkipToken(Request request) {
        String tokenNumber = request.getPayloadString("tokenNumber");
        String counterId   = request.getPayloadString("counterId");
        String reason      = request.getPayloadString("reason"); // may be null

        LOGGER.info("[RequestHandler] SKIP_TOKEN — token=" + tokenNumber
                + ", counter=" + counterId
                + (reason != null ? ", reason=" + reason : ""));

        Map<String, Object> payload = stubPayload(
                "tokenNumber", tokenNumber,
                "counterId",   counterId,
                "tokenStatus", "SKIPPED"
        );
        return Response.success(request.getRequestId(), "Token skipped [STUB]", payload);
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Helper
    // ─────────────────────────────────────────────────────────────────────────────

    /**
     * Builds a {@link LinkedHashMap} from alternating key-value pairs.
     *
     * <p>This helper exists to keep handler code readable until the real
     * {@code QueueManager} methods are wired in.</p>
     *
     * @param keysAndValues alternating key (String) / value (Object) pairs; must be even-length
     * @return an ordered map of those pairs
     * @throws IllegalArgumentException if an odd number of arguments is supplied
     */
    private static Map<String, Object> stubPayload(Object... keysAndValues) {
        if (keysAndValues.length % 2 != 0) {
            throw new IllegalArgumentException("stubPayload requires an even number of arguments");
        }
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put(String.valueOf(keysAndValues[i]), keysAndValues[i + 1]);
        }
        return map;
    }
}

