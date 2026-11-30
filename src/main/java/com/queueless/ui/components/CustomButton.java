package com.queueless.ui.components;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;

/**
 * Reusable modern button component styled with the QueueLess blue-and-white theme.
 */
public class CustomButton extends JButton {

    public enum Variant {
        PRIMARY,
        SECONDARY,
        SUCCESS,
        WARNING,
        DANGER
    }

    private final Variant variant;

    public CustomButton(String text) {
        this(text, Variant.PRIMARY);
    }

    public CustomButton(String text, Variant variant) {
        super(text);
        this.variant = variant != null ? variant : Variant.PRIMARY;
        applyStyle();
    }

    private void applyStyle() {
        setFont(UiTheme.FONT_BUTTON);
        setFocusPainted(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setBorder(BorderFactory.createEmptyBorder(10, 20, 10, 20));
        setMinimumSize(new Dimension(120, 38));

        switch (variant) {
            case PRIMARY -> {
                setBackground(UiTheme.PRIMARY_BLUE);
                setForeground(UiTheme.TEXT_ON_PRIMARY);
                setOpaque(true);
            }
            case SECONDARY -> {
                setBackground(UiTheme.CARD_WHITE);
                setForeground(UiTheme.PRIMARY_BLUE);
                setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(UiTheme.PRIMARY_BLUE, 1, true),
                        BorderFactory.createEmptyBorder(9, 19, 9, 19)
                ));
                setOpaque(true);
            }
            case SUCCESS -> {
                setBackground(UiTheme.SUCCESS_GREEN);
                setForeground(Color.WHITE);
                setOpaque(true);
            }
            case WARNING -> {
                setBackground(UiTheme.WARNING_AMBER);
                setForeground(Color.WHITE);
                setOpaque(true);
            }
            case DANGER -> {
                setBackground(UiTheme.DANGER_RED);
                setForeground(Color.WHITE);
                setOpaque(true);
            }
        }
    }

    public Variant getVariant() {
        return variant;
    }
}
