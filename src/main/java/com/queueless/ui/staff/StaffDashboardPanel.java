package com.queueless.ui.staff;

import com.queueless.ui.components.UiTheme;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.util.function.Consumer;

/**
 * Screen 2 of the Staff Application: Staff Dashboard.
 * <p>
 * Composes the {@link CounterSelectionPanel}, {@link WaitingQueueTablePanel},
 * and {@link TokenOperationControlsPanel} into a responsive counter management layout.
 * </p>
 */
public class StaffDashboardPanel extends JPanel {

    private final CounterSelectionPanel counterSelectionPanel;
    private final WaitingQueueTablePanel waitingQueueTablePanel;
    private final TokenOperationControlsPanel operationControlsPanel;

    public StaffDashboardPanel(
            Runnable onRefreshQueue,
            Runnable onCallNextToken,
            Runnable onMarkTokenServed,
            Consumer<String> onSkipToken
    ) {
        super(new BorderLayout(16, 16));
        setBackground(UiTheme.BACKGROUND_MAIN);
        setBorder(BorderFactory.createEmptyBorder(18, 24, 18, 24));

        counterSelectionPanel = new CounterSelectionPanel(onRefreshQueue);
        waitingQueueTablePanel = new WaitingQueueTablePanel();
        operationControlsPanel = new TokenOperationControlsPanel(
                onCallNextToken,
                onMarkTokenServed,
                onSkipToken
        );

        add(counterSelectionPanel, BorderLayout.NORTH);
        add(waitingQueueTablePanel, BorderLayout.CENTER);
        add(operationControlsPanel, BorderLayout.EAST);
    }

    public void setControlsEnabled(boolean enabled) {
        counterSelectionPanel.setControlsEnabled(enabled);
        operationControlsPanel.setControlsEnabled(enabled);
    }

    public CounterSelectionPanel getCounterSelectionPanel() {
        return counterSelectionPanel;
    }

    public WaitingQueueTablePanel getWaitingQueueTablePanel() {
        return waitingQueueTablePanel;
    }

    public TokenOperationControlsPanel getOperationControlsPanel() {
        return operationControlsPanel;
    }
}
