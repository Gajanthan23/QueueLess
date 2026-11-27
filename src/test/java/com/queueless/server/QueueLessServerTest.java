package com.queueless.server;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Smoke tests for {@link NioServer} and {@link RequestHandler} in isolation
 * (no real network I/O — full integration tests are in {@link NioServerIntegrationTest}).
 *
 * @author Tharusha – Java NIO Central Server
 */
class QueueLessServerTest {

    @Test
    @DisplayName("NioServer can be constructed with the default port")
    void nioServerDefaultPortConstructor() {
        NioServer server = new NioServer();
        assertEquals(NioServer.DEFAULT_TCP_PORT, server.getPort());
        assertFalse(server.isRunning(), "Server must not be running before start() is called");
    }

    @Test
    @DisplayName("NioServer can be constructed with a custom port")
    void nioServerCustomPortConstructor() {
        NioServer server = new NioServer(19091);
        assertEquals(19091, server.getPort());
    }

    @Test
    @DisplayName("NioServer rejects invalid port numbers")
    void nioServerRejectsInvalidPort() {
        assertThrows(IllegalArgumentException.class, () -> new NioServer(0));
        assertThrows(IllegalArgumentException.class, () -> new NioServer(65536));
        assertThrows(IllegalArgumentException.class, () -> new NioServer(-1));
    }

    @Test
    @DisplayName("NioServer.stop() is safe to call before start()")
    void stopBeforeStartIsIdempotent() {
        NioServer server = new NioServer(19092);
        assertDoesNotThrow(server::stop, "stop() must be safe to call even when not started");
    }

    @Test
    @DisplayName("RequestHandler.handle(PING) returns SUCCESS without a running server")
    void requestHandlerPingIsStateless() {
        com.queueless.common.MessageProtocol.Request ping =
                new com.queueless.common.MessageProtocol.Request(
                        com.queueless.common.MessageProtocol.RequestType.PING, null);
        com.queueless.common.MessageProtocol.Response response = RequestHandler.handle(ping);
        assertEquals(com.queueless.common.MessageProtocol.ResponseStatus.SUCCESS, response.getStatus());
        assertEquals("PONG", response.getMessage());
    }

    @Test
    @DisplayName("RequestHandler echoes the requestId in every response")
    void requestHandlerEchoesRequestId() {
        com.queueless.common.MessageProtocol.Request ping =
                new com.queueless.common.MessageProtocol.Request(
                        "my-unique-id-42",
                        com.queueless.common.MessageProtocol.RequestType.PING,
                        null);
        com.queueless.common.MessageProtocol.Response response = RequestHandler.handle(ping);
        assertEquals("my-unique-id-42", response.getRequestId());
    }
}
