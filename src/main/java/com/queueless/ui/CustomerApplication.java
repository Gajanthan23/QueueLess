package com.queueless.ui;

import com.queueless.client.CustomerClient;
import com.queueless.client.TcpClient.TcpClientException;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.network.discovery.DiscoveryClient;
import com.queueless.network.discovery.DiscoveryResult;
import com.queueless.network.multicast.AnnouncementMessage;
import com.queueless.network.multicast.MulticastConfig;
import com.queueless.network.multicast.MulticastListener;
import com.queueless.ui.components.ConnectionStatusPanel.ConnectionState;
import com.queueless.ui.components.HeaderPanel;
import com.queueless.ui.components.LoadingPanel;
import com.queueless.ui.components.NavigationPanel;
import com.queueless.ui.components.UiTheme;
import com.queueless.ui.customer.CustomerDetailsPanel;
import com.queueless.ui.customer.JoinQueuePanel;
import com.queueless.ui.customer.LiveQueueTrackingPanel;
import com.queueless.ui.customer.ServiceSelectionPanel;
import com.queueless.ui.customer.TokenConfirmationPanel;
import com.queueless.ui.customer.WelcomeConnectionPanel;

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
import java.util.List;
import java.util.Optional;

/**
 * Runnable entry point and main controller for the QueueLess Customer Desktop Application.
 *
 * <p>Manages the 6 customer workflow screens, asynchronous {@link SwingWorker} communication
 * through {@link CustomerClient} and {@link DiscoveryClient}, and real-time token call
 * notifications via {@link MulticastListener}.</p>
 */
public class CustomerApplication implements AutoCloseable {

    public static final String SCREEN_WELCOME = "WELCOME_CONNECTION";
    public static final String SCREEN_SERVICE = "SERVICE_SELECTION";
    public static final String SCREEN_DETAILS = "CUSTOMER_DETAILS";
    public static final String SCREEN_JOIN = "JOIN_QUEUE";
    public static final String SCREEN_CONFIRMATION = "TOKEN_CONFIRMATION";
    public static final String SCREEN_TRACKING = "LIVE_TRACKING";

    private static final List<String> WORKFLOW_STEPS = List.of(
            "Connect",
            "Select Service",
            "Your Details",
            "Join Queue",
            "Confirmation",
            "Live Tracker"
    );

    private final JPanel rootPanel;
    private final CardLayout cardLayout;
    private final JPanel cardsContainer;

    private final HeaderPanel headerPanel;
    private final NavigationPanel navigationPanel;
    private final LoadingPanel loadingPanel;

    private final WelcomeConnectionPanel welcomePanel;
    private final ServiceSelectionPanel serviceSelectionPanel;
    private final CustomerDetailsPanel customerDetailsPanel;
    private final JoinQueuePanel joinQueuePanel;
    private final TokenConfirmationPanel tokenConfirmationPanel;
    private final LiveQueueTrackingPanel liveTrackingPanel;

    private DiscoveryClient discoveryClient;
    private CustomerClient customerClient;
    private MulticastListener multicastListener;
    private String multicastGroup = MulticastConfig.DEFAULT_MULTICAST_GROUP;
    private int multicastPort = MulticastConfig.DEFAULT_MULTICAST_PORT;

    private String currentScreen = SCREEN_WELCOME;
    private String selectedServiceId = "REGISTRATION";
    private String customerName = "";
    private String issuedTokenNumber = "";

    /**
     * Creates a new CustomerApplication initialized with default discovery and multicast parameters.
     */
    public CustomerApplication() {
        this(new DiscoveryClient(), MulticastConfig.DEFAULT_MULTICAST_GROUP, MulticastConfig.DEFAULT_MULTICAST_PORT);
    }

    /**
     * Creates a CustomerApplication with custom discovery and multicast settings (useful for testing).
     *
     * @param discoveryClient custom UDP discovery client
     * @param multicastGroup  UDP multicast group address
     * @param multicastPort   UDP multicast port
     */
    public CustomerApplication(DiscoveryClient discoveryClient, String multicastGroup, int multicastPort) {
        UiTheme.install();
        this.discoveryClient = discoveryClient != null ? discoveryClient : new DiscoveryClient();
        this.multicastGroup = multicastGroup != null ? multicastGroup : MulticastConfig.DEFAULT_MULTICAST_GROUP;
        this.multicastPort = multicastPort;

        rootPanel = new JPanel(new BorderLayout());
        rootPanel.setBackground(UiTheme.BACKGROUND_MAIN);

        // Top Header + Step Navigation
        JPanel topContainer = new JPanel(new BorderLayout());
        headerPanel = new HeaderPanel(
                "QueueLess Customer Portal",
                "Smart Virtual Token & Real-Time Queue Management"
        );
        navigationPanel = new NavigationPanel(WORKFLOW_STEPS, "Disconnect", this::disconnectAndReturnHome);
        topContainer.add(headerPanel, BorderLayout.NORTH);
        topContainer.add(navigationPanel, BorderLayout.SOUTH);
        rootPanel.add(topContainer, BorderLayout.NORTH);

        // Center CardLayout with all 6 screens
        cardLayout = new CardLayout();
        cardsContainer = new JPanel(cardLayout);
        cardsContainer.setBackground(UiTheme.BACKGROUND_MAIN);

        welcomePanel = new WelcomeConnectionPanel(
                this::startAutoDiscoveryAsync,
                this::startManualConnectionAsync
        );
        serviceSelectionPanel = new ServiceSelectionPanel(
                this::disconnectAndReturnHome,
                this::handleServiceChosen
        );
        customerDetailsPanel = new CustomerDetailsPanel(
                () -> showScreen(SCREEN_SERVICE),
                this::handleCustomerDetailsConfirmed
        );
        joinQueuePanel = new JoinQueuePanel(
                () -> showScreen(SCREEN_DETAILS),
                this::startJoinQueueAsync
        );
        tokenConfirmationPanel = new TokenConfirmationPanel(
                this::openLiveTrackingScreen
        );
        liveTrackingPanel = new LiveQueueTrackingPanel(
                this::startRefreshTrackingAsync,
                () -> showScreen(SCREEN_SERVICE)
        );

        cardsContainer.add(welcomePanel, SCREEN_WELCOME);
        cardsContainer.add(serviceSelectionPanel, SCREEN_SERVICE);
        cardsContainer.add(customerDetailsPanel, SCREEN_DETAILS);
        cardsContainer.add(joinQueuePanel, SCREEN_JOIN);
        cardsContainer.add(tokenConfirmationPanel, SCREEN_CONFIRMATION);
        cardsContainer.add(liveTrackingPanel, SCREEN_TRACKING);

        rootPanel.add(cardsContainer, BorderLayout.CENTER);

        // Bottom Loading / Status Bar
        loadingPanel = new LoadingPanel();
        rootPanel.add(loadingPanel, BorderLayout.SOUTH);

        showScreen(SCREEN_WELCOME);
    }

    /**
     * Switches the visible card in the customer workflow and updates the navigation breadcrumb.
     *
     * @param screenId screen constant ({@link #SCREEN_WELCOME}, {@link #SCREEN_SERVICE}, etc.)
     */
    public void showScreen(String screenId) {
        this.currentScreen = screenId;
        cardLayout.show(cardsContainer, screenId);
        int stepIdx = switch (screenId) {
            case SCREEN_WELCOME -> 0;
            case SCREEN_SERVICE -> 1;
            case SCREEN_DETAILS -> 2;
            case SCREEN_JOIN -> 3;
            case SCREEN_CONFIRMATION -> 4;
            case SCREEN_TRACKING -> 5;
            default -> 0;
        };
        navigationPanel.setActiveStep(stepIdx);
        rootPanel.revalidate();
        rootPanel.repaint();
    }

    /**
     * Launches UDP Broadcast server discovery on a background {@link SwingWorker} thread
     * and connects {@link CustomerClient} when a server is found.
     */
    public void startAutoDiscoveryAsync() {
        welcomePanel.setControlsEnabled(false);
        welcomePanel.clearFeedback();
        headerPanel.getConnectionStatusPanel().updateStatus(ConnectionState.DISCOVERING, null);
        loadingPanel.startLoading("Broadcasting UDP discovery probe on port " + discoveryClient.getDiscoveryPort() + "...");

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
                connectClientInternal(result.getHost(), result.getTcpPort());
                return result;
            }

            @Override
            protected void done() {
                welcomePanel.setControlsEnabled(true);
                try {
                    DiscoveryResult result = get();
                    welcomePanel.setHostAndPort(result.getHost(), result.getTcpPort());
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
        welcomePanel.setControlsEnabled(false);
        welcomePanel.clearFeedback();
        headerPanel.getConnectionStatusPanel().updateStatus(ConnectionState.DISCOVERING, host + ":" + port);
        loadingPanel.startLoading("Connecting to QueueLess server at " + host + ":" + port + "...");

        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                connectClientInternal(host, port);
                return null;
            }

            @Override
            protected void done() {
                welcomePanel.setControlsEnabled(true);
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

    private synchronized void connectClientInternal(String host, int port) {
        closeClientOnly();
        CustomerClient candidate = new CustomerClient(host, port);
        candidate.connect();
        this.customerClient = candidate;
        startMulticastSubscriberSafe();
    }

    private void onConnectionEstablished(String host, int port) {
        String endpoint = host + ":" + port;
        headerPanel.getConnectionStatusPanel().updateStatus(ConnectionState.CONNECTED, endpoint);
        loadingPanel.stopLoading("Connected to server at " + endpoint);
        showScreen(SCREEN_SERVICE);
    }

    private void onConnectionFailed(String errorMsg) {
        String cleanMsg = errorMsg != null ? errorMsg : "Unable to connect to QueueLess server";
        headerPanel.getConnectionStatusPanel().updateStatus(ConnectionState.ERROR, null);
        welcomePanel.showError(cleanMsg);
        loadingPanel.showError(cleanMsg);
    }

    private void handleServiceChosen(String serviceId) {
        this.selectedServiceId = serviceId;
        customerDetailsPanel.setSelectedService(serviceId);
        showScreen(SCREEN_DETAILS);
    }

    private void handleCustomerDetailsConfirmed(String enteredName) {
        this.customerName = enteredName;
        joinQueuePanel.updateSummary(this.customerName, this.selectedServiceId, "Checking...");
        showScreen(SCREEN_JOIN);
        fetchServicePreviewAsync();
    }

    private void fetchServicePreviewAsync() {
        CustomerClient activeClient = this.customerClient;
        if (activeClient == null || !activeClient.isConnected()) {
            return;
        }
        String service = this.selectedServiceId;
        new SwingWorker<Response, Void>() {
            @Override
            protected Response doInBackground() {
                return activeClient.requestQueueStatus(service);
            }

            @Override
            protected void done() {
                try {
                    Response status = get();
                    if (status != null && status.isSuccess()) {
                        Integer count = status.getPayloadInt("waitingCount");
                        joinQueuePanel.updateSummary(
                                customerName,
                                selectedServiceId,
                                (count != null ? count : 0) + " waiting"
                        );
                    }
                } catch (Exception ignored) {
                    // Leave preview card at default text if status preview fails
                }
            }
        }.execute();
    }

    /**
     * Submits the {@code JOIN_QUEUE} request on a background {@link SwingWorker} thread.
     */
    public void startJoinQueueAsync() {
        CustomerClient activeClient = this.customerClient;
        if (activeClient == null || !activeClient.isConnected()) {
            handleServerDisconnection("Not connected to server. Please reconnect.");
            return;
        }

        joinQueuePanel.setControlsEnabled(false);
        loadingPanel.startLoading("Requesting virtual token for " + selectedServiceId + "...");

        String nameToJoin = this.customerName;
        String serviceToJoin = this.selectedServiceId;

        new SwingWorker<Response, Void>() {
            @Override
            protected Response doInBackground() {
                return activeClient.joinQueue(nameToJoin, serviceToJoin);
            }

            @Override
            protected void done() {
                joinQueuePanel.setControlsEnabled(true);
                try {
                    Response response = get();
                    if (response.isError()) {
                        joinQueuePanel.showError(response.getMessage());
                        loadingPanel.showError("Join failed: " + response.getMessage());
                        return;
                    }

                    issuedTokenNumber = response.getPayloadString("tokenNumber");
                    int position = response.getPayloadInt("position") != null
                            ? response.getPayloadInt("position")
                            : 1;
                    int waitTime = response.getPayloadInt("estimatedWaitingTime") != null
                            ? response.getPayloadInt("estimatedWaitingTime")
                            : 0;

                    tokenConfirmationPanel.displayConfirmation(
                            nameToJoin,
                            issuedTokenNumber,
                            serviceToJoin,
                            position,
                            waitTime
                    );
                    liveTrackingPanel.updateTrackingState(
                            nameToJoin,
                            issuedTokenNumber,
                            serviceToJoin,
                            "WAITING",
                            position,
                            waitTime,
                            "NONE",
                            position
                    );
                    loadingPanel.stopLoading("Virtual token " + issuedTokenNumber + " issued.");
                    showScreen(SCREEN_CONFIRMATION);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    if (!activeClient.isConnected()) {
                        handleServerDisconnection("Lost connection to server: " + cause.getMessage());
                    } else {
                        joinQueuePanel.showError(cause.getMessage());
                        loadingPanel.showError(cause.getMessage());
                    }
                }
            }
        }.execute();
    }

    private void openLiveTrackingScreen() {
        showScreen(SCREEN_TRACKING);
        startRefreshTrackingAsync();
    }

    /**
     * Queries the server for the latest token status, queue position, estimated wait time,
     * and service queue status on a background {@link SwingWorker} thread.
     */
    public void startRefreshTrackingAsync() {
        CustomerClient activeClient = this.customerClient;
        if (activeClient == null || !activeClient.isConnected()) {
            handleServerDisconnection("Disconnected from server. Please reconnect.");
            return;
        }
        if (issuedTokenNumber == null || issuedTokenNumber.isBlank()) {
            return;
        }

        liveTrackingPanel.setControlsEnabled(false);
        loadingPanel.startLoading("Refreshing live queue status for token " + issuedTokenNumber + "...");

        String token = this.issuedTokenNumber;
        String service = this.selectedServiceId;

        new SwingWorker<TrackingSnapshot, Void>() {
            @Override
            protected TrackingSnapshot doInBackground() {
                Response infoResp = activeClient.requireSuccess(activeClient.requestTokenInfo(token));
                Response posResp = activeClient.requireSuccess(activeClient.requestQueuePosition(token));
                Response waitResp = activeClient.requireSuccess(activeClient.requestEstimatedWaitingTime(token, service));
                Response statusResp = activeClient.requireSuccess(activeClient.requestQueueStatus(service));

                return new TrackingSnapshot(
                        infoResp.getPayloadString("status"),
                        posResp.getPayloadInt("position") != null ? posResp.getPayloadInt("position") : 0,
                        waitResp.getPayloadInt("estimatedWaitingTime") != null ? waitResp.getPayloadInt("estimatedWaitingTime") : 0,
                        statusResp.getPayloadString("currentToken"),
                        statusResp.getPayloadInt("waitingCount") != null ? statusResp.getPayloadInt("waitingCount") : 0
                );
            }

            @Override
            protected void done() {
                liveTrackingPanel.setControlsEnabled(true);
                try {
                    TrackingSnapshot snap = get();
                    liveTrackingPanel.updateTrackingState(
                            customerName,
                            token,
                            service,
                            snap.tokenStatus(),
                            snap.position(),
                            snap.waitMinutes(),
                            snap.currentToken(),
                            snap.waitingCount()
                    );
                    liveTrackingPanel.showFeedback("Last refreshed successfully for token " + token, false);
                    loadingPanel.stopLoading("Queue status updated for " + token);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    if (!activeClient.isConnected()) {
                        handleServerDisconnection("Server disconnected: " + cause.getMessage());
                    } else {
                        liveTrackingPanel.showFeedback("Refresh error: " + cause.getMessage(), true);
                        loadingPanel.showError("Refresh error: " + cause.getMessage());
                    }
                }
            }
        }.execute();
    }

    private synchronized void startMulticastSubscriberSafe() {
        stopMulticastSubscriberSafe();
        try {
            MulticastListener listener = new MulticastListener(multicastGroup, multicastPort);
            listener.addCallback(this::onMulticastAnnouncementReceived);
            listener.start();
            this.multicastListener = listener;
        } catch (Exception ignored) {
            // Multicast listening is best-effort if network adapter blocks multicast
        }
    }

    /**
     * Handles an incoming {@link AnnouncementMessage} (marshaling onto the Swing EDT if called
     * from the background multicast listener thread).
     *
     * @param announcement multicast announcement message
     */
    public void onMulticastAnnouncementReceived(AnnouncementMessage announcement) {
        if (announcement == null) {
            return;
        }
        Runnable uiUpdate = () -> {
            liveTrackingPanel.displayMulticastAnnouncement(announcement);
            loadingPanel.stopLoading("Live announcement received: Token "
                    + announcement.getTokenNumber() + " -> Counter " + announcement.getCounterId());
        };
        if (SwingUtilities.isEventDispatchThread()) {
            uiUpdate.run();
        } else {
            SwingUtilities.invokeLater(uiUpdate);
        }
    }

    /**
     * Handles an unexpected server disconnection by closing the socket, updating the
     * header status indicator, and showing a descriptive message to the customer.
     *
     * @param reason disconnection reason
     */
    public void handleServerDisconnection(String reason) {
        closeClientOnly();
        String msg = reason != null ? reason : "Disconnected from QueueLess server.";
        headerPanel.getConnectionStatusPanel().updateStatus(ConnectionState.ERROR, "Disconnected");
        welcomePanel.showError(msg);
        liveTrackingPanel.showFeedback(msg, true);
        loadingPanel.showError(msg);
    }

    /**
     * Disconnects any active client session and returns to the Welcome Connection screen.
     */
    public void disconnectAndReturnHome() {
        close();
        headerPanel.getConnectionStatusPanel().updateStatus(ConnectionState.DISCONNECTED, null);
        loadingPanel.stopLoading("Disconnected");
        showScreen(SCREEN_WELCOME);
    }

    private synchronized void closeClientOnly() {
        if (customerClient != null) {
            customerClient.close();
            customerClient = null;
        }
    }

    private synchronized void stopMulticastSubscriberSafe() {
        if (multicastListener != null) {
            multicastListener.close();
            multicastListener = null;
        }
    }

    @Override
    public synchronized void close() {
        stopMulticastSubscriberSafe();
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

    public WelcomeConnectionPanel getWelcomePanel() {
        return welcomePanel;
    }

    public ServiceSelectionPanel getServiceSelectionPanel() {
        return serviceSelectionPanel;
    }

    public CustomerDetailsPanel getCustomerDetailsPanel() {
        return customerDetailsPanel;
    }

    public JoinQueuePanel getJoinQueuePanel() {
        return joinQueuePanel;
    }

    public TokenConfirmationPanel getTokenConfirmationPanel() {
        return tokenConfirmationPanel;
    }

    public LiveQueueTrackingPanel getLiveTrackingPanel() {
        return liveTrackingPanel;
    }

    public CustomerClient getCustomerClient() {
        return customerClient;
    }

    public String getSelectedServiceId() {
        return selectedServiceId;
    }

    public String getCustomerName() {
        return customerName;
    }

    public String getIssuedTokenNumber() {
        return issuedTokenNumber;
    }

    private record TrackingSnapshot(
            String tokenStatus,
            int position,
            int waitMinutes,
            String currentToken,
            int waitingCount
    ) {
    }

    /**
     * Launches the QueueLess Customer Desktop Application window.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("QueueLess CustomerApplication cannot open a JFrame in headless mode.");
            return;
        }
        SwingUtilities.invokeLater(() -> {
            UiTheme.install();
            CustomerApplication app = new CustomerApplication();
            JFrame frame = new JFrame("QueueLess – Customer Virtual Token Portal");
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            frame.setContentPane(app.getRootPanel());
            frame.setMinimumSize(new Dimension(920, 600));
            frame.setSize(new Dimension(980, 640));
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
