package com.queueless.ui;

import com.queueless.client.CustomerClient;
import com.queueless.network.discovery.DiscoveryClient;
import com.queueless.server.QueueLessServer;
import com.queueless.ui.components.ConnectionStatusPanel.ConnectionState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit and integration tests for {@link StaffApplication} and its Swing dashboard components.
 */
class StaffApplicationUiTest {

    @Test
    @DisplayName("StaffConnectionPanel validates host and port and displays connection failure when server is offline")
    void shouldValidateStaffConnectionAndHandleUnavailableServer() throws Exception {
        int unusedDiscoveryPort = 59561;
        DiscoveryClient fastDiscovery = new DiscoveryClient(unusedDiscoveryPort, "127.0.0.1", 200, 1);

        try (StaffApplication app = new StaffApplication(fastDiscovery)) {
            assertNotNull(app.getRootPanel());
            assertEquals(StaffApplication.SCREEN_CONNECTION, app.getCurrentScreen());

            // 1. Form validation
            SwingUtilities.invokeAndWait(() -> {
                app.getConnectionPanel().getHostField().setText("");
                app.getConnectionPanel().getManualConnectButton().doClick();
            });
            assertTrue(app.getConnectionPanel().getFeedbackText().contains("Server host cannot be empty"));

            SwingUtilities.invokeAndWait(() -> {
                app.getConnectionPanel().getHostField().setText("127.0.0.1");
                app.getConnectionPanel().getPortField().setText("invalid");
                app.getConnectionPanel().getManualConnectButton().doClick();
            });
            assertTrue(app.getConnectionPanel().getFeedbackText().contains("valid integer"));

            // 2. Auto-discovery failure when no server is running
            SwingUtilities.invokeAndWait(app::startAutoDiscoveryAsync);
            assertTrue(waitForCondition(() ->
                    app.getHeaderPanel().getConnectionStatusPanel().getCurrentState() == ConnectionState.ERROR, 3_000));
            assertEquals(StaffApplication.SCREEN_CONNECTION, app.getCurrentScreen());
            assertFalse(app.getConnectionPanel().getFeedbackText().isBlank());
        }
    }

    @Test
    @DisplayName("End-to-end StaffApplication workflow: discover server, view waiting queue table, call next token, mark served, skip token, and handle disconnection")
    void shouldCompleteFullStaffDashboardWorkflow() throws Exception {
        int testTcpPort = 19391;

        try (QueueLessServer server = new QueueLessServer(testTcpPort, 0, "StaffUiTestServer")) {
            Thread serverThread = new Thread(() -> {
                try {
                    server.start();
                } catch (IOException ignored) {
                }
            }, "staff-ui-test-server");
            serverThread.setDaemon(true);
            serverThread.start();

            assertTrue(waitForCondition(() ->
                    server.isRunning() && server.getDiscoveryServer() != null && server.getDiscoveryServer().isRunning(), 3_000));

            // Seed two customers into REGISTRATION queue
            try (CustomerClient seedCustomer = new CustomerClient("127.0.0.1", testTcpPort)) {
                seedCustomer.connect();
                seedCustomer.requireSuccess(seedCustomer.joinQueue("Customer One", "REGISTRATION"));
                seedCustomer.requireSuccess(seedCustomer.joinQueue("Customer Two", "REGISTRATION"));
            }

            DiscoveryClient discoveryClient = new DiscoveryClient(
                    server.getActualDiscoveryPort(), "127.0.0.1", 2_000, 2);

            try (StaffApplication staffApp = new StaffApplication(discoveryClient)) {
                // 1. Discover and connect StaffApplication
                SwingUtilities.invokeAndWait(staffApp::startAutoDiscoveryAsync);
                assertTrue(waitForCondition(() ->
                        StaffApplication.SCREEN_DASHBOARD.equals(staffApp.getCurrentScreen())
                                && staffApp.getDashboardPanel().getWaitingQueueTablePanel().getTableModel().getRowCount() == 2,
                        4_000));

                assertEquals(ConnectionState.CONNECTED,
                        staffApp.getHeaderPanel().getConnectionStatusPanel().getCurrentState());
                assertEquals("2",
                        staffApp.getDashboardPanel().getWaitingQueueTablePanel().getWaitingCountCard().getValueText());
                assertEquals("A001",
                        staffApp.getDashboardPanel().getWaitingQueueTablePanel().getTableModel().getValueAt(0, 1));
                assertEquals("A002",
                        staffApp.getDashboardPanel().getWaitingQueueTablePanel().getTableModel().getValueAt(1, 1));

                // 2. Call next token (A001) to COUNTER-1
                SwingUtilities.invokeAndWait(() -> {
                    staffApp.getDashboardPanel().getCounterSelectionPanel().setSelectedServiceId("REGISTRATION");
                    staffApp.getDashboardPanel().getCounterSelectionPanel().setSelectedCounterId("COUNTER-1");
                    staffApp.startCallNextTokenAsync();
                });

                assertTrue(waitForCondition(() ->
                        "A001".equals(staffApp.getDashboardPanel().getOperationControlsPanel().getActiveCounterToken())
                                && staffApp.getDashboardPanel().getWaitingQueueTablePanel().getTableModel().getRowCount() == 1,
                        3_000));
                assertEquals("A001",
                        staffApp.getDashboardPanel().getOperationControlsPanel().getCurrentCounterTokenCard().getTokenNumberText());
                assertEquals("CALLED",
                        staffApp.getDashboardPanel().getOperationControlsPanel().getCurrentCounterTokenCard().getStatusBadgeText());

                // 3. Mark A001 as served
                SwingUtilities.invokeAndWait(staffApp::startMarkTokenServedAsync);
                assertTrue(waitForCondition(() ->
                        staffApp.getDashboardPanel().getOperationControlsPanel().getActiveCounterToken() == null
                                && "SERVED".equals(staffApp.getDashboardPanel().getOperationControlsPanel()
                                        .getCurrentCounterTokenCard().getStatusBadgeText()),
                        3_000));

                // 4. Call next token (A002) and skip it with a reason
                SwingUtilities.invokeAndWait(staffApp::startCallNextTokenAsync);
                assertTrue(waitForCondition(() ->
                        "A002".equals(staffApp.getDashboardPanel().getOperationControlsPanel().getActiveCounterToken()),
                        3_000));

                SwingUtilities.invokeAndWait(() -> {
                    staffApp.getDashboardPanel().getOperationControlsPanel().getSkipReasonField().setText("Customer absent");
                    staffApp.getDashboardPanel().getOperationControlsPanel().getSkipTokenButton().doClick();
                });

                assertTrue(waitForCondition(() ->
                        staffApp.getDashboardPanel().getOperationControlsPanel().getActiveCounterToken() == null
                                && "SKIPPED".equals(staffApp.getDashboardPanel().getOperationControlsPanel()
                                        .getCurrentCounterTokenCard().getStatusBadgeText()),
                        3_000));
                assertNull(staffApp.getDashboardPanel().getOperationControlsPanel().getActiveCounterToken());
                assertEquals(0,
                        staffApp.getDashboardPanel().getWaitingQueueTablePanel().getTableModel().getRowCount());

                // 5. Handle unexpected server disconnection
                SwingUtilities.invokeAndWait(() ->
                        staffApp.handleServerDisconnection("Server shut down unexpectedly"));
                assertEquals(ConnectionState.ERROR,
                        staffApp.getHeaderPanel().getConnectionStatusPanel().getCurrentState());
                assertTrue(staffApp.getDashboardPanel().getOperationControlsPanel().getFeedbackText()
                        .contains("Server shut down unexpectedly"));
            }
        }
    }

    private static boolean waitForCondition(BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(25);
        }
        return condition.getAsBoolean();
    }
}
