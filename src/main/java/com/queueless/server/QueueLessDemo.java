package com.queueless.server;

import com.queueless.client.CustomerClient;
import com.queueless.client.StaffClient;
import com.queueless.client.TcpClient;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;

/**
 * Live demonstration runner for QueueLess.
 * Starts the NIO server backed by the real {@link com.queueless.queue.QueueManager},
 * then exercises every operation as a customer and staff member.
 */
public class QueueLessDemo {

    private static final int DEMO_PORT = 9090;
    private static final String SEP = "─".repeat(55);

    public static void main(String[] args) throws Exception {

        // ── 1. Start the NIO server in a background thread ─────────────
        NioServer server = new NioServer(DEMO_PORT);
        Thread serverThread = new Thread(() -> {
            try { server.start(); } catch (Exception ignored) {}
        }, "nio-server");
        serverThread.setDaemon(true);
        serverThread.start();

        // Give the selector loop time to bind and begin selecting
        Thread.sleep(400);

        banner("QueueLess – Live Demo");
        System.out.println("  NIO Server listening on port " + DEMO_PORT);
        System.out.println();

        // ── 2. Customer session ─────────────────────────────────────────
        section("CUSTOMER SESSION");

        try (CustomerClient customer = new CustomerClient("127.0.0.1", DEMO_PORT)) {
            customer.connect();
            System.out.println("  ✔  Connected to server");
            System.out.println();

            // Join queue (Customer 1)
            Response join = customer.joinQueue("Tharusha", "REGISTRATION");
            String token = join.getPayloadString("tokenNumber");
            System.out.println("  ► joinQueue(\"Tharusha\", \"REGISTRATION\")");
            System.out.println("    Status  : " + join.getStatus());
            System.out.println("    Token   : " + token);
            System.out.println("    Position: " + join.getPayloadInt("position"));
            System.out.println("    Est.Wait: " + join.getPayloadInt("estimatedWaitingTime") + " min");
            System.out.println();

            // Join queue (Customer 2, to demonstrate skip later)
            Response join2 = customer.joinQueue("Madhushan", "REGISTRATION");
            String token2 = join2.getPayloadString("tokenNumber");
            System.out.println("  ► joinQueue(\"Madhushan\", \"REGISTRATION\")");
            System.out.println("    Status  : " + join2.getStatus());
            System.out.println("    Token   : " + token2);
            System.out.println("    Position: " + join2.getPayloadInt("position"));
            System.out.println("    Est.Wait: " + join2.getPayloadInt("estimatedWaitingTime") + " min");
            System.out.println();

            // Token info
            Response info = customer.requestTokenInfo(token);
            System.out.println("  ► requestTokenInfo(\"" + token + "\")");
            System.out.println("    Status     : " + info.getStatus());
            System.out.println("    Token      : " + info.getPayloadString("tokenNumber"));
            System.out.println("    TokenStatus: " + info.getPayloadString("status"));
            System.out.println();

            // Queue position
            Response pos = customer.requestQueuePosition(token2);
            System.out.println("  ► requestQueuePosition(\"" + token2 + "\")");
            System.out.println("    Status  : " + pos.getStatus());
            System.out.println("    Position: " + pos.getPayloadInt("position"));
            System.out.println();

            // Estimated wait time
            Response wait = customer.requestEstimatedWaitingTime(token2);
            System.out.println("  ► requestEstimatedWaitingTime(\"" + token2 + "\")");
            System.out.println("    Status  : " + wait.getStatus());
            System.out.println("    Est.Wait: " + wait.getPayloadInt("estimatedWaitingTime") + " min");
            System.out.println();

            // Queue status
            Response qstatus = customer.requestQueueStatus("REGISTRATION");
            System.out.println("  ► requestQueueStatus(\"REGISTRATION\")");
            System.out.println("    Status      : " + qstatus.getStatus());
            System.out.println("    WaitingCount: " + qstatus.getPayloadInt("waitingCount"));
            System.out.println("    CurrentToken: " + qstatus.getPayloadString("currentToken"));
            System.out.println();
        }

        // ── 3. Staff session ────────────────────────────────────────────
        section("STAFF SESSION  (Counter COUNTER-1)");

        try (StaffClient staff = new StaffClient("127.0.0.1", DEMO_PORT)) {
            staff.connect();
            System.out.println("  ✔  Connected to server");
            System.out.println();

            // View waiting queue
            Response waiting = staff.requestWaitingQueue("REGISTRATION");
            System.out.println("  ► requestWaitingQueue(\"REGISTRATION\")");
            System.out.println("    Status      : " + waiting.getStatus());
            System.out.println("    WaitingCount: " + waiting.getPayloadInt("waitingCount"));
            System.out.println("    WaitingTokens: " + waiting.getPayload().get("waitingTokens"));
            System.out.println();

            // Call next token (A001)
            Response called = staff.callNextToken("REGISTRATION", "COUNTER-1");
            String calledToken = called.getPayloadString("calledToken");
            System.out.println("  ► callNextToken(\"REGISTRATION\", \"COUNTER-1\")");
            System.out.println("    Status     : " + called.getStatus());
            System.out.println("    CalledToken: " + calledToken);
            System.out.println("    Counter    : " + called.getPayloadString("counterId"));
            System.out.println();

            // Mark A001 as served
            Response served = staff.markTokenServed(calledToken, "COUNTER-1");
            System.out.println("  ► markTokenServed(\"" + calledToken + "\", \"COUNTER-1\")");
            System.out.println("    Status     : " + served.getStatus());
            System.out.println("    TokenStatus: " + served.getPayloadString("tokenStatus"));
            System.out.println();

            // Call next token (A002) and skip it
            Response calledSecond = staff.callNextToken("REGISTRATION", "COUNTER-1");
            String secondToken = calledSecond.getPayloadString("calledToken");
            Response skipped = staff.skipToken(secondToken, "COUNTER-1", "Customer absent");
            System.out.println("  ► skipToken(\"" + secondToken + "\", \"COUNTER-1\", \"Customer absent\")");
            System.out.println("    Status     : " + skipped.getStatus());
            System.out.println("    TokenStatus: " + skipped.getPayloadString("tokenStatus"));
            System.out.println();
        }

        // ── 4. Ping ─────────────────────────────────────────────────────
        section("PING / CONNECTIVITY CHECK");
        try (TcpClient raw = new TcpClient("127.0.0.1", DEMO_PORT)) {
            raw.connect();
            Response pong = raw.sendRequest(new Request(RequestType.PING, null));
            System.out.println("  ► PING");
            System.out.println("    Status : " + pong.getStatus());
            System.out.println("    Message: " + pong.getMessage());
            System.out.println();
        }

        // ── Done ─────────────────────────────────────────────────────────
        server.stop();
        banner("Demo complete — server stopped");
    }

    private static void banner(String title) {
        System.out.println();
        System.out.println("╔" + "═".repeat(53) + "╗");
        System.out.printf( "║  %-51s║%n", title);
        System.out.println("╚" + "═".repeat(53) + "╝");
        System.out.println();
    }

    private static void section(String title) {
        System.out.println(SEP);
        System.out.println("  " + title);
        System.out.println(SEP);
    }
}
