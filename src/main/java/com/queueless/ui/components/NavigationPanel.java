package com.queueless.ui.components;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * Reusable step breadcrumb and navigation bar showing the user's current screen
 * progression and an optional Disconnect / Home action button.
 */
public class NavigationPanel extends JPanel {

    private final List<String> steps;
    private final List<JLabel> stepLabels = new ArrayList<>();
    private final CustomButton actionButton;
    private int activeIndex = 0;

    public NavigationPanel(List<String> steps, String actionButtonText, Runnable onAction) {
        super(new BorderLayout(12, 0));
        this.steps = List.copyOf(steps);
        setBackground(UiTheme.CARD_WHITE);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.BORDER_LIGHT),
                BorderFactory.createEmptyBorder(8, 20, 8, 20)
        ));

        JPanel breadcrumbFlow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        breadcrumbFlow.setOpaque(false);

        for (int i = 0; i < this.steps.size(); i++) {
            JLabel stepLabel = new JLabel((i + 1) + ". " + this.steps.get(i));
            stepLabel.setFont(UiTheme.FONT_SMALL);
            stepLabel.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
            stepLabel.setOpaque(true);
            stepLabels.add(stepLabel);
            breadcrumbFlow.add(stepLabel);

            if (i < this.steps.size() - 1) {
                JLabel arrow = new JLabel("›");
                arrow.setFont(UiTheme.FONT_BODY_BOLD);
                arrow.setForeground(UiTheme.TEXT_SECONDARY);
                breadcrumbFlow.add(arrow);
            }
        }

        add(breadcrumbFlow, BorderLayout.WEST);

        actionButton = new CustomButton(
                actionButtonText != null ? actionButtonText : "Home",
                CustomButton.Variant.SECONDARY
        );
        if (onAction != null) {
            actionButton.addActionListener(e -> onAction.run());
        }
        actionButton.setVisible(actionButtonText != null);
        add(actionButton, BorderLayout.EAST);

        setActiveStep(0);
    }

    /**
     * Highlights the active step index in the navigation breadcrumb bar.
     *
     * @param index zero-based step index
     */
    public void setActiveStep(int index) {
        if (index < 0 || index >= stepLabels.size()) {
            return;
        }
        this.activeIndex = index;
        for (int i = 0; i < stepLabels.size(); i++) {
            JLabel lbl = stepLabels.get(i);
            if (i == index) {
                lbl.setBackground(UiTheme.PRIMARY_BLUE);
                lbl.setForeground(UiTheme.TEXT_ON_PRIMARY);
                lbl.setFont(UiTheme.FONT_CARD_LABEL);
            } else if (i < index) {
                lbl.setBackground(UiTheme.PRIMARY_BLUE_LIGHT);
                lbl.setForeground(UiTheme.PRIMARY_BLUE_DARK);
                lbl.setFont(UiTheme.FONT_SMALL);
            } else {
                lbl.setBackground(UiTheme.BACKGROUND_MAIN);
                lbl.setForeground(UiTheme.TEXT_SECONDARY);
                lbl.setFont(UiTheme.FONT_SMALL);
            }
        }
        revalidate();
        repaint();
    }

    public int getActiveStep() {
        return activeIndex;
    }

    public CustomButton getActionButton() {
        return actionButton;
    }
}
