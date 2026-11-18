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
 * Unit tests for {@link CustomerClient}.
 */
class CustomerClientTest {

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
    @DisplayName("CustomerClient can be instantiated")
    void shouldInstantiateCustomerClient() {
        CustomerClient client = new CustomerClient();
        assertNotNull(client, "CustomerClient instance should not be null");
    }

    @Test
    @DisplayName("CustomerClient main method runs and prints initialization message")
    void shouldRunMainAndPrintInitializationMessage() {
        assertDoesNotThrow(() -> CustomerClient.main(new String[0]));
        String consoleOutput = outputBuffer.toString(StandardCharsets.UTF_8).trim();
        assertTrue(
                consoleOutput.contains("QueueLess Customer Client initialized"),
                "Expected customer client initialization message in console output, but got: " + consoleOutput
        );
    }
}
