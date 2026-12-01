package com.queueless.ui.customer;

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
 * Screen 5 of the Customer Application: Token Confirmation Screen.
 * <p>
 * Displays the newly issued virtual token number, initial queue position, and
 * estimated waiting time immediately after joining a service queue.
 * </p>
 */
public class TokenConfirmationPanel extends JPanel {

    private final TokenCard tokenCard;
    private final StatusCard positionCard;
    private final StatusCard waitTimeCard;
    private final CustomButton trackLiveButton;

    public TokenConfirmationPanel(Runnable onProceedToLiveTracking) {
        super(new BorderLayout(0, 18));
        setBackground(UiTheme.BACKGROUND_MAIN);
        setBorder(BorderFactory.createEmptyBorder(24, 32, 24, 32));

        // Header
        JPanel headerStack = new JPanel();
        headerStack.setOpaque(false);
        headerStack.setLayout(new BoxLayout(headerStack, BoxLayout.Y_AXIS));

        JLabel title = new JLabel("Virtual Token Confirmed!");
        title.setFont(UiTheme.FONT_TITLE);
        title.setForeground(UiTheme.SUCCESS_GREEN);

        JLabel subtitle = new JLabel("Your token has been issued. Proceed to Live Queue Tracking to monitor real-time calls.");
        subtitle.setFont(UiTheme.FONT_BODY);
        subtitle.setForeground(UiTheme.TEXT_SECONDARY);

        headerStack.add(title);
        headerStack.add(Box.createVerticalStrut(4));
        headerStack.add(subtitle);
        add(headerStack, BorderLayout.NORTH);

        // Center Content: Hero TokenCard + Position & Wait Time StatusCards
        JPanel centerGrid = new JPanel(new GridLayout(1, 3, 18, 18));
        centerGrid.setOpaque(false);

        tokenCard = new TokenCard("Issued Virtual Token");
        positionCard = new StatusCard("Initial Queue Position", "---", "1-based FIFO position");
        waitTimeCard = new StatusCard("Estimated Wait Time", "---", "Approximate minutes");

        centerGrid.add(tokenCard);
        centerGrid.add(positionCard);
        centerGrid.add(waitTimeCard);
        add(centerGrid, BorderLayout.CENTER);

        // Footer button
        JPanel footerFlow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        footerFlow.setOpaque(false);

        trackLiveButton = new CustomButton("Open Live Queue Tracker", CustomButton.Variant.PRIMARY);
        trackLiveButton.addActionListener(e -> {
            if (onProceedToLiveTracking != null) {
                onProceedToLiveTracking.run();
            }
        });
        footerFlow.add(trackLiveButton);
        add(footerFlow, BorderLayout.SOUTH);
    }

    public void displayConfirmation(
            String customerName,
            String tokenNumber,
            String serviceId,
            int position,
            int estimatedWaitMinutes
    ) {
        tokenCard.updateToken(tokenNumber, serviceId, "WAITING", "Customer: " + customerName);
        positionCard.setValue("#" + position);
        waitTimeCard.setValue(estimatedWaitMinutes + " min");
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

    public CustomButton getTrackLiveButton() {
        return trackLiveButton;
    }
}
