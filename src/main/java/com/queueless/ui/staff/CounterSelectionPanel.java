package com.queueless.ui.staff;

import com.queueless.ui.components.CustomButton;
import com.queueless.ui.components.UiTheme;

import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;

/**
 * Staff Counter Selection Section allowing staff to choose the active Service queue
 * ({@code REGISTRATION}, {@code CASHIER}, {@code ADVISORY}) and Counter ID
 * ({@code COUNTER-1}, {@code COUNTER-2}, {@code COUNTER-3}, or custom editable ID),
 * and refresh the waiting queue table.
 */
public class CounterSelectionPanel extends JPanel {

    private static final String[] DEFAULT_SERVICES = {"REGISTRATION", "CASHIER", "ADVISORY"};
    private static final String[] DEFAULT_COUNTERS = {"COUNTER-1", "COUNTER-2", "COUNTER-3", "COUNTER-4"};

    private final JComboBox<String> serviceComboBox;
    private final JComboBox<String> counterComboBox;
    private final CustomButton refreshQueueButton;

    public CounterSelectionPanel(Runnable onSelectionOrRefresh) {
        super(new BorderLayout(16, 0));
        setBackground(UiTheme.CARD_WHITE);
        setBorder(UiTheme.createCardBorder(14));

        JPanel leftSelectors = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        leftSelectors.setOpaque(false);

        JLabel serviceLabel = new JLabel("Service Queue:");
        serviceLabel.setFont(UiTheme.FONT_BODY_BOLD);
        serviceLabel.setForeground(UiTheme.TEXT_PRIMARY);

        serviceComboBox = new JComboBox<>(DEFAULT_SERVICES);
        serviceComboBox.setFont(UiTheme.FONT_BODY);
        serviceComboBox.addActionListener(e -> {
            if (onSelectionOrRefresh != null) {
                onSelectionOrRefresh.run();
            }
        });

        JLabel counterLabel = new JLabel("Counter ID:");
        counterLabel.setFont(UiTheme.FONT_BODY_BOLD);
        counterLabel.setForeground(UiTheme.TEXT_PRIMARY);

        counterComboBox = new JComboBox<>(DEFAULT_COUNTERS);
        counterComboBox.setEditable(true);
        counterComboBox.setFont(UiTheme.FONT_BODY);

        leftSelectors.add(serviceLabel);
        leftSelectors.add(serviceComboBox);
        leftSelectors.add(counterLabel);
        leftSelectors.add(counterComboBox);

        add(leftSelectors, BorderLayout.WEST);

        refreshQueueButton = new CustomButton("Refresh Queue", CustomButton.Variant.SECONDARY);
        refreshQueueButton.addActionListener(e -> {
            if (onSelectionOrRefresh != null) {
                onSelectionOrRefresh.run();
            }
        });
        add(refreshQueueButton, BorderLayout.EAST);
    }

    public String getSelectedServiceId() {
        Object item = serviceComboBox.getSelectedItem();
        return item != null ? String.valueOf(item).trim() : "REGISTRATION";
    }

    public void setSelectedServiceId(String serviceId) {
        if (serviceId != null) {
            serviceComboBox.setSelectedItem(serviceId.trim());
        }
    }

    public String getSelectedCounterId() {
        Object item = counterComboBox.getSelectedItem();
        return item != null ? String.valueOf(item).trim() : "COUNTER-1";
    }

    public void setSelectedCounterId(String counterId) {
        if (counterId != null) {
            counterComboBox.setSelectedItem(counterId.trim());
        }
    }

    public void setControlsEnabled(boolean enabled) {
        serviceComboBox.setEnabled(enabled);
        counterComboBox.setEnabled(enabled);
        refreshQueueButton.setEnabled(enabled);
    }

    public JComboBox<String> getServiceComboBox() {
        return serviceComboBox;
    }

    public JComboBox<String> getCounterComboBox() {
        return counterComboBox;
    }

    public CustomButton getRefreshQueueButton() {
        return refreshQueueButton;
    }
}
