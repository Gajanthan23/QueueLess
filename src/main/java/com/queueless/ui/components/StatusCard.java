package com.queueless.ui.components;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;

/**
 * Reusable dashboard metric card displaying a metric title, primary value,
 * and descriptive subtitle in the QueueLess blue-and-white theme.
 */
public class StatusCard extends JPanel {

    private final JLabel titleLabel;
    private final JLabel valueLabel;
    private final JLabel subtitleLabel;

    public StatusCard(String title, String initialValue, String subtitle) {
        super(new BorderLayout(0, 8));
        setBackground(UiTheme.CARD_WHITE);
        setBorder(UiTheme.createCardBorder(16));

        titleLabel = new JLabel(title != null ? title.toUpperCase() : "");
        titleLabel.setFont(UiTheme.FONT_CARD_LABEL);
        titleLabel.setForeground(UiTheme.TEXT_SECONDARY);

        valueLabel = new JLabel(initialValue != null ? initialValue : "---");
        valueLabel.setFont(UiTheme.FONT_CARD_VALUE);
        valueLabel.setForeground(UiTheme.PRIMARY_BLUE_DARK);

        subtitleLabel = new JLabel(subtitle != null ? subtitle : " ");
        subtitleLabel.setFont(UiTheme.FONT_SMALL);
        subtitleLabel.setForeground(UiTheme.TEXT_SECONDARY);

        JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.add(titleLabel);
        stack.add(Box.createVerticalStrut(6));
        stack.add(valueLabel);
        stack.add(Box.createVerticalStrut(4));
        stack.add(subtitleLabel);

        add(stack, BorderLayout.CENTER);
    }

    public void setValue(String value) {
        valueLabel.setText(value != null ? value : "---");
        revalidate();
        repaint();
    }

    public void setSubtitle(String subtitle) {
        subtitleLabel.setText(subtitle != null ? subtitle : " ");
        revalidate();
        repaint();
    }

    public String getTitleText() {
        return titleLabel.getText();
    }

    public String getValueText() {
        return valueLabel.getText();
    }

    public String getSubtitleText() {
        return subtitleLabel.getText();
    }
}
