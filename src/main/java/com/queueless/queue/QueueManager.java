package com.queueless.queue;

import com.queueless.model.CallNextTokenResult;
import com.queueless.model.JoinQueueResult;
import com.queueless.model.MarkTokenServedResult;
import com.queueless.model.SkipTokenResult;
import com.queueless.model.QueueStatus;
import com.queueless.model.WaitingQueueResult;
import com.queueless.model.Token;
import com.queueless.model.TokenStatus;
import com.queueless.model.TokenInfoResult;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * In-memory queue engine. Keep one shared instance for all server handlers.
 * Each service has its own lock: token allocation, enqueueing and result creation
 * are atomic within that service, while independent services can join concurrently.
 *
 * <p>Supports joining, calling, serving, skipping and queue queries. Waiting-time estimates use
 * a fixed average duration and do not yet account for active service or parallel counters.
 * Data and sequences last for this manager's lifetime; nothing is persisted.</p>
 */
public final class QueueManager {
    private final Map<String, ServiceQueue> services;
    private final int averageServiceTimeMinutes;
    // Publish a token only after its queue entry and sequence are committed.
    private final ConcurrentMap<String, Token> tokensByNumber = new ConcurrentHashMap<>();
    // Counter IDs are unique across services; putIfAbsent prevents double assignment.
    private final ConcurrentMap<String, Token> counterAssignments = new ConcurrentHashMap<>();

    /**
     * @param servicePrefixes configured service IDs and unique uppercase alphabetic
     *                        prefixes, e.g. REGISTRATION -> A and CASHIER -> B
     * @param averageServiceTimeMinutes positive average service duration in minutes
     */
    public QueueManager(Map<String, String> servicePrefixes, int averageServiceTimeMinutes) {
        if (servicePrefixes == null || servicePrefixes.isEmpty()) {
            throw new IllegalArgumentException("At least one service must be configured");
        }
        if (averageServiceTimeMinutes <= 0) {
            throw new IllegalArgumentException("Average service time must be positive");
        }

        Map<String, ServiceQueue> configured = new HashMap<>();
        Set<String> prefixes = new HashSet<>();
        for (Map.Entry<String, String> entry : servicePrefixes.entrySet()) {
            String serviceId = requireNonBlank(entry.getKey(), "serviceId");
            String prefix = requireNonBlank(entry.getValue(), "tokenPrefix");
            if (!prefix.matches("[A-Z]+")) {
                throw new IllegalArgumentException("Token prefixes must contain uppercase letters only");
            }
            if (!prefixes.add(prefix)) {
                throw new IllegalArgumentException("Duplicate token prefix: " + prefix);
            }
            if (configured.putIfAbsent(serviceId, new ServiceQueue(prefix)) != null) {
                throw new IllegalArgumentException("Duplicate serviceId: " + serviceId);
            }
        }
        this.services = Map.copyOf(configured);
        this.averageServiceTimeMinutes = averageServiceTimeMinutes;
    }

    /**
     * Appends a customer to the service's FIFO queue.
     * Tokens start at PREFIX001; numbering grows beyond three digits.
     * Invalid requests leave the queue and sequence unchanged.
     *
     * @throws IllegalArgumentException for blank input or an unknown service
     * @throws ArithmeticException if a sequence or protocol integer would overflow
     */
    public JoinQueueResult joinQueue(String customerName, String serviceId) {
        String name = requireNonBlank(customerName, "customerName");
        String id = requireNonBlank(serviceId, "serviceId");
        ServiceQueue queue = serviceQueue(id);
        synchronized (queue) {
            // Calculate before mutation so a failed estimate cannot partially enqueue.
            int position = Math.addExact(queue.waitingTokens.size(), 1);
            int waitMinutes = estimatedWaitingTimeForPosition(position);
            long nextSequence = Math.incrementExact(queue.sequence);
            String number = queue.prefix + String.format(Locale.ROOT, "%03d", nextSequence);
            Token token = new Token(number, name, id, TokenStatus.WAITING);
            JoinQueueResult result = new JoinQueueResult(token, position, waitMinutes);
            queue.waitingTokens.addLast(token);
            queue.sequence = nextSequence;
            tokensByNumber.put(number, token);
            return result;
        }
    }

    /**
     * Looks up a token and calculates its current waiting position under
     * the same service lock used by joins. The returned immutable result describes
     * one consistent queue state; serialization and socket writes happen afterwards.
     *
     * <p>The index locates the service in expected O(1) time. Finding the current
     * position is O(n) within that service's waiting queue. Tokens no longer
     * waiting have position zero; their status remains available in the index.</p>
     *
     * @throws IllegalArgumentException for blank input or an unknown token number
     */
    public TokenInfoResult getTokenInfo(String tokenNumber) {
        Token indexedToken = requireToken(tokenNumber);
        String number = indexedToken.tokenNumber();

        ServiceQueue queue = serviceQueue(indexedToken.serviceId());
        synchronized (queue) {
            Token token = tokensByNumber.get(number);
            if (token.status() != TokenStatus.WAITING) {
                return new TokenInfoResult(token, 0);
            }
            int position = 1;
            for (Token waitingToken : queue.waitingTokens) {
                if (waitingToken.tokenNumber().equals(number)) {
                    return new TokenInfoResult(token, position);
                }
                position++;
            }
            throw new IllegalStateException("Indexed waiting token is missing from its queue: " + number);
        }
    }

    /**
     * Returns a waiting token's one-based position, or zero if no longer waiting, using the existing
     * validated, service-locked lookup. This is a read-only snapshot, not a stored
     * position or a second network request.
     *
     * @throws IllegalArgumentException for blank input or an unknown token number
     */
    public int getQueuePosition(String tokenNumber) {
        return getTokenInfo(tokenNumber).position();
    }

    /**
     * Returns estimated queue waiting time in minutes; tokens no longer waiting return zero.
     * Uses the same calculation as joining: customers ahead times the configured
     * average service duration. Active service and parallel counters are not modeled.
     *
     * @throws IllegalArgumentException for blank input or an unknown token number
     */
    public int getEstimatedWaitingTime(String tokenNumber) {
        return getEstimatedWaitingTime(tokenNumber, null);
    }

    /**
     * Returns a queue waiting-time estimate from one consistent token-info snapshot.
     * A null serviceId means omitted; a supplied ID must be non-blank, configured,
     * and match the token's actual service. This operation does not mutate state.
     *
     * @throws IllegalArgumentException for an invalid token, service, or service mismatch
     */
    public int getEstimatedWaitingTime(String tokenNumber, String serviceId) {
        TokenInfoResult info = getTokenInfo(tokenNumber);
        if (serviceId != null) {
            String id = requireNonBlank(serviceId, "serviceId");
            serviceQueue(id);
            if (!info.token().serviceId().equals(id)) {
                throw new IllegalArgumentException("Token " + info.token().tokenNumber()
                        + " does not belong to serviceId: " + id);
            }
        }
        return estimatedWaitingTimeForPosition(info.position());
    }

    /**
     * Atomically calls the FIFO head and assigns it to an available counter.
     * Counter IDs are non-blank and registered on first assignment. Assignments
     * remain busy until service completion or skipping releases them.
     *
     * <p>The service lock protects dequeue, token status and currentToken updates.
     * Global putIfAbsent also prevents two services claiming the same counter.
     * A failed call never removes a waiting token or allocates a token number.</p>
     *
     * @throws IllegalArgumentException for invalid IDs or an unknown service
     * @throws IllegalStateException for an empty queue or an already assigned counter
     */
    public CallNextTokenResult callNextToken(String serviceId, String counterId) {
        String id = requireNonBlank(serviceId, "serviceId");
        String counter = requireNonBlank(counterId, "counterId");
        ServiceQueue queue = serviceQueue(id);
        synchronized (queue) {
            Token assigned = counterAssignments.get(counter);
            if (assigned != null) {
                throw busyCounter(counter, assigned);
            }

            Token waiting = queue.waitingTokens.peekFirst();
            if (waiting == null) {
                throw new IllegalStateException("No waiting tokens for serviceId: " + id);
            }

            Token called = new Token(waiting.tokenNumber(), waiting.customerName(),
                    waiting.serviceId(), TokenStatus.CALLED);
            CallNextTokenResult result = new CallNextTokenResult(called, counter);
            Token previous = counterAssignments.putIfAbsent(counter, called);
            if (previous != null) {
                throw busyCounter(counter, previous);
            }

            queue.waitingTokens.removeFirst();
            tokensByNumber.put(called.tokenNumber(), called);
            queue.calledTokens.addLast(called.tokenNumber());
            return result;
        }
    }

    /**
     * Completes a CALLED token only at its assigned counter. The service lock
     * protects status and active-call updates; conditional counter removal
     * prevents a stale request from releasing a newer assignment.
     *
     * <p>Completed tokens remain queryable with position and queue wait zero.
     * Waiting tokens and FIFO order are unchanged. Repeated completion is rejected.</p>
     *
     * @throws IllegalArgumentException for invalid IDs, an unknown token or wrong counter
     * @throws IllegalStateException if the token is not CALLED
     */
    public MarkTokenServedResult markTokenServed(String tokenNumber, String counterId) {
        String counter = requireNonBlank(counterId, "counterId");
        Token indexed = requireToken(tokenNumber);
        String number = indexed.tokenNumber();
        ServiceQueue queue = serviceQueue(indexed.serviceId());
        synchronized (queue) {
            Token token = tokensByNumber.get(number);
            if (token.status() != TokenStatus.CALLED) {
                throw new IllegalStateException("Token " + number + " must be CALLED before marking served");
            }

            Token assigned = counterAssignments.get(counter);
            if (assigned == null || !assigned.tokenNumber().equals(number)) {
                throw new IllegalArgumentException("Token " + number + " is not assigned to counterId: " + counter);
            }

            Token served = new Token(number, token.customerName(), token.serviceId(), TokenStatus.SERVED);
            MarkTokenServedResult result = new MarkTokenServedResult(served, counter);
            if (!counterAssignments.remove(counter, assigned)) {
                throw new IllegalStateException("Counter assignment changed for counterId: " + counter);
            }
            tokensByNumber.put(number, served);
            queue.calledTokens.removeFirstOccurrence(number);
            return result;
        }
    }

    /** Skips a called token without recording a reason. */
    public SkipTokenResult skipToken(String tokenNumber, String counterId) {
        return skipToken(tokenNumber, counterId, null);
    }

    /**
     * Marks a CALLED token SKIPPED only at its assigned counter, releases that
     * counter, and retains the optional reason in immutable in-memory history.
     * Null/blank reasons are treated as omitted; other reasons are trimmed.
     *
     * <p>The same service lock used by completion ensures competing skip/served
     * requests cannot both succeed. Failed requests do not change history,
     * assignments or FIFO state. No automatic requeue or next call is performed.</p>
     *
     * @throws IllegalArgumentException for invalid IDs, unknown token or wrong counter
     * @throws IllegalStateException if the token is not CALLED
     */
    public SkipTokenResult skipToken(String tokenNumber, String counterId, String reason) {
        String counter = requireNonBlank(counterId, "counterId");
        Token indexed = requireToken(tokenNumber);
        String number = indexed.tokenNumber();
        ServiceQueue queue = serviceQueue(indexed.serviceId());
        synchronized (queue) {
            Token token = tokensByNumber.get(number);
            if (token.status() != TokenStatus.CALLED) {
                throw new IllegalStateException("Token " + number + " must be CALLED before skipping");
            }

            Token assigned = counterAssignments.get(counter);
            if (assigned == null || !assigned.tokenNumber().equals(number)) {
                throw new IllegalArgumentException("Token " + number + " is not assigned to counterId: " + counter);
            }

            Token skipped = new Token(number, token.customerName(), token.serviceId(), TokenStatus.SKIPPED);
            SkipTokenResult result = new SkipTokenResult(skipped, counter, reason);
            if (!counterAssignments.remove(counter, assigned)) {
                throw new IllegalStateException("Counter assignment changed for counterId: " + counter);
            }
            tokensByNumber.put(number, skipped);
            queue.calledTokens.removeFirstOccurrence(number);
            queue.skipHistory.put(number, result);
            return result;
        }
    }

    /**
     * Returns retained skip metadata, including the optional reason, for server-side
     * inspection. This is a local API, not an additional network request type.
     *
     * @throws IllegalArgumentException for blank input or an unknown token
     * @throws IllegalStateException if the token has not been skipped
     */
    public SkipTokenResult getSkipDetails(String tokenNumber) {
        Token token = requireToken(tokenNumber);
        ServiceQueue queue = serviceQueue(token.serviceId());
        synchronized (queue) {
            SkipTokenResult details = queue.skipHistory.get(token.tokenNumber());
            if (details == null) {
                throw new IllegalStateException("Token " + token.tokenNumber() + " has not been skipped");
            }
            return details;
        }
    }

    /**
     * Returns count and latest still-active called token from one service-locked
     * snapshot. Served/skipped calls are excluded. currentToken is null when no
     * calls remain active, even if customers are still waiting.
     */
    public QueueStatus getQueueStatus(String serviceId) {
        String id = requireNonBlank(serviceId, "serviceId");
        ServiceQueue queue = serviceQueue(id);
        synchronized (queue) {
            return new QueueStatus(id, queue.waitingTokens.size(), queue.calledTokens.peekLast());
        }
    }

    /**
     * Returns an immutable FIFO snapshot. Count is derived from that same list,
     * so concurrent joins cannot produce a count/list mismatch.
     */
    public WaitingQueueResult getWaitingQueue(String serviceId) {
        String id = requireNonBlank(serviceId, "serviceId");
        List<String> numbers = getWaitingTokens(id).stream()
                .map(Token::tokenNumber)
                .toList();
        return new WaitingQueueResult(id, numbers.size(), numbers);
    }

    /** Returns an immutable FIFO snapshot; callers cannot mutate internal queue state. */
    public List<Token> getWaitingTokens(String serviceId) {
        ServiceQueue queue = serviceQueue(requireNonBlank(serviceId, "serviceId"));
        synchronized (queue) {
            return List.copyOf(queue.waitingTokens);
        }
    }

    private int estimatedWaitingTimeForPosition(int position) {
        return position == 0 ? 0 : Math.multiplyExact(position - 1, averageServiceTimeMinutes);
    }

    private Token requireToken(String tokenNumber) {
        String number = requireNonBlank(tokenNumber, "tokenNumber");
        Token token = tokensByNumber.get(number);
        if (token == null) {
            throw new IllegalArgumentException("Unknown tokenNumber: " + number);
        }
        return token;
    }

    private IllegalStateException busyCounter(String counterId, Token assigned) {
        return new IllegalStateException("Counter " + counterId
                + " is already assigned token: " + assigned.tokenNumber());
    }

    private ServiceQueue serviceQueue(String serviceId) {
        ServiceQueue queue = services.get(serviceId);
        if (queue == null) {
            throw new IllegalArgumentException("Unknown serviceId: " + serviceId);
        }
        return queue;
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " cannot be null or blank");
        }
        return value.trim();
    }

    private static final class ServiceQueue {
        private final String prefix;
        private final ArrayDeque<Token> waitingTokens = new ArrayDeque<>();
        private long sequence;
        // Active calls in call order; guarded by this ServiceQueue's monitor.
        private final ArrayDeque<String> calledTokens = new ArrayDeque<>();
        // Immutable skip results, including reasons; guarded by this service monitor.
        private final Map<String, SkipTokenResult> skipHistory = new HashMap<>();

        private ServiceQueue(String prefix) {
            this.prefix = prefix;
        }
    }
}
