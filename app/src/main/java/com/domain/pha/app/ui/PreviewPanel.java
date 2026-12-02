package com.domain.pha.app.ui;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/** Displays the cropped, perspective-corrected document scaled to fit. */
public final class PreviewPanel extends JComponent {
    private BufferedImage image;
    private String message = "The cropped card appears here";

    public PreviewPanel() {
        setPreferredSize(new Dimension(420, 300));
        setBackground(new Color(0x3C3F41));
        setOpaque(true);
    }

    public void setImage(BufferedImage image, String messageIfEmpty) {
        this.image = image;
        this.message = messageIfEmpty;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setColor(getBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (image == null) {
            g.setColor(new Color(0xBBBBBB));
            g.setFont(getFont().deriveFont(Font.PLAIN, 13f));
            int w = g.getFontMetrics().stringWidth(message);
            g.drawString(message, Math.max(8, (getWidth() - w) / 2), getHeight() / 2);
        } else {
            double pad = 16;
            double s = Math.min((getWidth() - pad) / image.getWidth(), (getHeight() - pad) / image.getHeight());
            int w = (int) (image.getWidth() * s), h = (int) (image.getHeight() * s);
            int x = (getWidth() - w) / 2, y = (getHeight() - h) / 2;
            g.setColor(new Color(0, 0, 0, 90));
            g.fillRoundRect(x + 4, y + 5, w, h, 10, 10);
            g.drawImage(image, x, y, w, h, null);
        }
        g.dispose();
    }
}
