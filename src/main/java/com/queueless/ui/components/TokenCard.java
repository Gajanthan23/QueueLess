package com.queueless.ui.components;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Color;

/**
 * Reusable hero dashboard card displaying a virtual token number, service category,
 * lifecycle status badge ({@code WAITING}, {@code CALLED}, {@code SERVED}, {@code SKIPPED}),
 * and optional counter assignment.
 */
public class TokenCard extends JPanel {

    private final JLabel headerCaptionLabel;
    private final JLabel tokenNumberLabel;
    private final JLabel serviceBadgeLabel;
    private final JLabel statusBadgeLabel;
    private final JLabel detailLabel;

    public TokenCard(String caption) {
        super(new BorderLayout(0, 10));
        setBackground(UiTheme.CARD_WHITE);
        setBorder(UiTheme.createHighlightedCardBorder(20));

        headerCaptionLabel = new JLabel(caption != null ? caption.toUpperCase() : "VIRTUAL TOKEN", SwingConstants.CENTER);
        headerCaptionLabel.setFont(UiTheme.FONT_CARD_LABEL);
        headerCaptionLabel.setForeground(UiTheme.TEXT_SECONDARY);
        add(headerCaptionLabel, BorderLayout.NORTH);

        tokenNumberLabel = new JLabel("---", SwingConstants.CENTER);
        tokenNumberLabel.setFont(UiTheme.FONT_TOKEN_HERO);
        tokenNumberLabel.setForeground(UiTheme.PRIMARY_BLUE);
        add(tokenNumberLabel, BorderLayout.CENTER);

        JPanel footerStack = new JPanel();
        footerStack.setOpaque(false);
        footerStack.setLayout(new BoxLayout(footerStack, BoxLayout.Y_AXIS));

        serviceBadgeLabel = new JLabel("Service: ---", SwingConstants.CENTER);
        serviceBadgeLabel.setAlignmentX(CENTER_ALIGNMENT);
        serviceBadgeLabel.setFont(UiTheme.FONT_BODY_BOLD);
        serviceBadgeLabel.setForeground(UiTheme.TEXT_PRIMARY);

        statusBadgeLabel = new JLabel("IDLE", SwingConstants.CENTER);
        statusBadgeLabel.setAlignmentX(CENTER_ALIGNMENT);
        statusBadgeLabel.setFont(UiTheme.FONT_CARD_LABEL);
        statusBadgeLabel.setOpaque(true);
        statusBadgeLabel.setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));

        detailLabel = new JLabel(" ", SwingConstants.CENTER);
        detailLabel.setAlignmentX(CENTER_ALIGNMENT);
        detailLabel.setFont(UiTheme.FONT_SMALL);
        detailLabel.setForeground(UiTheme.TEXT_SECONDARY);

        footerStack.add(serviceBadgeLabel);
        footerStack.add(Box.createVerticalStrut(6));
        footerStack.add(statusBadgeLabel);
        footerStack.add(Box.createVerticalStrut(6));
        footerStack.add(detailLabel);

        add(footerStack, BorderLayout.SOUTH);
        applyStatusBadgeStyle("IDLE");
    }

    /**
     * Updates the token card display fields.
     *
     * @param tokenNumber token identifier (e.g., {@code "A001"} or {@code "NONE"})
     * @param serviceId   service queue name (e.g., {@code "REGISTRATION"})
     * @param status      token status string (e.g., {@code "WAITING"}, {@code "CALLED"}, {@code "SERVED"}, {@code "SKIPPED"})
     * @param detail      optional counter or customer detail string
     */
    public void updateToken(String tokenNumber, String serviceId, String status, String detail) {
        tokenNumberLabel.setText(tokenNumber != null && !tokenNumber.isBlank() ? tokenNumber.trim() : "---");
        serviceBadgeLabel.setText(serviceId != null && !serviceId.isBlank() ? "Service: " + serviceId.trim() : "Service: ---");
        String resolvedStatus = (status != null && !status.isBlank()) ? status.trim().toUpperCase() : "IDLE";
        statusBadgeLabel.setText(resolvedStatus);
        applyStatusBadgeStyle(resolvedStatus);
        detailLabel.setText(detail != null && !detail.isBlank() ? detail.trim() : " ");
        revalidate();
        repaint();
    }

    private void applyStatusBadgeStyle(String status) {
        switch (status) {
            case "CALLED", "SERVED", "ACTIVE" -> {
                statusBadgeLabel.setBackground(UiTheme.SUCCESS_BG);
                statusBadgeLabel.setForeground(UiTheme.SUCCESS_GREEN);
            }
            case "WAITING" -> {
                statusBadgeLabel.setBackground(UiTheme.PRIMARY_BLUE_LIGHT);
                statusBadgeLabel.setForeground(UiTheme.PRIMARY_BLUE_DARK);
            }
            case "SKIPPED" -> {
                statusBadgeLabel.setBackground(UiTheme.DANGER_BG);
                statusBadgeLabel.setForeground(UiTheme.DANGER_RED);
            }
            default -> {
                statusBadgeLabel.setBackground(UiTheme.BACKGROUND_MAIN);
                statusBadgeLabel.setForeground(UiTheme.TEXT_SECONDARY);
            }
        }
    }

    public String getTokenNumberText() {
        return tokenNumberLabel.getText();
    }

    public String getServiceBadgeText() {
        return serviceBadgeLabel.getText();
    }

    public String getStatusBadgeText() {
        return statusBadgeLabel.getText();
    }

    public String getDetailText() {
        return detailLabel.getText();
    }
}
