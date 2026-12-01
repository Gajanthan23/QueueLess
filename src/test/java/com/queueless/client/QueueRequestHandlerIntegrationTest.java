package com.queueless.client;

import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.FrameReader;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.queue.QueueManager;
import com.queueless.queue.QueueRequestHandler;
import org.junit.jupiter.api.Test;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Real TCP tests reuse the production queue adapter with the existing test-only transport. */
class QueueRequestHandlerIntegrationTest {
    @Test
    void allQueueOperationsUseOneSharedProductionHandlerAcrossCustomerAndStaffSessions() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
        QueueRequestHandler handler = new QueueRequestHandler(manager);
        try (MockTcpServer server = new MockTcpServer()) {
            server.setRequestHandler(handler::handle);
            server.setSplitResponseIntoChunks(true);
            try (CustomerClient customer = new CustomerClient(server.getHost(), server.getPort());
                 StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                customer.connect();
                staff.connect();
                customer.requireSuccess(customer.joinQueue("Madhushan", "REGISTRATION"));
                customer.requireSuccess(customer.joinQueue("Second", "REGISTRATION"));
                customer.requireSuccess(customer.joinQueue("Third", "REGISTRATION"));
                customer.requireSuccess(customer.joinQueue("Cashier customer", "CASHIER"));

                assertEquals("WAITING", customer.requireSuccess(
                        customer.requestTokenInfo("A002")).getPayloadString("status"));
                assertEquals(2, customer.requireSuccess(
                        customer.requestQueuePosition("A002")).getPayloadInt("position"));
                assertEquals(10, customer.requireSuccess(
                        customer.requestEstimatedWaitingTime("A003", "REGISTRATION"))
                        .getPayloadInt("estimatedWaitingTime"));
                Response initialStatus = customer.requireSuccess(customer.requestQueueStatus("REGISTRATION"));
                assertEquals(3, initialStatus.getPayloadInt("waitingCount"));
                assertTrue(initialStatus.getPayload().containsKey("currentToken"));
                assertNull(initialStatus.getPayload().get("currentToken"));
                assertEquals(List.of("A001", "A002", "A003"), staff.requireSuccess(
                        staff.requestWaitingQueue("REGISTRATION")).getPayload().get("waitingTokens"));

                assertEquals("A001", staff.requireSuccess(staff.callNextToken(
                        "REGISTRATION", "COUNTER-1")).getPayloadString("calledToken"));
                assertEquals("SERVED", staff.requireSuccess(staff.markTokenServed(
                        "A001", "COUNTER-1")).getPayloadString("tokenStatus"));
                staff.requireSuccess(staff.callNextToken("REGISTRATION", "COUNTER-1"));
                assertEquals("SKIPPED", staff.requireSuccess(staff.skipToken(
                        "A002", "COUNTER-1", "Customer absent")).getPayloadString("tokenStatus"));

                assertEquals("SERVED", customer.requireSuccess(
                        customer.requestTokenInfo("A001")).getPayloadString("status"));
                Response skipped = customer.requireSuccess(customer.requestTokenInfo("A002"));
                assertEquals("SKIPPED", skipped.getPayloadString("status"));
                assertEquals(0, skipped.getPayloadInt("position"));
                assertEquals(1, customer.requireSuccess(
                        customer.requestQueuePosition("A003")).getPayloadInt("position"));
                assertEquals(0, customer.requireSuccess(
                        customer.requestEstimatedWaitingTime("A003")).getPayloadInt("estimatedWaitingTime"));
                Response finalStatus = customer.requireSuccess(customer.requestQueueStatus("REGISTRATION"));
                assertEquals(1, finalStatus.getPayloadInt("waitingCount"));
                assertNull(finalStatus.getPayload().get("currentToken"));
                assertEquals(List.of("A003"), staff.requireSuccess(
                        staff.requestWaitingQueue("REGISTRATION")).getPayload().get("waitingTokens"));
                assertEquals(1, customer.requireSuccess(
                        customer.requestQueuePosition("B001")).getPayloadInt("position"));
                assertEquals("Customer absent", manager.getSkipDetails("A002").reason());

                Response ping = customer.getTcpClient().sendRequest(new Request("integration-ping", RequestType.PING, Map.of()));
                assertTrue(ping.isSuccess());
                assertEquals("integration-ping", ping.getRequestId());
                assertEquals("PONG", ping.getMessage());
                EnumSet<RequestType> observed = EnumSet.noneOf(RequestType.class);
                server.getReceivedRequests().forEach(request -> observed.add(request.getType()));
                assertEquals(EnumSet.allOf(RequestType.class), observed);
            }
        }
    }

    @Test
    void concurrentTcpSessionsShareQueuesAndReceiveUniqueTokens() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
        QueueRequestHandler handler = new QueueRequestHandler(manager);
        try (MockTcpServer server = new MockTcpServer()) {
            server.setRequestHandler(handler::handle);
            var executor = Executors.newFixedThreadPool(8);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<String>> futures = new ArrayList<>();
            try {
                for (int i = 0; i < 32; i++) {
                    final int customerNumber = i;
                    futures.add(executor.submit(() -> {
                        start.await();
                        try (CustomerClient customer = new CustomerClient(server.getHost(), server.getPort())) {
                            customer.connect();
                            String service = customerNumber % 2 == 0 ? "REGISTRATION" : "CASHIER";
                            Response joined = customer.requireSuccess(
                                    customer.joinQueue("Customer " + customerNumber, service));
                            String token = joined.getPayloadString("tokenNumber");
                            Response info = customer.requireSuccess(customer.requestTokenInfo(token));
                            assertEquals(service, info.getPayloadString("serviceId"));
                            assertEquals(joined.getPayloadInt("position"), info.getPayloadInt("position"));
                            return token;
                        }
                    }));
                }
                start.countDown();
                List<String> numbers = new ArrayList<>();
                for (Future<String> future : futures) {
                    numbers.add(future.get(10, TimeUnit.SECONDS));
                }
                assertEquals(32, numbers.stream().distinct().count());
                assertEquals(16, manager.getQueueStatus("REGISTRATION").waitingCount());
                assertEquals(16, manager.getWaitingQueue("CASHIER").waitingCount());
            } finally {
                start.countDown();
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void malformedPayloadsReturnCorrelatedErrorsAndSameTcpSessionCanStillPing() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        QueueRequestHandler handler = new QueueRequestHandler(manager);
        try (MockTcpServer server = new MockTcpServer()) {
            server.setRequestHandler(handler::handle);
            try (Socket socket = new Socket(server.getHost(), server.getPort())) {
                socket.setSoTimeout(3000);
                Request wrongType = new Request("bad-service-type", RequestType.JOIN_QUEUE,
                        Map.of("customerName", "Madhushan", "serviceId", 42));
                Request missingToken = new Request("missing-wait-token", RequestType.GET_ESTIMATED_WAIT_TIME,
                        Map.of("serviceId", "REGISTRATION"));
                Request ping = new Request("ping-after-invalid", RequestType.PING, Map.of());
                String frames = MessageProtocol.serializeFramedRequest(wrongType)
                        + MessageProtocol.serializeFramedRequest(missingToken)
                        + MessageProtocol.serializeFramedRequest(ping);
                socket.getOutputStream().write(frames.getBytes(StandardCharsets.UTF_8));
                socket.getOutputStream().flush();

                FrameReader reader = new FrameReader(socket.getInputStream());
                Response first = MessageProtocol.deserializeResponse(reader.readFrame());
                Response second = MessageProtocol.deserializeResponse(reader.readFrame());
                Response third = MessageProtocol.deserializeResponse(reader.readFrame());
                assertTrue(first.isError());
                assertEquals("bad-service-type", first.getRequestId());
                assertTrue(second.isError());
                assertEquals("missing-wait-token", second.getRequestId());
                assertTrue(third.isSuccess());
                assertEquals("ping-after-invalid", third.getRequestId());
                assertEquals("PONG", third.getMessage());
                assertEquals(0, manager.getQueueStatus("REGISTRATION").waitingCount());
            }
        }
    }
}
