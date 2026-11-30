package com.queueless.ui.customer;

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
import java.util.function.Consumer;

/**
 * Screen 3 of the Customer Application: Customer Details Screen.
 * <p>
 * Collects and validates the customer's full name before proceeding to the
 * queue confirmation and submission screen.
 * </p>
 */
public class CustomerDetailsPanel extends JPanel {

    private final JLabel selectedServiceLabel;
    private final JTextField customerNameField;
    private final JLabel validationLabel;
    private final CustomButton backButton;
    private final CustomButton nextButton;

    public CustomerDetailsPanel(
            Runnable onBack,
            Consumer<String> onDetailsConfirmed
    ) {
        super(new GridBagLayout());
        setBackground(UiTheme.BACKGROUND_MAIN);
        setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));

        JPanel card = new JPanel(new BorderLayout(0, 18));
        card.setBackground(UiTheme.CARD_WHITE);
        card.setBorder(UiTheme.createCardBorder(28));

        // Title & Selected Service Summary
        JPanel headerStack = new JPanel();
        headerStack.setOpaque(false);
        headerStack.setLayout(new BoxLayout(headerStack, BoxLayout.Y_AXIS));

        JLabel title = new JLabel("Enter Your Details");
        title.setFont(UiTheme.FONT_TITLE);
        title.setForeground(UiTheme.PRIMARY_BLUE_DARK);

        selectedServiceLabel = new JLabel("Selected Service: REGISTRATION");
        selectedServiceLabel.setFont(UiTheme.FONT_BODY_BOLD);
        selectedServiceLabel.setForeground(UiTheme.PRIMARY_BLUE);

        headerStack.add(title);
        headerStack.add(Box.createVerticalStrut(6));
        headerStack.add(selectedServiceLabel);
        card.add(headerStack, BorderLayout.NORTH);

        // Input Form
        JPanel formPanel = new JPanel(new GridBagLayout());
        formPanel.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(8, 8, 8, 8);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0;
        gbc.gridy = 0;
        JLabel nameLabel = new JLabel("Customer Full Name:");
        nameLabel.setFont(UiTheme.FONT_BODY_BOLD);
        nameLabel.setForeground(UiTheme.TEXT_PRIMARY);
        formPanel.add(nameLabel, gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        customerNameField = new JTextField(22);
        customerNameField.setFont(UiTheme.FONT_BODY);
        formPanel.add(customerNameField, gbc);

        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.gridwidth = 2;
        validationLabel = new JLabel(" ");
        validationLabel.setFont(UiTheme.FONT_SMALL);
        validationLabel.setForeground(UiTheme.DANGER_RED);
        formPanel.add(validationLabel, gbc);

        card.add(formPanel, BorderLayout.CENTER);

        // Buttons
        JPanel buttonFlow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        buttonFlow.setOpaque(false);

        backButton = new CustomButton("Back to Services", CustomButton.Variant.SECONDARY);
        backButton.addActionListener(e -> {
            clearValidationError();
            if (onBack != null) {
                onBack.run();
            }
        });

        nextButton = new CustomButton("Review & Join Queue", CustomButton.Variant.PRIMARY);
        nextButton.addActionListener(e -> handleNext(onDetailsConfirmed));

        buttonFlow.add(backButton);
        buttonFlow.add(nextButton);
        card.add(buttonFlow, BorderLayout.SOUTH);

        add(card);
    }

    private void handleNext(Consumer<String> onDetailsConfirmed) {
        String name = getCustomerNameInput();
        if (name.isEmpty()) {
            showValidationError("Please enter your full name before continuing.");
            return;
        }
        if (name.length() < 2) {
            showValidationError("Customer name must be at least 2 characters.");
            return;
        }
        clearValidationError();
        if (onDetailsConfirmed != null) {
            onDetailsConfirmed.accept(name);
        }
    }

    public void setSelectedService(String serviceId) {
        selectedServiceLabel.setText("Selected Service: " + (serviceId != null ? serviceId : "---"));
    }

    public String getCustomerNameInput() {
        return customerNameField.getText() != null ? customerNameField.getText().trim() : "";
    }

    public void setCustomerNameInput(String name) {
        customerNameField.setText(name != null ? name : "");
    }

    public void showValidationError(String error) {
        validationLabel.setForeground(UiTheme.DANGER_RED);
        validationLabel.setText(error != null ? error : "Invalid input");
    }

    public void clearValidationError() {
        validationLabel.setText(" ");
    }

    public String getValidationErrorText() {
        return validationLabel.getText();
    }

    public JTextField getCustomerNameField() {
        return customerNameField;
    }

    public CustomButton getNextButton() {
        return nextButton;
    }

    public CustomButton getBackButton() {
        return backButton;
    }
}
