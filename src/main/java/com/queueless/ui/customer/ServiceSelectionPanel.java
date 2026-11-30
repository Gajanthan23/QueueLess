package com.queueless.ui.customer;

import com.queueless.ui.components.CustomButton;
import com.queueless.ui.components.UiTheme;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Screen 2 of the Customer Application: Service Selection Screen.
 * <p>
 * Displays the available QueueLess service categories ({@code REGISTRATION},
 * {@code CASHIER}, {@code ADVISORY}) as selectable dashboard cards.
 * </p>
 */
public class ServiceSelectionPanel extends JPanel {

    private final Map<String, JRadioButton> serviceButtons = new LinkedHashMap<>();
    private final CustomButton nextButton;
    private final CustomButton backButton;
    private final JLabel feedbackLabel;
    private String selectedServiceId = "REGISTRATION";

    public ServiceSelectionPanel(
            Runnable onBack,
            Consumer<String> onServiceSelected
    ) {
        super(new BorderLayout(0, 18));
        setBackground(UiTheme.BACKGROUND_MAIN);
        setBorder(BorderFactory.createEmptyBorder(24, 32, 24, 32));

        // Header
        JPanel headerPanel = new JPanel();
        headerPanel.setOpaque(false);
        headerPanel.setLayout(new BoxLayout(headerPanel, BoxLayout.Y_AXIS));

        JLabel title = new JLabel("Select a Service Category");
        title.setFont(UiTheme.FONT_TITLE);
        title.setForeground(UiTheme.PRIMARY_BLUE_DARK);

        JLabel subtitle = new JLabel("Choose the service department you would like to join.");
        subtitle.setFont(UiTheme.FONT_BODY);
        subtitle.setForeground(UiTheme.TEXT_SECONDARY);

        headerPanel.add(title);
        headerPanel.add(Box.createVerticalStrut(4));
        headerPanel.add(subtitle);
        add(headerPanel, BorderLayout.NORTH);

        // Service Cards Grid
        JPanel gridPanel = new JPanel(new GridLayout(1, 3, 18, 18));
        gridPanel.setOpaque(false);
        ButtonGroup group = new ButtonGroup();

        gridPanel.add(createServiceCard(
                group,
                "REGISTRATION",
                "Student & General Registration",
                "Token Prefix: A • Document verification & enrollment",
                true
        ));
        gridPanel.add(createServiceCard(
                group,
                "CASHIER",
                "Cashier & Fee Payments",
                "Token Prefix: B • Tuition, receipts & billing inquiries",
                false
        ));
        gridPanel.add(createServiceCard(
                group,
                "ADVISORY",
                "Academic & Service Advisory",
                "Token Prefix: C • Consultations & support services",
                false
        ));

        add(gridPanel, BorderLayout.CENTER);

        // Footer with Feedback + Navigation Buttons
        JPanel footerPanel = new JPanel(new BorderLayout());
        footerPanel.setOpaque(false);

        feedbackLabel = new JLabel("Selected Service: REGISTRATION");
        feedbackLabel.setFont(UiTheme.FONT_BODY_BOLD);
        feedbackLabel.setForeground(UiTheme.PRIMARY_BLUE_DARK);
        footerPanel.add(feedbackLabel, BorderLayout.WEST);

        JPanel buttonFlow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        buttonFlow.setOpaque(false);

        backButton = new CustomButton("Back to Connection", CustomButton.Variant.SECONDARY);
        backButton.addActionListener(e -> {
            if (onBack != null) {
                onBack.run();
            }
        });

        nextButton = new CustomButton("Continue to Customer Details", CustomButton.Variant.PRIMARY);
        nextButton.addActionListener(e -> {
            if (onServiceSelected != null) {
                onServiceSelected.accept(selectedServiceId);
            }
        });

        buttonFlow.add(backButton);
        buttonFlow.add(nextButton);
        footerPanel.add(buttonFlow, BorderLayout.EAST);

        add(footerPanel, BorderLayout.SOUTH);
    }

    private JPanel createServiceCard(
            ButtonGroup group,
            String serviceId,
            String displayName,
            String description,
            boolean defaultSelected
    ) {
        JPanel card = new JPanel(new BorderLayout(0, 12));
        card.setBackground(UiTheme.CARD_WHITE);
        card.setBorder(defaultSelected ? UiTheme.createHighlightedCardBorder(20) : UiTheme.createCardBorder(20));

        JRadioButton radio = new JRadioButton(serviceId);
        radio.setFont(UiTheme.FONT_SECTION_HEADER);
        radio.setForeground(UiTheme.PRIMARY_BLUE_DARK);
        radio.setOpaque(false);
        radio.setSelected(defaultSelected);
        radio.addActionListener(e -> selectService(serviceId));

        group.add(radio);
        serviceButtons.put(serviceId, radio);

        JPanel bodyStack = new JPanel();
        bodyStack.setOpaque(false);
        bodyStack.setLayout(new BoxLayout(bodyStack, BoxLayout.Y_AXIS));

        JLabel nameLabel = new JLabel(displayName);
        nameLabel.setFont(UiTheme.FONT_BODY_BOLD);
        nameLabel.setForeground(UiTheme.TEXT_PRIMARY);

        JLabel descLabel = new JLabel("<html><body style='width:180px'>" + description + "</body></html>");
        descLabel.setFont(UiTheme.FONT_SMALL);
        descLabel.setForeground(UiTheme.TEXT_SECONDARY);

        bodyStack.add(nameLabel);
        bodyStack.add(Box.createVerticalStrut(8));
        bodyStack.add(descLabel);

        card.add(radio, BorderLayout.NORTH);
        card.add(bodyStack, BorderLayout.CENTER);
        return card;
    }

    public void selectService(String serviceId) {
        if (serviceId == null || !serviceButtons.containsKey(serviceId)) {
            return;
        }
        this.selectedServiceId = serviceId;
        JRadioButton btn = serviceButtons.get(serviceId);
        if (btn != null) {
            btn.setSelected(true);
        }
        feedbackLabel.setText("Selected Service: " + serviceId);
    }

    public String getSelectedServiceId() {
        return selectedServiceId;
    }

    public CustomButton getNextButton() {
        return nextButton;
    }

    public CustomButton getBackButton() {
        return backButton;
    }
}
