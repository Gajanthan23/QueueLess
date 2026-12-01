package com.queueless.ui.staff;

import com.queueless.ui.components.StatusCard;
import com.queueless.ui.components.UiTheme;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.Collections;
import java.util.List;

/**
 * Staff Waiting Queue Table component displaying all waiting tokens in FIFO order
 * for the selected service, along with summary metrics for waiting count and active service token.
 */
public class WaitingQueueTablePanel extends JPanel {

    private static final String[] COLUMN_NAMES = {"FIFO Position", "Token Number", "Service Queue", "Status"};

    private final DefaultTableModel tableModel;
    private final JTable waitingTable;
    private final StatusCard waitingCountCard;
    private final StatusCard activeServiceTokenCard;
    private final JLabel tableTitleLabel;

    public WaitingQueueTablePanel() {
        super(new BorderLayout(0, 12));
        setBackground(UiTheme.CARD_WHITE);
        setBorder(UiTheme.createCardBorder(16));

        // Top summary cards
        JPanel metricsRow = new JPanel(new GridLayout(1, 2, 12, 0));
        metricsRow.setOpaque(false);

        waitingCountCard = new StatusCard("Waiting Customers", "0", "Tokens in FIFO queue");
        activeServiceTokenCard = new StatusCard("Latest Active Call", "NONE", "Service-wide active token");

        metricsRow.add(waitingCountCard);
        metricsRow.add(activeServiceTokenCard);
        add(metricsRow, BorderLayout.NORTH);

        // Center Table
        JPanel tableContainer = new JPanel(new BorderLayout(0, 8));
        tableContainer.setOpaque(false);

        tableTitleLabel = new JLabel("Waiting Queue (FIFO Order)");
        tableTitleLabel.setFont(UiTheme.FONT_SECTION_HEADER);
        tableTitleLabel.setForeground(UiTheme.PRIMARY_BLUE_DARK);
        tableContainer.add(tableTitleLabel, BorderLayout.NORTH);

        tableModel = new DefaultTableModel(COLUMN_NAMES, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        waitingTable = new JTable(tableModel);
        waitingTable.setFont(UiTheme.FONT_BODY);
        waitingTable.getTableHeader().setFont(UiTheme.FONT_CARD_LABEL);
        waitingTable.getTableHeader().setBackground(UiTheme.PRIMARY_BLUE_LIGHT);
        waitingTable.getTableHeader().setForeground(UiTheme.PRIMARY_BLUE_DARK);
        waitingTable.setFillsViewportHeight(true);

        JScrollPane scrollPane = new JScrollPane(waitingTable);
        tableContainer.add(scrollPane, BorderLayout.CENTER);

        add(tableContainer, BorderLayout.CENTER);
    }

    /**
     * Populates the table and metric cards with the latest waiting queue snapshot from the server.
     *
     * @param serviceId          service queue identifier
     * @param waitingTokens      ordered list of waiting token numbers
     * @param currentActiveToken currently active called token for the service (or null)
     */
    public void updateWaitingQueue(String serviceId, List<String> waitingTokens, String currentActiveToken) {
        List<String> tokens = waitingTokens != null ? waitingTokens : Collections.emptyList();
        String service = serviceId != null ? serviceId : "---";

        tableTitleLabel.setText("Waiting Queue for " + service + " (" + tokens.size() + ")");
        waitingCountCard.setValue(String.valueOf(tokens.size()));
        activeServiceTokenCard.setValue(
                currentActiveToken != null && !currentActiveToken.isBlank() ? currentActiveToken : "NONE"
        );

        tableModel.setRowCount(0);
        for (int i = 0; i < tokens.size(); i++) {
            tableModel.addRow(new Object[]{
                    "#" + (i + 1),
                    tokens.get(i),
                    service,
                    "WAITING"
            });
        }
        revalidate();
        repaint();
    }

    public JTable getWaitingTable() {
        return waitingTable;
    }

    public DefaultTableModel getTableModel() {
        return tableModel;
    }

    public StatusCard getWaitingCountCard() {
        return waitingCountCard;
    }

    public StatusCard getActiveServiceTokenCard() {
        return activeServiceTokenCard;
    }
}
