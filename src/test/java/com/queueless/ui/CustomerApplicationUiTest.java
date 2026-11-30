package com.queueless.ui;

import com.queueless.network.discovery.DiscoveryClient;
import com.queueless.network.multicast.AnnouncementMessage;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit and integration tests for {@link CustomerApplication} and its 6 Swing screens.
 */
class CustomerApplicationUiTest {

    @Test
    @DisplayName("CustomerApplication navigates through all 6 screens and updates navigation breadcrumb")
    void shouldNavigateAcrossAllSixCustomerScreens() throws Exception {
        try (CustomerApplication app = new CustomerApplication()) {
            assertEquals(CustomerApplication.SCREEN_WELCOME, app.getCurrentScreen());
            assertEquals(0, app.getNavigationPanel().getActiveStep());

            SwingUtilities.invokeAndWait(() -> app.showScreen(CustomerApplication.SCREEN_SERVICE));
            assertEquals(CustomerApplication.SCREEN_SERVICE, app.getCurrentScreen());
            assertEquals(1, app.getNavigationPanel().getActiveStep());

            SwingUtilities.invokeAndWait(() -> app.showScreen(CustomerApplication.SCREEN_DETAILS));
            assertEquals(CustomerApplication.SCREEN_DETAILS, app.getCurrentScreen());
            assertEquals(2, app.getNavigationPanel().getActiveStep());

            SwingUtilities.invokeAndWait(() -> app.showScreen(CustomerApplication.SCREEN_JOIN));
            assertEquals(CustomerApplication.SCREEN_JOIN, app.getCurrentScreen());
            assertEquals(3, app.getNavigationPanel().getActiveStep());

            SwingUtilities.invokeAndWait(() -> app.showScreen(CustomerApplication.SCREEN_CONFIRMATION));
            assertEquals(CustomerApplication.SCREEN_CONFIRMATION, app.getCurrentScreen());
            assertEquals(4, app.getNavigationPanel().getActiveStep());

            SwingUtilities.invokeAndWait(() -> app.showScreen(CustomerApplication.SCREEN_TRACKING));
            assertEquals(CustomerApplication.SCREEN_TRACKING, app.getCurrentScreen());
            assertEquals(5, app.getNavigationPanel().getActiveStep());
        }
    }

    @Test
    @DisplayName("WelcomeConnectionPanel and CustomerDetailsPanel validate user input before proceeding")
    void shouldValidateConnectionAndCustomerDetailsForms() throws Exception {
        try (CustomerApplication app = new CustomerApplication()) {
            // 1. Validate WelcomeConnectionPanel manual host/port input
            SwingUtilities.invokeAndWait(() -> {
                app.getWelcomePanel().getHostField().setText("   ");
                app.getWelcomePanel().getManualConnectButton().doClick();
            });
            assertTrue(app.getWelcomePanel().getFeedbackText().contains("Server host cannot be empty"));

            SwingUtilities.invokeAndWait(() -> {
                app.getWelcomePanel().getHostField().setText("127.0.0.1");
                app.getWelcomePanel().getPortField().setText("not-a-port");
                app.getWelcomePanel().getManualConnectButton().doClick();
            });
            assertTrue(app.getWelcomePanel().getFeedbackText().contains("valid integer"));

            SwingUtilities.invokeAndWait(() -> {
                app.getWelcomePanel().getPortField().setText("70000");
                app.getWelcomePanel().getManualConnectButton().doClick();
            });
            assertTrue(app.getWelcomePanel().getFeedbackText().contains("between 1 and 65535"));

            // 2. Validate CustomerDetailsPanel customer name input
            SwingUtilities.invokeAndWait(() -> {
                app.showScreen(CustomerApplication.SCREEN_DETAILS);
                app.getCustomerDetailsPanel().setCustomerNameInput("   ");
                app.getCustomerDetailsPanel().getNextButton().doClick();
            });
            assertEquals(CustomerApplication.SCREEN_DETAILS, app.getCurrentScreen());
            assertTrue(app.getCustomerDetailsPanel().getValidationErrorText().contains("enter your full name"));

            SwingUtilities.invokeAndWait(() -> {
                app.getCustomerDetailsPanel().setCustomerNameInput("A");
                app.getCustomerDetailsPanel().getNextButton().doClick();
            });
            assertEquals(CustomerApplication.SCREEN_DETAILS, app.getCurrentScreen());
            assertTrue(app.getCustomerDetailsPanel().getValidationErrorText().contains("at least 2 characters"));

            // Valid name advances to SCREEN_JOIN
            SwingUtilities.invokeAndWait(() -> {
                app.getCustomerDetailsPanel().setCustomerNameInput("Gajanthan");
                app.getCustomerDetailsPanel().getNextButton().doClick();
            });
            assertEquals(CustomerApplication.SCREEN_JOIN, app.getCurrentScreen());
            assertEquals("Gajanthan", app.getCustomerName());
        }
    }

    @Test
    @DisplayName("Frontend opens and displays useful connection error when server is unavailable")
    void shouldDisplayUsefulConnectionErrorWhenServerUnavailable() throws Exception {
        int unusedDiscoveryPort = 59551;
        int unusedTcpPort = 59552;
        DiscoveryClient fastDiscovery = new DiscoveryClient(unusedDiscoveryPort, "127.0.0.1", 200, 1);

        try (CustomerApplication app = new CustomerApplication(fastDiscovery, "230.0.0.1", 18895)) {
            assertNotNull(app.getRootPanel());

            // 1. Auto-discovery failure when no server is running
            SwingUtilities.invokeAndWait(app::startAutoDiscoveryAsync);
            assertTrue(waitForCondition(() ->
                    app.getHeaderPanel().getConnectionStatusPanel().getCurrentState() == ConnectionState.ERROR, 3_000));
            assertEquals(CustomerApplication.SCREEN_WELCOME, app.getCurrentScreen());
            assertFalse(app.getWelcomePanel().getFeedbackText().isBlank());

            // 2. Manual connection failure when server port is closed
            SwingUtilities.invokeAndWait(() -> app.startManualConnectionAsync("127.0.0.1", unusedTcpPort));
            assertTrue(waitForCondition(() ->
                    !app.getLoadingPanel().isLoading()
                            && app.getHeaderPanel().getConnectionStatusPanel().getCurrentState() == ConnectionState.ERROR, 3_000));
            assertEquals(CustomerApplication.SCREEN_WELCOME, app.getCurrentScreen());
            assertTrue(app.getWelcomePanel().getFeedbackText().contains("Failed to connect"));
        }
    }

    @Test
    @DisplayName("LoadingPanel transitions between loading, ready, and error states")
    void shouldTransitionLoadingPanelStates() {
        try (CustomerApplication app = new CustomerApplication()) {
            app.getLoadingPanel().startLoading("Connecting to server...");
            assertTrue(app.getLoadingPanel().isLoading());
            assertEquals("Connecting to server...", app.getLoadingPanel().getMessageText());

            app.getLoadingPanel().stopLoading("Connected.");
            assertFalse(app.getLoadingPanel().isLoading());
            assertEquals("Connected.", app.getLoadingPanel().getMessageText());

            app.getLoadingPanel().showError("Network timeout");
            assertFalse(app.getLoadingPanel().isLoading());
            assertEquals("Network timeout", app.getLoadingPanel().getMessageText());
        }
    }

    @Test
    @DisplayName("End-to-end CustomerApplication workflow: discover server, join queue, confirm token, refresh live tracker, receive multicast announcement, and handle disconnect")
    void shouldCompleteFullCustomerWorkflowAndReceiveMulticastAnnouncement() throws Exception {
        int testTcpPort = 19390;
        int testMulticastPort = 18896;

        try (QueueLessServer server = new QueueLessServer(testTcpPort, 0, "UiTestServer")) {
            Thread serverThread = new Thread(() -> {
                try {
                    server.start();
                } catch (IOException ignored) {
                }
            }, "ui-test-central-server");
            serverThread.setDaemon(true);
            serverThread.start();

            assertTrue(waitForCondition(() ->
                    server.isRunning() && server.getDiscoveryServer() != null && server.getDiscoveryServer().isRunning(), 3_000));

            DiscoveryClient discoveryClient = new DiscoveryClient(
                    server.getActualDiscoveryPort(), "127.0.0.1", 2_000, 2);

            try (CustomerApplication app = new CustomerApplication(discoveryClient, "230.0.0.1", testMulticastPort)) {
                // 1. Auto-discover and connect
                SwingUtilities.invokeAndWait(app::startAutoDiscoveryAsync);
                assertTrue(waitForCondition(() ->
                        CustomerApplication.SCREEN_SERVICE.equals(app.getCurrentScreen()), 4_000));
                assertEquals(ConnectionState.CONNECTED,
                        app.getHeaderPanel().getConnectionStatusPanel().getCurrentState());

                // 2. Select REGISTRATION service and advance to details
                SwingUtilities.invokeAndWait(() -> {
                    app.getServiceSelectionPanel().selectService("REGISTRATION");
                    app.getServiceSelectionPanel().getNextButton().doClick();
                });
                assertEquals(CustomerApplication.SCREEN_DETAILS, app.getCurrentScreen());

                // 3. Enter customer name and advance to join screen
                SwingUtilities.invokeAndWait(() -> {
                    app.getCustomerDetailsPanel().setCustomerNameInput("Alice Perera");
                    app.getCustomerDetailsPanel().getNextButton().doClick();
                });
                assertEquals(CustomerApplication.SCREEN_JOIN, app.getCurrentScreen());

                // 4. Join Queue and verify TokenConfirmationPanel
                SwingUtilities.invokeAndWait(app::startJoinQueueAsync);
                assertTrue(waitForCondition(() ->
                        CustomerApplication.SCREEN_CONFIRMATION.equals(app.getCurrentScreen()), 3_000));
                assertEquals("A001", app.getIssuedTokenNumber());
                assertEquals("A001", app.getTokenConfirmationPanel().getTokenCard().getTokenNumberText());
                assertEquals("#1", app.getTokenConfirmationPanel().getPositionCard().getValueText());
                assertEquals("0 min", app.getTokenConfirmationPanel().getWaitTimeCard().getValueText());

                // 5. Open Live Queue Tracker and verify refreshed metrics
                SwingUtilities.invokeAndWait(() ->
                        app.getTokenConfirmationPanel().getTrackLiveButton().doClick());
                assertEquals(CustomerApplication.SCREEN_TRACKING, app.getCurrentScreen());
                assertTrue(waitForCondition(() ->
                        !app.getLoadingPanel().isLoading()
                                && app.getLiveTrackingPanel().getFeedbackText().contains("Last refreshed"), 3_000));
                assertEquals("A001", app.getLiveTrackingPanel().getTokenCard().getTokenNumberText());
                assertEquals("WAITING", app.getLiveTrackingPanel().getTokenCard().getStatusBadgeText());

                // 6. Receive UDP Multicast announcement for A001
                AnnouncementMessage calledAnnouncement = AnnouncementMessage.tokenCalled(
                        "A001", "REGISTRATION", "COUNTER-1");
                app.onMulticastAnnouncementReceived(calledAnnouncement);
                assertTrue(waitForCondition(() ->
                        "CALLED".equals(app.getLiveTrackingPanel().getTokenCard().getStatusBadgeText()), 2_000));
                assertTrue(app.getLiveTrackingPanel().getAnnouncementText().contains("YOUR TOKEN A001 IS CALLED"));
                assertEquals("A001", app.getLiveTrackingPanel().getNowServingCard().getValueText());

                // 7. Handle unexpected server disconnection
                SwingUtilities.invokeAndWait(() ->
                        app.handleServerDisconnection("Central server connection lost"));
                assertEquals(ConnectionState.ERROR,
                        app.getHeaderPanel().getConnectionStatusPanel().getCurrentState());
                assertTrue(app.getLiveTrackingPanel().getFeedbackText().contains("Central server connection lost"));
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
