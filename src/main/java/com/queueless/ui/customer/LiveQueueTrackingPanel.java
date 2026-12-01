package com.queueless.ui.customer;

import com.queueless.network.multicast.AnnouncementMessage;
import com.queueless.ui.components.CustomButton;
import com.queueless.ui.components.StatusCard;
import com.queueless.ui.components.TokenCard;
import com.queueless.ui.components.UiTheme;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;

/**
 * Screen 6 of the Customer Application: Live Queue Tracking Screen.
 * <p>
 * Displays the customer's active virtual token, current queue position, estimated
 * waiting time, currently called token for the service, a manual Refresh button,
 * and a live UDP Multicast announcement banner that highlights when the customer's
 * token is called to a service counter.
 * </p>
 */
public class LiveQueueTrackingPanel extends JPanel {

    private final TokenCard tokenCard;
    private final StatusCard positionCard;
    private final StatusCard waitTimeCard;
    private final StatusCard nowServingCard;
    private final JPanel announcementBanner;
    private final JLabel announcementLabel;
    private final JLabel feedbackLabel;
    private final CustomButton refreshButton;
    private final CustomButton newTokenButton;

    private String trackedTokenNumber = "";

    public LiveQueueTrackingPanel(
            Runnable onRefresh,
            Runnable onRequestAnotherToken
    ) {
        super(new BorderLayout(0, 16));
        setBackground(UiTheme.BACKGROUND_MAIN);
        setBorder(BorderFactory.createEmptyBorder(20, 28, 20, 28));

        // Top: Live Multicast Announcement Banner
        announcementBanner = new JPanel(new BorderLayout(12, 0));
        announcementBanner.setBackground(UiTheme.PRIMARY_BLUE_LIGHT);
        announcementBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(UiTheme.PRIMARY_BLUE, 1, true),
                BorderFactory.createEmptyBorder(12, 16, 12, 16)
        ));

        announcementLabel = new JLabel("Listening for real-time UDP Multicast token call announcements...");
        announcementLabel.setFont(UiTheme.FONT_BODY_BOLD);
        announcementLabel.setForeground(UiTheme.PRIMARY_BLUE_DARK);
        announcementLabel.setIcon(UiTheme.createStatusDotIcon(UiTheme.PRIMARY_BLUE, 10));
        announcementBanner.add(announcementLabel, BorderLayout.CENTER);

        add(announcementBanner, BorderLayout.NORTH);

        // Center: TokenCard + 3 Live StatusCards
        JPanel dashboardGrid = new JPanel(new GridLayout(1, 4, 14, 14));
        dashboardGrid.setOpaque(false);

        tokenCard = new TokenCard("Your Virtual Token");
        positionCard = new StatusCard("Queue Position", "---", "Live position in line");
        waitTimeCard = new StatusCard("Estimated Wait", "---", "Minutes remaining");
        nowServingCard = new StatusCard("Now Calling", "NONE", "Active service token");

        dashboardGrid.add(tokenCard);
        dashboardGrid.add(positionCard);
        dashboardGrid.add(waitTimeCard);
        dashboardGrid.add(nowServingCard);

        add(dashboardGrid, BorderLayout.CENTER);

        // Bottom: Feedback + Refresh & New Token controls
        JPanel footerPanel = new JPanel(new BorderLayout());
        footerPanel.setOpaque(false);

        JPanel feedbackStack = new JPanel();
        feedbackStack.setOpaque(false);
        feedbackStack.setLayout(new BoxLayout(feedbackStack, BoxLayout.Y_AXIS));
        feedbackLabel = new JLabel("Ready");
        feedbackLabel.setFont(UiTheme.FONT_SMALL);
        feedbackLabel.setForeground(UiTheme.TEXT_SECONDARY);
        feedbackStack.add(feedbackLabel);
        footerPanel.add(feedbackStack, BorderLayout.WEST);

        JPanel buttonFlow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        buttonFlow.setOpaque(false);

        newTokenButton = new CustomButton("Join Another Queue", CustomButton.Variant.SECONDARY);
        newTokenButton.addActionListener(e -> {
            if (onRequestAnotherToken != null) {
                onRequestAnotherToken.run();
            }
        });

        refreshButton = new CustomButton("Refresh Queue Status", CustomButton.Variant.PRIMARY);
        refreshButton.addActionListener(e -> {
            if (onRefresh != null) {
                onRefresh.run();
            }
        });

        buttonFlow.add(newTokenButton);
        buttonFlow.add(refreshButton);
        footerPanel.add(buttonFlow, BorderLayout.EAST);

        add(footerPanel, BorderLayout.SOUTH);
    }

    /**
     * Updates the live tracking cards from server response data.
     */
    public void updateTrackingState(
            String customerName,
            String tokenNumber,
            String serviceId,
            String tokenStatus,
            int position,
            int estimatedWaitMinutes,
            String currentActiveToken,
            int totalWaitingInService
    ) {
        this.trackedTokenNumber = tokenNumber != null ? tokenNumber.trim() : "";
        tokenCard.updateToken(
                this.trackedTokenNumber,
                serviceId,
                tokenStatus,
                customerName != null ? "Customer: " + customerName : ""
        );
        positionCard.setValue(position > 0 ? "#" + position : "0 (Called/Done)");
        positionCard.setSubtitle("Total waiting in " + serviceId + ": " + totalWaitingInService);
        waitTimeCard.setValue(estimatedWaitMinutes + " min");
        nowServingCard.setValue(
                currentActiveToken != null && !currentActiveToken.isBlank() ? currentActiveToken : "NONE"
        );
    }

    /**
     * Displays a real-time UDP Multicast announcement received from {@code MulticastListener}.
     *
     * @param message received multicast announcement
     */
    public void displayMulticastAnnouncement(AnnouncementMessage message) {
        if (message == null) {
            return;
        }
        boolean isMyToken = !trackedTokenNumber.isEmpty()
                && trackedTokenNumber.equalsIgnoreCase(message.getTokenNumber());

        nowServingCard.setValue(message.getTokenNumber());
        nowServingCard.setSubtitle("Counter: " + message.getCounterId());

        if (isMyToken) {
            announcementBanner.setBackground(UiTheme.SUCCESS_BG);
            announcementLabel.setForeground(UiTheme.SUCCESS_GREEN);
            announcementLabel.setIcon(UiTheme.createStatusDotIcon(UiTheme.SUCCESS_GREEN, 12));
            announcementLabel.setText("YOUR TOKEN " + message.getTokenNumber()
                    + " IS CALLED! Please proceed immediately to Counter " + message.getCounterId()
                    + " (" + message.getServiceId() + ").");
            tokenCard.updateToken(
                    trackedTokenNumber,
                    message.getServiceId(),
                    "CALLED",
                    "Proceed to Counter: " + message.getCounterId()
            );
            positionCard.setValue("0 (Called)");
            waitTimeCard.setValue("0 min");
        } else {
            announcementBanner.setBackground(UiTheme.PRIMARY_BLUE_LIGHT);
            announcementLabel.setForeground(UiTheme.PRIMARY_BLUE_DARK);
            announcementLabel.setIcon(UiTheme.createStatusDotIcon(UiTheme.PRIMARY_BLUE, 10));
            announcementLabel.setText("Live Announcement [" + message.getType() + "]: Token "
                    + message.getTokenNumber() + " called to Counter " + message.getCounterId()
                    + " (" + message.getServiceId() + ")");
        }
        revalidate();
        repaint();
    }

    public void showFeedback(String message, boolean isError) {
        feedbackLabel.setForeground(isError ? UiTheme.DANGER_RED : UiTheme.TEXT_SECONDARY);
        feedbackLabel.setText(message != null ? message : " ");
    }

    public void setControlsEnabled(boolean enabled) {
        refreshButton.setEnabled(enabled);
        newTokenButton.setEnabled(enabled);
    }

    public TokenCard getTokenCard() {
        return tokenCard;
    }

    public StatusCard getPositionCard() {
        return positionCard;
    }

    public StatusCard getWaitTimeCard() {
        return waitTimeCard;
    }

    public StatusCard getNowServingCard() {
        return nowServingCard;
    }

    public String getAnnouncementText() {
        return announcementLabel.getText();
    }

    public String getFeedbackText() {
        return feedbackLabel.getText();
    }

    public CustomButton getRefreshButton() {
        return refreshButton;
    }

    public CustomButton getNewTokenButton() {
        return newTokenButton;
    }
}
