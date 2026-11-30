package com.queueless.ui.customer;

import com.queueless.client.TcpClient;
import com.queueless.ui.components.CustomButton;
import com.queueless.ui.components.UiTheme;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.function.BiConsumer;

/**
 * Screen 1 of the Customer Application: Welcome and Server Connection Screen.
 * <p>
 * Allows the customer to automatically discover the QueueLess central server on the LAN
 * using {@code DiscoveryClient} or connect manually using a configurable host and TCP port.
 * </p>
 */
public class WelcomeConnectionPanel extends JPanel {

    private final JTextField hostField;
    private final JTextField portField;
    private final CustomButton discoverButton;
    private final CustomButton manualConnectButton;
    private final JLabel feedbackLabel;

    public WelcomeConnectionPanel(
            Runnable onAutoDiscover,
            BiConsumer<String, Integer> onManualConnect
    ) {
        super(new GridBagLayout());
        setBackground(UiTheme.BACKGROUND_MAIN);
        setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));

        JPanel card = new JPanel(new BorderLayout(0, 18));
        card.setBackground(UiTheme.CARD_WHITE);
        card.setBorder(UiTheme.createCardBorder(28));

        // Welcome Header
        JPanel titleStack = new JPanel();
        titleStack.setOpaque(false);
        titleStack.setLayout(new BoxLayout(titleStack, BoxLayout.Y_AXIS));

        JLabel welcomeTitle = new JLabel("Welcome to QueueLess Virtual Queue");
        welcomeTitle.setFont(UiTheme.FONT_TITLE);
        welcomeTitle.setForeground(UiTheme.PRIMARY_BLUE_DARK);

        JLabel welcomeSubtitle = new JLabel("Connect to the central queue server automatically via UDP Broadcast or enter server details below.");
        welcomeSubtitle.setFont(UiTheme.FONT_BODY);
        welcomeSubtitle.setForeground(UiTheme.TEXT_SECONDARY);

        titleStack.add(welcomeTitle);
        titleStack.add(Box.createVerticalStrut(6));
        titleStack.add(welcomeSubtitle);
        card.add(titleStack, BorderLayout.NORTH);

        // Form Fields
        JPanel formPanel = new JPanel(new GridBagLayout());
        formPanel.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(8, 8, 8, 8);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Auto-discovery action row
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.gridwidth = 2;
        discoverButton = new CustomButton("Auto-Discover Server on LAN (UDP Broadcast)", CustomButton.Variant.PRIMARY);
        discoverButton.addActionListener(e -> {
            if (onAutoDiscover != null) {
                onAutoDiscover.run();
            }
        });
        formPanel.add(discoverButton, gbc);

        // Manual Host
        gbc.gridwidth = 1;
        gbc.gridy = 1;
        gbc.gridx = 0;
        gbc.weightx = 0.0;
        JLabel hostLabel = new JLabel("Server Host / IP:");
        hostLabel.setFont(UiTheme.FONT_BODY_BOLD);
        hostLabel.setForeground(UiTheme.TEXT_PRIMARY);
        formPanel.add(hostLabel, gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        hostField = new JTextField(TcpClient.DEFAULT_HOST, 18);
        hostField.setFont(UiTheme.FONT_BODY);
        formPanel.add(hostField, gbc);

        // Manual TCP Port
        gbc.gridy = 2;
        gbc.gridx = 0;
        gbc.weightx = 0.0;
        JLabel portLabel = new JLabel("Server TCP Port:");
        portLabel.setFont(UiTheme.FONT_BODY_BOLD);
        portLabel.setForeground(UiTheme.TEXT_PRIMARY);
        formPanel.add(portLabel, gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        portField = new JTextField(String.valueOf(TcpClient.DEFAULT_PORT), 10);
        portField.setFont(UiTheme.FONT_BODY);
        formPanel.add(portField, gbc);

        // Manual Connect Button
        gbc.gridy = 3;
        gbc.gridx = 0;
        gbc.gridwidth = 2;
        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttonRow.setOpaque(false);
        manualConnectButton = new CustomButton("Connect to Server", CustomButton.Variant.SECONDARY);
        manualConnectButton.addActionListener(e -> handleManualConnect(onManualConnect));
        buttonRow.add(manualConnectButton);
        formPanel.add(buttonRow, gbc);

        card.add(formPanel, BorderLayout.CENTER);

        // Feedback Banner
        feedbackLabel = new JLabel(" ");
        feedbackLabel.setFont(UiTheme.FONT_SMALL);
        feedbackLabel.setForeground(UiTheme.TEXT_SECONDARY);
        card.add(feedbackLabel, BorderLayout.SOUTH);

        add(card);
    }

    private void handleManualConnect(BiConsumer<String, Integer> onManualConnect) {
        String host = hostField.getText() != null ? hostField.getText().trim() : "";
        String portStr = portField.getText() != null ? portField.getText().trim() : "";

        if (host.isEmpty()) {
            showError("Server host cannot be empty.");
            return;
        }
        int port;
        try {
            port = Integer.parseInt(portStr);
            if (port < 1 || port > 65535) {
                showError("TCP port must be between 1 and 65535.");
                return;
            }
        } catch (NumberFormatException ex) {
            showError("TCP port must be a valid integer.");
            return;
        }

        clearFeedback();
        if (onManualConnect != null) {
            onManualConnect.accept(host, port);
        }
    }

    public void setHostAndPort(String host, int port) {
        hostField.setText(host != null ? host : "");
        portField.setText(String.valueOf(port));
    }

    public void showError(String message) {
        feedbackLabel.setForeground(UiTheme.DANGER_RED);
        feedbackLabel.setText(message != null ? message : "Connection failed");
    }

    public void showInfo(String message) {
        feedbackLabel.setForeground(UiTheme.PRIMARY_BLUE_DARK);
        feedbackLabel.setText(message != null ? message : " ");
    }

    public void clearFeedback() {
        feedbackLabel.setForeground(UiTheme.TEXT_SECONDARY);
        feedbackLabel.setText(" ");
    }

    public void setControlsEnabled(boolean enabled) {
        discoverButton.setEnabled(enabled);
        manualConnectButton.setEnabled(enabled);
        hostField.setEnabled(enabled);
        portField.setEnabled(enabled);
    }

    public JTextField getHostField() {
        return hostField;
    }

    public JTextField getPortField() {
        return portField;
    }

    public CustomButton getDiscoverButton() {
        return discoverButton;
    }

    public CustomButton getManualConnectButton() {
        return manualConnectButton;
    }

    public String getFeedbackText() {
        return feedbackLabel.getText();
    }
}
