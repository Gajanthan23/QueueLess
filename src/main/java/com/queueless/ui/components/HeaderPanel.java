package com.queueless.ui.components;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;

/**
 * Reusable top header bar displaying the QueueLess brand badge, application title,
 * subtitle, and an embedded {@link ConnectionStatusPanel}.
 */
public class HeaderPanel extends JPanel {

    private final JLabel titleLabel;
    private final JLabel subtitleLabel;
    private final ConnectionStatusPanel connectionStatusPanel;

    public HeaderPanel(String title, String subtitle) {
        super(new BorderLayout(16, 0));
        setBackground(UiTheme.PRIMARY_BLUE);
        setBorder(BorderFactory.createEmptyBorder(16, 24, 16, 24));

        // Left: Brand icon + Title & Subtitle
        JPanel leftPanel = new JPanel();
        leftPanel.setOpaque(false);
        leftPanel.setLayout(new BoxLayout(leftPanel, BoxLayout.X_AXIS));

        JLabel badgeLabel = new JLabel(UiTheme.createBadgeIcon(
                Color.WHITE, UiTheme.PRIMARY_BLUE, "Q", 38
        ));
        leftPanel.add(badgeLabel);
        leftPanel.add(Box.createHorizontalStrut(14));

        JPanel textStack = new JPanel();
        textStack.setOpaque(false);
        textStack.setLayout(new BoxLayout(textStack, BoxLayout.Y_AXIS));

        titleLabel = new JLabel(title);
        titleLabel.setFont(UiTheme.FONT_TITLE);
        titleLabel.setForeground(Color.WHITE);

        subtitleLabel = new JLabel(subtitle);
        subtitleLabel.setFont(UiTheme.FONT_SUBTITLE);
        subtitleLabel.setForeground(UiTheme.PRIMARY_BLUE_LIGHT);

        textStack.add(titleLabel);
        textStack.add(Box.createVerticalStrut(2));
        textStack.add(subtitleLabel);

        leftPanel.add(textStack);
        add(leftPanel, BorderLayout.WEST);

        // Right: Connection Status Indicator
        JPanel rightWrapper = new JPanel(new BorderLayout());
        rightWrapper.setOpaque(false);
        connectionStatusPanel = new ConnectionStatusPanel();
        rightWrapper.add(connectionStatusPanel, BorderLayout.NORTH);
        add(rightWrapper, BorderLayout.EAST);
    }

    public ConnectionStatusPanel getConnectionStatusPanel() {
        return connectionStatusPanel;
    }

    public String getTitleText() {
        return titleLabel.getText();
    }

    public String getSubtitleText() {
        return subtitleLabel.getText();
    }
}
