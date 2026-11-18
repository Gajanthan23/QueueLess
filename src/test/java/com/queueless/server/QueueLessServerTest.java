package com.queueless.server;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link QueueLessServer}.
 * <p>
 * Note: Queue management and networking tests will be added in future development phases
 * once the core queue and Java NIO networking components are implemented.
 * </p>
 */
class QueueLessServerTest {

    private final PrintStream originalOut = System.out;
    private ByteArrayOutputStream outputBuffer;

    @BeforeEach
    void setUpStreams() {
        outputBuffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(outputBuffer, true, StandardCharsets.UTF_8));
    }

    @AfterEach
    void restoreStreams() {
        System.setOut(originalOut);
    }

    @Test
    @DisplayName("QueueLessServer can be instantiated")
    void shouldInstantiateQueueLessServer() {
        QueueLessServer server = new QueueLessServer();
        assertNotNull(server, "QueueLessServer instance should not be null");
    }

    @Test
    @DisplayName("QueueLessServer main method runs and prints initialization message")
    void shouldRunMainAndPrintInitializationMessage() {
        assertDoesNotThrow(() -> QueueLessServer.main(new String[0]));
        String consoleOutput = outputBuffer.toString(StandardCharsets.UTF_8).trim();
        assertTrue(
                consoleOutput.contains("QueueLess Central Server initialized"),
                "Expected server initialization message in console output, but got: " + consoleOutput
        );
    }
}
