package com.queueless.ui;

import com.queueless.client.StaffClient;
import com.queueless.client.TcpClient.TcpClientException;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.network.discovery.DiscoveryClient;
import com.queueless.network.discovery.DiscoveryResult;
import com.queueless.ui.components.ConnectionStatusPanel.ConnectionState;
import com.queueless.ui.components.HeaderPanel;
import com.queueless.ui.components.LoadingPanel;
import com.queueless.ui.components.NavigationPanel;
import com.queueless.ui.components.UiTheme;
import com.queueless.ui.staff.StaffConnectionPanel;
import com.queueless.ui.staff.StaffDashboardPanel;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Runnable entry point and main controller for the QueueLess Staff Counter Desktop Application.
 *
 * <p>Manages the Staff Connection Screen and Staff Dashboard (Counter Selection, Waiting Queue
 * Table, and Token Operation Controls), executing all {@link StaffClient} and
 * {@link DiscoveryClient} operations asynchronously on {@link SwingWorker} background threads.</p>
 */
public class StaffApplication implements AutoCloseable {

    public static final String SCREEN_CONNECTION = "STAFF_CONNECTION";
    public static final String SCREEN_DASHBOARD = "STAFF_DASHBOARD";

    private static final List<String> WORKFLOW_STEPS = List.of(
            "Server Connection",
            "Staff Counter Dashboard"
    );

    private final JPanel rootPanel;
    private final CardLayout cardLayout;
    private final JPanel cardsContainer;

    private final HeaderPanel headerPanel;
    private final NavigationPanel navigationPanel;
    private final LoadingPanel loadingPanel;

    private final StaffConnectionPanel connectionPanel;
    private final StaffDashboardPanel dashboardPanel;

    private final DiscoveryClient discoveryClient;
    private StaffClient staffClient;
    private String currentScreen = SCREEN_CONNECTION;

    /**
     * Creates a StaffApplication with a default {@link DiscoveryClient}.
     */
    public StaffApplication() {
        this(new DiscoveryClient());
    }

    /**
     * Creates a StaffApplication with a custom {@link DiscoveryClient} (useful for testing).
     *
     * @param discoveryClient configured UDP discovery client
     */
    public StaffApplication(DiscoveryClient discoveryClient) {
        UiTheme.install();
        this.discoveryClient = discoveryClient != null ? discoveryClient : new DiscoveryClient();

        rootPanel = new JPanel(new BorderLayout());
        rootPanel.setBackground(UiTheme.BACKGROUND_MAIN);

        // Top Header + Navigation
        JPanel topContainer = new JPanel(new BorderLayout());
        headerPanel = new HeaderPanel(
                "QueueLess Staff Counter Console",
                "Service Queue Monitoring & Token Calling Dashboard"
        );
        navigationPanel = new NavigationPanel(WORKFLOW_STEPS, "Disconnect", this::disconnectAndReturnHome);
        topContainer.add(headerPanel, BorderLayout.NORTH);
        topContainer.add(navigationPanel, BorderLayout.SOUTH);
        rootPanel.add(topContainer, BorderLayout.NORTH);

        // Center Cards
        cardLayout = new CardLayout();
        cardsContainer = new JPanel(cardLayout);
        cardsContainer.setBackground(UiTheme.BACKGROUND_MAIN);

        connectionPanel = new StaffConnectionPanel(
                this::startAutoDiscoveryAsync,
                this::startManualConnectionAsync
        );
        dashboardPanel = new StaffDashboardPanel(
                this::startRefreshQueueAsync,
                this::startCallNextTokenAsync,
                this::startMarkTokenServedAsync,
                this::startSkipTokenAsync
        );

        cardsContainer.add(connectionPanel, SCREEN_CONNECTION);
        cardsContainer.add(dashboardPanel, SCREEN_DASHBOARD);
        rootPanel.add(cardsContainer, BorderLayout.CENTER);

        // Bottom Loading Bar
        loadingPanel = new LoadingPanel();
        rootPanel.add(loadingPanel, BorderLayout.SOUTH);

        showScreen(SCREEN_CONNECTION);
    }

    /**
     * Switches between the Staff Connection screen and the Staff Dashboard screen.
     *
     * @param screenId {@link #SCREEN_CONNECTION} or {@link #SCREEN_DASHBOARD}
     */
    public void showScreen(String screenId) {
        this.currentScreen = screenId;
        cardLayout.show(cardsContainer, screenId);
        int idx = SCREEN_DASHBOARD.equals(screenId) ? 1 : 0;
        navigationPanel.setActiveStep(idx);
        rootPanel.revalidate();
        rootPanel.repaint();
    }

    /**
     * Discovers the server via UDP Broadcast on a background {@link SwingWorker} thread
     * and connects {@link StaffClient}.
     */
    public void startAutoDiscoveryAsync() {
        connectionPanel.setControlsEnabled(false);
        connectionPanel.clearFeedback();
        headerPanel.getConnectionStatusPanel().updateStatus(ConnectionState.DISCOVERING, null);
        loadingPanel.startLoading("Searching for QueueLess server on UDP port " + discoveryClient.getDiscoveryPort() + "...");

        new SwingWorker<DiscoveryResult, Void>() {
            @Override
            protected DiscoveryResult doInBackground() {
                Optional<DiscoveryResult> found = discoveryClient.discoverServer();
                if (found.isEmpty()) {
                    throw new TcpClientException(
                            "No QueueLess server responded to UDP broadcast within "
                                    + discoveryClient.getTotalTimeoutMs() + " ms.");
                }
                DiscoveryResult result = found.get();
                connectStaffInternal(result.getHost(), result.getTcpPort());
                return result;
            }

            @Override
            protected void done() {
                connectionPanel.setControlsEnabled(true);
                try {
                    DiscoveryResult result = get();
                    connectionPanel.setHostAndPort(result.getHost(), result.getTcpPort());
                    onConnectionEstablished(result.getHost(), result.getTcpPort());
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    onConnectionFailed(cause.getMessage());
                }
            }
        }.execute();
    }

    /**
     * Connects to the specified server host and TCP port on a background {@link SwingWorker} thread.
     *
     * @param host server hostname or IP
     * @param port server TCP port
     */
    public void startManualConnectionAsync(String host, int port) {
        connectionPanel.setControlsEnabled(false);
        connectionPanel.clearFeedback();
        headerPanel.getConnectionStatusPanel().updateStatus(ConnectionState.DISCOVERING, host + ":" + port);
        loadingPanel.startLoading("Connecting Staff Console to " + host + ":" + port + "...");

        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                connectStaffInternal(host, port);
                return null;
            }

            @Override
            protected void done() {
                connectionPanel.setControlsEnabled(true);
                try {
                    get();
                    onConnectionEstablished(host, port);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    onConnectionFailed(cause.getMessage());
                }
            }
        }.execute();
    }

    private synchronized void connectStaffInternal(String host, int port) {
        closeClientOnly();
        StaffClient candidate = new StaffClient(host, port);
        candidate.connect();
        this.staffClient = candidate;
    }

    private void onConnectionEstablished(String host, int port) {
        String endpoint = host + ":" + port;
        headerPanel.getConnectionStatusPanel().updateStatus(ConnectionState.CONNECTED, endpoint);
        loadingPanel.stopLoading("Staff console connected to " + endpoint);
        showScreen(SCREEN_DASHBOARD);
        startRefreshQueueAsync();
    }

    private void onConnectionFailed(String errorMsg) {
        String cleanMsg = errorMsg != null ? errorMsg : "Failed to connect to server";
        headerPanel.getConnectionStatusPanel().updateStatus(ConnectionState.ERROR, null);
        connectionPanel.showError(cleanMsg);
        loadingPanel.showError(cleanMsg);
    }

    /**
     * Refreshes the waiting queue table and service queue status on a background {@link SwingWorker} thread.
     */
    public void startRefreshQueueAsync() {
        StaffClient activeClient = this.staffClient;
        if (activeClient == null || !activeClient.isConnected()) {
            handleServerDisconnection("Not connected to server. Please reconnect.");
            return;
        }

        String serviceId = dashboardPanel.getCounterSelectionPanel().getSelectedServiceId();
        loadingPanel.startLoading("Loading waiting queue for " + serviceId + "...");

        new SwingWorker<QueueViewSnapshot, Void>() {
            @Override
            protected QueueViewSnapshot doInBackground() {
                Response waitingResp = activeClient.requireSuccess(activeClient.requestWaitingQueue(serviceId));
                Response statusResp = activeClient.requireSuccess(activeClient.requestQueueStatus(serviceId));

                @SuppressWarnings("unchecked")
                List<String> tokens = waitingResp.getPayload().get("waitingTokens") instanceof List<?> list
                        ? (List<String>) list
                        : Collections.emptyList();
                String currentToken = statusResp.getPayloadString("currentToken");
                return new QueueViewSnapshot(serviceId, tokens, currentToken);
            }

            @Override
            protected void done() {
                try {
                    QueueViewSnapshot snap = get();
                    dashboardPanel.getWaitingQueueTablePanel().updateWaitingQueue(
                            snap.serviceId(),
                            snap.waitingTokens(),
                            snap.currentActiveToken()
                    );
                    loadingPanel.stopLoading("Waiting queue refreshed for " + snap.serviceId()
                            + " (" + snap.waitingTokens().size() + " waiting)");
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    if (!activeClient.isConnected()) {
                        handleServerDisconnection("Server disconnected: " + cause.getMessage());
                    } else {
                        dashboardPanel.getOperationControlsPanel().showFeedback(cause.getMessage(), true);
                        loadingPanel.showError(cause.getMessage());
                    }
                }
            }
        }.execute();
    }

    /**
     * Sends a {@code CALL_NEXT_TOKEN} request for the selected service and counter on a
     * background {@link SwingWorker} thread.
     */
    public void startCallNextTokenAsync() {
        StaffClient activeClient = this.staffClient;
        if (activeClient == null || !activeClient.isConnected()) {
            handleServerDisconnection("Disconnected from server.");
            return;
        }

        String serviceId = dashboardPanel.getCounterSelectionPanel().getSelectedServiceId();
        String counterId = dashboardPanel.getCounterSelectionPanel().getSelectedCounterId();
        if (counterId.isEmpty()) {
            dashboardPanel.getOperationControlsPanel().showFeedback("Counter ID cannot be empty.", true);
            return;
        }

        dashboardPanel.setControlsEnabled(false);
        loadingPanel.startLoading("Calling next token for " + serviceId + " to " + counterId + "...");

        new SwingWorker<Response, Void>() {
            @Override
            protected Response doInBackground() {
                return activeClient.callNextToken(serviceId, counterId);
            }

            @Override
            protected void done() {
                dashboardPanel.setControlsEnabled(true);
                try {
                    Response response = get();
                    if (response.isError()) {
                        dashboardPanel.getOperationControlsPanel().showFeedback(response.getMessage(), true);
                        loadingPanel.showError(response.getMessage());
                        return;
                    }

                    String calledToken = response.getPayloadString("calledToken");
                    dashboardPanel.getOperationControlsPanel().updateCounterToken(
                            calledToken,
                            serviceId,
                            counterId,
                            "CALLED"
                    );
                    dashboardPanel.getOperationControlsPanel().showFeedback(
                            "Called token " + calledToken + " to " + counterId,
                            false
                    );
                    loadingPanel.stopLoading("Called token " + calledToken + " to " + counterId);
                    startRefreshQueueAsync();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    if (!activeClient.isConnected()) {
                        handleServerDisconnection("Server disconnected: " + cause.getMessage());
                    } else {
                        dashboardPanel.getOperationControlsPanel().showFeedback(cause.getMessage(), true);
                        loadingPanel.showError(cause.getMessage());
                    }
                }
            }
        }.execute();
    }

    /**
     * Sends a {@code MARK_TOKEN_SERVED} request for the counter's active token on a
     * background {@link SwingWorker} thread.
     */
    public void startMarkTokenServedAsync() {
        StaffClient activeClient = this.staffClient;
        if (activeClient == null || !activeClient.isConnected()) {
            handleServerDisconnection("Disconnected from server.");
            return;
        }

        String activeToken = dashboardPanel.getOperationControlsPanel().getActiveCounterToken();
        String serviceId = dashboardPanel.getCounterSelectionPanel().getSelectedServiceId();
        String counterId = dashboardPanel.getCounterSelectionPanel().getSelectedCounterId();

        if (activeToken == null || activeToken.isBlank()) {
            dashboardPanel.getOperationControlsPanel().showFeedback(
                    "No active token is currently called at this counter.",
                    true
            );
            return;
        }

        dashboardPanel.setControlsEnabled(false);
        loadingPanel.startLoading("Marking token " + activeToken + " as served at " + counterId + "...");

        new SwingWorker<Response, Void>() {
            @Override
            protected Response doInBackground() {
                return activeClient.markTokenServed(activeToken, counterId);
            }

            @Override
            protected void done() {
                dashboardPanel.setControlsEnabled(true);
                try {
                    Response response = get();
                    if (response.isError()) {
                        dashboardPanel.getOperationControlsPanel().showFeedback(response.getMessage(), true);
                        loadingPanel.showError(response.getMessage());
                        return;
                    }

                    dashboardPanel.getOperationControlsPanel().updateCounterToken(
                            null,
                            serviceId,
                            counterId,
                            "SERVED"
                    );
                    dashboardPanel.getOperationControlsPanel().showFeedback(
                            "Token " + activeToken + " marked as SERVED.",
                            false
                    );
                    loadingPanel.stopLoading("Token " + activeToken + " marked as SERVED.");
                    startRefreshQueueAsync();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    if (!activeClient.isConnected()) {
                        handleServerDisconnection("Server disconnected: " + cause.getMessage());
                    } else {
                        dashboardPanel.getOperationControlsPanel().showFeedback(cause.getMessage(), true);
                        loadingPanel.showError(cause.getMessage());
                    }
                }
            }
        }.execute();
    }

    /**
     * Sends a {@code SKIP_TOKEN} request for the counter's active token on a
     * background {@link SwingWorker} thread.
     *
     * @param reason optional skip reason
     */
    public void startSkipTokenAsync(String reason) {
        StaffClient activeClient = this.staffClient;
        if (activeClient == null || !activeClient.isConnected()) {
            handleServerDisconnection("Disconnected from server.");
            return;
        }

        String activeToken = dashboardPanel.getOperationControlsPanel().getActiveCounterToken();
        String serviceId = dashboardPanel.getCounterSelectionPanel().getSelectedServiceId();
        String counterId = dashboardPanel.getCounterSelectionPanel().getSelectedCounterId();

        if (activeToken == null || activeToken.isBlank()) {
            dashboardPanel.getOperationControlsPanel().showFeedback(
                    "No active token is currently called at this counter to skip.",
                    true
            );
            return;
        }

        dashboardPanel.setControlsEnabled(false);
        loadingPanel.startLoading("Skipping token " + activeToken + " at " + counterId + "...");

        new SwingWorker<Response, Void>() {
            @Override
            protected Response doInBackground() {
                return activeClient.skipToken(activeToken, counterId, reason);
            }

            @Override
            protected void done() {
                dashboardPanel.setControlsEnabled(true);
                try {
                    Response response = get();
                    if (response.isError()) {
                        dashboardPanel.getOperationControlsPanel().showFeedback(response.getMessage(), true);
                        loadingPanel.showError(response.getMessage());
                        return;
                    }

                    dashboardPanel.getOperationControlsPanel().getSkipReasonField().setText("");
                    dashboardPanel.getOperationControlsPanel().updateCounterToken(
                            null,
                            serviceId,
                            counterId,
                            "SKIPPED"
                    );
                    dashboardPanel.getOperationControlsPanel().showFeedback(
                            "Token " + activeToken + " marked as SKIPPED.",
                            false
                    );
                    loadingPanel.stopLoading("Token " + activeToken + " skipped.");
                    startRefreshQueueAsync();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    if (!activeClient.isConnected()) {
                        handleServerDisconnection("Server disconnected: " + cause.getMessage());
                    } else {
                        dashboardPanel.getOperationControlsPanel().showFeedback(cause.getMessage(), true);
                        loadingPanel.showError(cause.getMessage());
                    }
                }
            }
        }.execute();
    }

    /**
     * Handles an unexpected server disconnection by closing the socket, updating the
     * status indicator, and alerting the staff operator.
     *
     * @param reason disconnection reason
     */
    public void handleServerDisconnection(String reason) {
        closeClientOnly();
        String msg = reason != null ? reason : "Disconnected from QueueLess server.";
        headerPanel.getConnectionStatusPanel().updateStatus(ConnectionState.ERROR, "Disconnected");
        connectionPanel.showError(msg);
        dashboardPanel.getOperationControlsPanel().showFeedback(msg, true);
        loadingPanel.showError(msg);
    }

    /**
     * Disconnects the staff session and returns to the Staff Connection screen.
     */
    public void disconnectAndReturnHome() {
        close();
        headerPanel.getConnectionStatusPanel().updateStatus(ConnectionState.DISCONNECTED, null);
        loadingPanel.stopLoading("Disconnected");
        showScreen(SCREEN_CONNECTION);
    }

    private synchronized void closeClientOnly() {
        if (staffClient != null) {
            staffClient.close();
            staffClient = null;
        }
    }

    @Override
    public synchronized void close() {
        closeClientOnly();
    }

    public JPanel getRootPanel() {
        return rootPanel;
    }

    public String getCurrentScreen() {
        return currentScreen;
    }

    public HeaderPanel getHeaderPanel() {
        return headerPanel;
    }

    public NavigationPanel getNavigationPanel() {
        return navigationPanel;
    }

    public LoadingPanel getLoadingPanel() {
        return loadingPanel;
    }

    public StaffConnectionPanel getConnectionPanel() {
        return connectionPanel;
    }

    public StaffDashboardPanel getDashboardPanel() {
        return dashboardPanel;
    }

    public StaffClient getStaffClient() {
        return staffClient;
    }

    private record QueueViewSnapshot(
            String serviceId,
            List<String> waitingTokens,
            String currentActiveToken
    ) {
    }

    /**
     * Launches the QueueLess Staff Counter Desktop Application window.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("QueueLess StaffApplication cannot open a JFrame in headless mode.");
            return;
        }
        SwingUtilities.invokeLater(() -> {
            UiTheme.install();
            StaffApplication app = new StaffApplication();
            JFrame frame = new JFrame("QueueLess – Staff Counter Management Console");
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            frame.setContentPane(app.getRootPanel());
            frame.setMinimumSize(new Dimension(960, 620));
            frame.setSize(new Dimension(1040, 660));
            frame.setLocationRelativeTo(null);
            frame.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosed(WindowEvent e) {
                    app.close();
                }
            });
            frame.setVisible(true);
        });
    }
}
