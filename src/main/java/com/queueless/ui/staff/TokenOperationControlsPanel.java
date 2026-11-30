package com.queueless.ui.staff;

import com.queueless.ui.components.CustomButton;
import com.queueless.ui.components.TokenCard;
import com.queueless.ui.components.UiTheme;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.function.Consumer;

/**
 * Staff Token Operation Controls component providing buttons to Call Next Token,
 * Mark Token as Served, and Skip Token (with optional reason), along with a
 * {@link TokenCard} showing the counter's currently called token and feedback banner.
 */
public class TokenOperationControlsPanel extends JPanel {

    private final TokenCard currentCounterTokenCard;
    private final CustomButton callNextButton;
    private final CustomButton markServedButton;
    private final CustomButton skipTokenButton;
    private final JTextField skipReasonField;
    private final JLabel feedbackLabel;

    private String activeCounterToken = null;

    public TokenOperationControlsPanel(
            Runnable onCallNext,
            Runnable onMarkServed,
            Consumer<String> onSkipToken
    ) {
        super(new BorderLayout(0, 14));
        setBackground(UiTheme.CARD_WHITE);
        setBorder(UiTheme.createCardBorder(16));

        // Top: Currently Called Token at this Counter
        currentCounterTokenCard = new TokenCard("Currently Called at Counter");
        currentCounterTokenCard.updateToken("NONE", "---", "IDLE", "No active token assigned");
        add(currentCounterTokenCard, BorderLayout.NORTH);

        // Center: Action Buttons & Skip Reason
        JPanel controlsStack = new JPanel();
        controlsStack.setOpaque(false);
        controlsStack.setLayout(new BoxLayout(controlsStack, BoxLayout.Y_AXIS));

        JPanel buttonGrid = new JPanel(new GridLayout(3, 1, 0, 10));
        buttonGrid.setOpaque(false);

        callNextButton = new CustomButton("1. Call Next Token", CustomButton.Variant.PRIMARY);
        callNextButton.addActionListener(e -> {
            if (onCallNext != null) {
                onCallNext.run();
            }
        });

        markServedButton = new CustomButton("2. Mark Token as Served", CustomButton.Variant.SUCCESS);
        markServedButton.addActionListener(e -> {
            if (onMarkServed != null) {
                onMarkServed.run();
            }
        });

        skipReasonField = new JTextField(16);
        skipReasonField.setFont(UiTheme.FONT_BODY);
        skipReasonField.setToolTipText("Optional reason when skipping an absent customer");

        skipTokenButton = new CustomButton("3. Skip Called Token", CustomButton.Variant.WARNING);
        skipTokenButton.addActionListener(e -> {
            if (onSkipToken != null) {
                String reason = skipReasonField.getText() != null ? skipReasonField.getText().trim() : "";
                onSkipToken.accept(reason.isEmpty() ? null : reason);
            }
        });

        buttonGrid.add(callNextButton);
        buttonGrid.add(markServedButton);
        buttonGrid.add(skipTokenButton);
        controlsStack.add(buttonGrid);
        controlsStack.add(Box.createVerticalStrut(12));

        // Skip Reason Input
        JPanel reasonPanel = new JPanel(new BorderLayout(0, 4));
        reasonPanel.setOpaque(false);
        JLabel reasonLabel = new JLabel("Optional Skip Reason:");
        reasonLabel.setFont(UiTheme.FONT_SMALL);
        reasonLabel.setForeground(UiTheme.TEXT_SECONDARY);

        reasonPanel.add(reasonLabel, BorderLayout.NORTH);
        reasonPanel.add(skipReasonField, BorderLayout.CENTER);
        controlsStack.add(reasonPanel);

        add(controlsStack, BorderLayout.CENTER);

        // Bottom: Status / Error Feedback
        feedbackLabel = new JLabel("Ready for counter operations.");
        feedbackLabel.setFont(UiTheme.FONT_SMALL);
        feedbackLabel.setForeground(UiTheme.TEXT_SECONDARY);
        add(feedbackLabel, BorderLayout.SOUTH);
    }

    /**
     * Updates the currently assigned token displayed on the counter's token card.
     *
     * @param tokenNumber called token number (or {@code null} when idle/completed)
     * @param serviceId   service queue identifier
     * @param counterId   counter identifier
     * @param status      token status ({@code CALLED}, {@code SERVED}, {@code SKIPPED}, {@code IDLE})
     */
    public void updateCounterToken(String tokenNumber, String serviceId, String counterId, String status) {
        this.activeCounterToken = (tokenNumber != null && !tokenNumber.isBlank() && !"NONE".equalsIgnoreCase(tokenNumber))
                ? tokenNumber.trim()
                : null;

        String displayToken = this.activeCounterToken != null ? this.activeCounterToken : "NONE";
        currentCounterTokenCard.updateToken(
                displayToken,
                serviceId,
                status,
                "Counter: " + (counterId != null ? counterId : "---")
        );
    }

    public void showFeedback(String message, boolean isError) {
        feedbackLabel.setForeground(isError ? UiTheme.DANGER_RED : UiTheme.SUCCESS_GREEN);
        feedbackLabel.setText(message != null ? message : " ");
    }

    public void setControlsEnabled(boolean enabled) {
        callNextButton.setEnabled(enabled);
        markServedButton.setEnabled(enabled);
        skipTokenButton.setEnabled(enabled);
        skipReasonField.setEnabled(enabled);
    }

    public String getActiveCounterToken() {
        return activeCounterToken;
    }

    public TokenCard getCurrentCounterTokenCard() {
        return currentCounterTokenCard;
    }

    public CustomButton getCallNextButton() {
        return callNextButton;
    }

    public CustomButton getMarkServedButton() {
        return markServedButton;
    }

    public CustomButton getSkipTokenButton() {
        return skipTokenButton;
    }

    public JTextField getSkipReasonField() {
        return skipReasonField;
    }

    public String getFeedbackText() {
        return feedbackLabel.getText();
    }
}
