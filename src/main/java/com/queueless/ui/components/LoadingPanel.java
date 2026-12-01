package com.queueless.ui.components;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import java.awt.BorderLayout;

/**
 * Reusable non-blocking loading and status feedback bar displayed while background
 * {@link javax.swing.SwingWorker} tasks execute network or discovery operations.
 */
public class LoadingPanel extends JPanel {

    private final JProgressBar progressBar;
    private final JLabel messageLabel;
    private boolean loading = false;

    public LoadingPanel() {
        super(new BorderLayout(12, 0));
        setBackground(UiTheme.PRIMARY_BLUE_LIGHT);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UiTheme.BORDER_LIGHT),
                BorderFactory.createEmptyBorder(8, 20, 8, 20)
        ));

        messageLabel = new JLabel("Ready");
        messageLabel.setFont(UiTheme.FONT_SMALL);
        messageLabel.setForeground(UiTheme.PRIMARY_BLUE_DARK);

        progressBar = new JProgressBar();
        progressBar.setIndeterminate(false);
        progressBar.setVisible(false);

        add(messageLabel, BorderLayout.WEST);
        add(progressBar, BorderLayout.EAST);
    }

    /**
     * Activates the indeterminate progress indicator and displays a status message.
     *
     * @param message message describing the background task
     */
    public void startLoading(String message) {
        this.loading = true;
        setBackground(UiTheme.PRIMARY_BLUE_LIGHT);
        messageLabel.setForeground(UiTheme.PRIMARY_BLUE_DARK);
        messageLabel.setText(message != null ? message : "Working...");
        progressBar.setVisible(true);
        progressBar.setIndeterminate(true);
        revalidate();
        repaint();
    }

    /**
     * Stops the progress indicator and displays a normal/success completion message.
     *
     * @param message status message to display
     */
    public void stopLoading(String message) {
        this.loading = false;
        setBackground(UiTheme.CARD_WHITE);
        messageLabel.setForeground(UiTheme.TEXT_SECONDARY);
        messageLabel.setText(message != null ? message : "Ready");
        progressBar.setIndeterminate(false);
        progressBar.setVisible(false);
        revalidate();
        repaint();
    }

    /**
     * Stops the progress indicator and highlights an error message in red.
     *
     * @param errorMessage error description
     */
    public void showError(String errorMessage) {
        this.loading = false;
        setBackground(UiTheme.DANGER_BG);
        messageLabel.setForeground(UiTheme.DANGER_RED);
        messageLabel.setText(errorMessage != null ? errorMessage : "An error occurred");
        progressBar.setIndeterminate(false);
        progressBar.setVisible(false);
        revalidate();
        repaint();
    }

    public boolean isLoading() {
        return loading;
    }

    public String getMessageText() {
        return messageLabel.getText();
    }
}
