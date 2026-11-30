package com.queueless.ui.components;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.FlowLayout;

/**
 * Reusable pill-shaped connection status indicator showing current server connectivity
 * state (Connected, Discovering, Disconnected, Error) and endpoint details.
 */
public class ConnectionStatusPanel extends JPanel {

    public enum ConnectionState {
        DISCONNECTED("Disconnected", UiTheme.TEXT_SECONDARY, UiTheme.BACKGROUND_MAIN),
        DISCOVERING("Discovering Server...", UiTheme.WARNING_AMBER, UiTheme.WARNING_BG),
        CONNECTED("Connected", UiTheme.SUCCESS_GREEN, UiTheme.SUCCESS_BG),
        ERROR("Connection Error", UiTheme.DANGER_RED, UiTheme.DANGER_BG);

        private final String defaultText;
        private final Color dotColor;
        private final Color bgColor;

        ConnectionState(String defaultText, Color dotColor, Color bgColor) {
            this.defaultText = defaultText;
            this.dotColor = dotColor;
            this.bgColor = bgColor;
        }
    }

    private final JLabel statusLabel;
    private ConnectionState currentState = ConnectionState.DISCONNECTED;
    private String endpointText = "";

    public ConnectionStatusPanel() {
        super(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        setOpaque(true);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(UiTheme.BORDER_LIGHT, 1, true),
                BorderFactory.createEmptyBorder(2, 10, 2, 10)
        ));

        statusLabel = new JLabel();
        statusLabel.setFont(UiTheme.FONT_SMALL);
        add(statusLabel);

        updateStatus(ConnectionState.DISCONNECTED, null);
    }

    /**
     * Updates the displayed connection state and optional server endpoint or detail message.
     *
     * @param state  new connection state
     * @param detail optional endpoint (e.g. {@code "127.0.0.1:9090"}) or error reason
     */
    public void updateStatus(ConnectionState state, String detail) {
        this.currentState = state != null ? state : ConnectionState.DISCONNECTED;
        this.endpointText = detail != null ? detail.trim() : "";

        setBackground(this.currentState.bgColor);
        statusLabel.setForeground(this.currentState.dotColor);
        statusLabel.setIcon(UiTheme.createStatusDotIcon(this.currentState.dotColor, 10));

        if (this.endpointText.isEmpty()) {
            statusLabel.setText(this.currentState.defaultText);
        } else {
            statusLabel.setText(this.currentState.defaultText + " (" + this.endpointText + ")");
        }
        revalidate();
        repaint();
    }

    public ConnectionState getCurrentState() {
        return currentState;
    }

    public String getStatusText() {
        return statusLabel.getText();
    }

    public String getEndpointText() {
        return endpointText;
    }
}
