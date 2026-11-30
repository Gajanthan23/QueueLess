package com.queueless.ui.components;

import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.UIManager;
import javax.swing.border.Border;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/**
 * Central blue-and-white theme configuration, typography definitions, border helpers,
 * and FlatLaf look-and-feel initializer for the QueueLess Swing desktop frontend.
 */
public final class UiTheme {

    // Blue & White Brand Palette
    public static final Color PRIMARY_BLUE = new Color(21, 101, 192);       // #1565C0
    public static final Color PRIMARY_BLUE_DARK = new Color(13, 71, 161);   // #0D47A1
    public static final Color PRIMARY_BLUE_LIGHT = new Color(227, 242, 253);// #E3F2FD
    public static final Color ACCENT_BLUE = new Color(30, 136, 229);        // #1E88E5

    public static final Color BACKGROUND_MAIN = new Color(244, 247, 252);   // #F4F7FC
    public static final Color CARD_WHITE = Color.WHITE;                     // #FFFFFF
    public static final Color BORDER_LIGHT = new Color(218, 226, 238);      // #DAE2EE

    public static final Color TEXT_PRIMARY = new Color(23, 43, 77);         // #172B4D
    public static final Color TEXT_SECONDARY = new Color(94, 108, 132);     // #5E6C84
    public static final Color TEXT_ON_PRIMARY = Color.WHITE;

    // Semantic Status Colors
    public static final Color SUCCESS_GREEN = new Color(46, 125, 50);       // #2E7D32
    public static final Color SUCCESS_BG = new Color(232, 245, 233);        // #E8F5E9
    public static final Color WARNING_AMBER = new Color(239, 108, 0);       // #EF6C00
    public static final Color WARNING_BG = new Color(255, 243, 224);        // #FFF3E0
    public static final Color DANGER_RED = new Color(198, 40, 40);          // #C62828
    public static final Color DANGER_BG = new Color(255, 235, 238);         // #FFEBEE

    // Typography
    public static final Font FONT_TITLE = new Font(Font.SANS_SERIF, Font.BOLD, 22);
    public static final Font FONT_SUBTITLE = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
    public static final Font FONT_SECTION_HEADER = new Font(Font.SANS_SERIF, Font.BOLD, 16);
    public static final Font FONT_CARD_LABEL = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    public static final Font FONT_CARD_VALUE = new Font(Font.SANS_SERIF, Font.BOLD, 28);
    public static final Font FONT_TOKEN_HERO = new Font(Font.SANS_SERIF, Font.BOLD, 44);
    public static final Font FONT_BODY = new Font(Font.SANS_SERIF, Font.PLAIN, 14);
    public static final Font FONT_BODY_BOLD = new Font(Font.SANS_SERIF, Font.BOLD, 14);
    public static final Font FONT_BUTTON = new Font(Font.SANS_SERIF, Font.BOLD, 13);
    public static final Font FONT_SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 12);

    private static volatile boolean initialized = false;

    private UiTheme() {
        // Utility class
    }

    /**
     * Installs FlatLaf Light Look and Feel and configures rounded UI defaults.
     * Safe to invoke multiple times or in headless test environments.
     */
    public static synchronized void install() {
        if (initialized) {
            return;
        }
        try {
            FlatLightLaf.setup();
            UIManager.put("Button.arc", 10);
            UIManager.put("Component.arc", 10);
            UIManager.put("TextComponent.arc", 8);
            UIManager.put("ProgressBar.arc", 10);
            UIManager.put("ScrollBar.thumbArc", 999);
            UIManager.put("Table.rowHeight", 32);
            UIManager.put("Table.showHorizontalLines", true);
            UIManager.put("Table.gridColor", BORDER_LIGHT);
            initialized = true;
        } catch (Exception ignored) {
            // Fall back to system default LookAndFeel if headless environment restricts Laf setup
        }
    }

    /**
     * Creates a clean padded card border with a subtle blue-grey outline.
     *
     * @param padding inner padding in pixels
     * @return compound card border
     */
    public static Border createCardBorder(int padding) {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_LIGHT, 1, true),
                BorderFactory.createEmptyBorder(padding, padding, padding, padding)
        );
    }

    /**
     * Creates a highlighted blue card border.
     *
     * @param padding inner padding in pixels
     * @return compound highlighted border
     */
    public static Border createHighlightedCardBorder(int padding) {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(PRIMARY_BLUE, 2, true),
                BorderFactory.createEmptyBorder(padding, padding, padding, padding)
        );
    }

    /**
     * Creates a painted status dot icon of the specified color and diameter.
     *
     * @param color    dot fill color
     * @param diameter diameter in pixels
     * @return vector Swing {@link Icon}
     */
    public static Icon createStatusDotIcon(Color color, int diameter) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(color);
                g2.fillOval(x, y, diameter, diameter);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return diameter;
            }

            @Override
            public int getIconHeight() {
                return diameter;
            }
        };
    }

    /**
     * Creates a circular badge icon with a single letter or symbol inside.
     *
     * @param bgColor   badge background color
     * @param fgColor   symbol color
     * @param symbol    short symbol string (e.g., {@code "Q"})
     * @param diameter  diameter in pixels
     * @return vector Swing {@link Icon}
     */
    public static Icon createBadgeIcon(Color bgColor, Color fgColor, String symbol, int diameter) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(bgColor);
                g2.fillRoundRect(x, y, diameter, diameter, 10, 10);
                g2.setColor(fgColor);
                g2.setStroke(new BasicStroke(2f));
                g2.setFont(new Font(Font.SANS_SERIF, Font.BOLD, diameter / 2));
                int textWidth = g2.getFontMetrics().stringWidth(symbol);
                int textAscent = g2.getFontMetrics().getAscent();
                int tx = x + (diameter - textWidth) / 2;
                int ty = y + (diameter + textAscent) / 2 - 2;
                g2.drawString(symbol, tx, ty);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return diameter;
            }

            @Override
            public int getIconHeight() {
                return diameter;
            }
        };
    }
}
