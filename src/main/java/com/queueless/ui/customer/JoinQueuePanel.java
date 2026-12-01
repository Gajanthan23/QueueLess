package com.queueless.ui.customer;

import com.queueless.ui.components.CustomButton;
import com.queueless.ui.components.StatusCard;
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
 * Screen 4 of the Customer Application: Join Queue Screen.
 * <p>
 * Presents the customer's selected service, entered customer name, and current
 * service queue status preview, allowing the customer to submit their {@code JOIN_QUEUE}
 * request to the central server.
 * </p>
 */
public class JoinQueuePanel extends JPanel {

    private final StatusCard customerNameCard;
    private final StatusCard selectedServiceCard;
    private final StatusCard currentWaitingCard;
    private final CustomButton backButton;
    private final CustomButton joinQueueButton;
    private final JLabel errorLabel;

    public JoinQueuePanel(
            Runnable onBack,
            Runnable onJoinQueue
    ) {
        super(new BorderLayout(0, 18));
        setBackground(UiTheme.BACKGROUND_MAIN);
        setBorder(BorderFactory.createEmptyBorder(24, 32, 24, 32));

        // Header
        JPanel headerStack = new JPanel();
        headerStack.setOpaque(false);
        headerStack.setLayout(new BoxLayout(headerStack, BoxLayout.Y_AXIS));

        JLabel title = new JLabel("Confirm & Join Virtual Queue");
        title.setFont(UiTheme.FONT_TITLE);
        title.setForeground(UiTheme.PRIMARY_BLUE_DARK);

        JLabel subtitle = new JLabel("Verify your details below and click 'Get Virtual Token' to join the queue.");
        subtitle.setFont(UiTheme.FONT_BODY);
        subtitle.setForeground(UiTheme.TEXT_SECONDARY);

        headerStack.add(title);
        headerStack.add(Box.createVerticalStrut(4));
        headerStack.add(subtitle);
        add(headerStack, BorderLayout.NORTH);

        // Summary Cards
        JPanel cardsGrid = new JPanel(new GridLayout(1, 3, 16, 16));
        cardsGrid.setOpaque(false);

        customerNameCard = new StatusCard("Customer Name", "---", "Registered visitor");
        selectedServiceCard = new StatusCard("Selected Service", "---", "Department queue");
        currentWaitingCard = new StatusCard("Current Queue Load", "---", "Waiting ahead");

        cardsGrid.add(customerNameCard);
        cardsGrid.add(selectedServiceCard);
        cardsGrid.add(currentWaitingCard);
        add(cardsGrid, BorderLayout.CENTER);

        // Footer with Error Label + Action Buttons
        JPanel footerPanel = new JPanel(new BorderLayout());
        footerPanel.setOpaque(false);

        errorLabel = new JLabel(" ");
        errorLabel.setFont(UiTheme.FONT_SMALL);
        errorLabel.setForeground(UiTheme.DANGER_RED);
        footerPanel.add(errorLabel, BorderLayout.WEST);

        JPanel buttonFlow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        buttonFlow.setOpaque(false);

        backButton = new CustomButton("Back to Details", CustomButton.Variant.SECONDARY);
        backButton.addActionListener(e -> {
            clearError();
            if (onBack != null) {
                onBack.run();
            }
        });

        joinQueueButton = new CustomButton("Get Virtual Token", CustomButton.Variant.PRIMARY);
        joinQueueButton.addActionListener(e -> {
            clearError();
            if (onJoinQueue != null) {
                onJoinQueue.run();
            }
        });

        buttonFlow.add(backButton);
        buttonFlow.add(joinQueueButton);
        footerPanel.add(buttonFlow, BorderLayout.EAST);

        add(footerPanel, BorderLayout.SOUTH);
    }

    public void updateSummary(String customerName, String serviceId, String waitingInfo) {
        customerNameCard.setValue(customerName != null ? customerName : "---");
        selectedServiceCard.setValue(serviceId != null ? serviceId : "---");
        currentWaitingCard.setValue(waitingInfo != null ? waitingInfo : "Ready");
    }

    public void showError(String message) {
        errorLabel.setText(message != null ? message : "Failed to join queue");
    }

    public void clearError() {
        errorLabel.setText(" ");
    }

    public void setControlsEnabled(boolean enabled) {
        backButton.setEnabled(enabled);
        joinQueueButton.setEnabled(enabled);
    }

    public CustomButton getJoinQueueButton() {
        return joinQueueButton;
    }

    public CustomButton getBackButton() {
        return backButton;
    }

    public String getErrorText() {
        return errorLabel.getText();
    }
}
