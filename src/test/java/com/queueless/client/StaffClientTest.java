package com.queueless.client;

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
 * Unit tests for {@link StaffClient}.
 */
class StaffClientTest {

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
    @DisplayName("StaffClient can be instantiated")
    void shouldInstantiateStaffClient() {
        StaffClient client = new StaffClient();
        assertNotNull(client, "StaffClient instance should not be null");
    }

    @Test
    @DisplayName("StaffClient main method runs and prints initialization message")
    void shouldRunMainAndPrintInitializationMessage() {
        assertDoesNotThrow(() -> StaffClient.main(new String[0]));
        String consoleOutput = outputBuffer.toString(StandardCharsets.UTF_8).trim();
        assertTrue(
                consoleOutput.contains("QueueLess Staff Client initialized"),
                "Expected staff client initialization message in console output, but got: " + consoleOutput
        );
    }
}
