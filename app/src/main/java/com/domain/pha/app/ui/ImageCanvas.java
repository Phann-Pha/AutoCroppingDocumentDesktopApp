package com.domain.pha.app.ui;

import com.domain.pha.documentscanner.core.model.Quad;
import org.opencv.core.Point;

import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;

/**
 * Shows an image with the detected quadrilateral. The four corner handles can be dragged to
 * correct the detection; a magnifier loupe helps placing them precisely.
 */
public final class ImageCanvas extends JComponent {
    private static final int HANDLE_RADIUS = 8;
    private static final int GRAB_RADIUS = 16;
    private static final int LOUPE_SIZE = 140;
    private static final double LOUPE_ZOOM = 3.0;
    private static final String[] LABELS = {"TL", "TR", "BR", "BL"};

    private BufferedImage image;
    private Quad quad;
    private Color quadColor = new Color(0x2E7D32);
    private String placeholder = "Open an image, use the webcam, or Tools → Generate mock card";
    private int dragIndex = -1;
    private Consumer<Quad> onQuadDragged = q -> {
    };
    private Consumer<Quad> onQuadReleased = q -> {
    };

    public ImageCanvas() {
        setPreferredSize(new Dimension(760, 560));
        setOpaque(true);
        setBackground(new Color(0x2B2B2B));
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                dragIndex = handleAt(e.getX(), e.getY());
                repaint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragIndex < 0 || quad == null || image == null) return;
                Point p = toImage(e.getX(), e.getY());
                p.x = Math.max(0, Math.min(image.getWidth() - 1, p.x));
                p.y = Math.max(0, Math.min(image.getHeight() - 1, p.y));
                quad = quad.with(dragIndex, p);
                onQuadDragged.accept(quad);
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (dragIndex >= 0 && quad != null) onQuadReleased.accept(quad);
                dragIndex = -1;
                repaint();
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                setCursor(java.awt.Cursor.getPredefinedCursor(handleAt(e.getX(), e.getY()) >= 0
                        ? java.awt.Cursor.HAND_CURSOR : java.awt.Cursor.DEFAULT_CURSOR));
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    public void setImage(BufferedImage image) {
        this.image = image;
        repaint();
    }

    public void setQuad(Quad quad, Color color) {
        this.quad = quad;
        this.quadColor = color;
        repaint();
    }

    public Quad quad() {
        return quad;
    }

    public void setPlaceholder(String text) {
        this.placeholder = text;
        repaint();
    }

    /** Called continuously while a corner is dragged. */
    public void onQuadDragged(Consumer<Quad> listener) {
        this.onQuadDragged = listener;
    }

    /** Called once when the drag ends. */
    public void onQuadReleased(Consumer<Quad> listener) {
        this.onQuadReleased = listener;
    }

    // ------------------------------------------------------------------ geometry

    private double scale() {
        if (image == null) return 1;
        double pad = 24;
        return Math.min((getWidth() - pad) / image.getWidth(), (getHeight() - pad) / image.getHeight());
    }

    private double offsetX() {
        return (getWidth() - image.getWidth() * scale()) / 2;
    }

    private double offsetY() {
        return (getHeight() - image.getHeight() * scale()) / 2;
    }

    private java.awt.geom.Point2D toScreen(Point p) {
        return new java.awt.geom.Point2D.Double(offsetX() + p.x * scale(), offsetY() + p.y * scale());
    }

    private Point toImage(int x, int y) {
        return new Point((x - offsetX()) / scale(), (y - offsetY()) / scale());
    }

    private int handleAt(int x, int y) {
        if (quad == null || image == null) return -1;
        Point[] pts = quad.points();
        int best = -1;
        double bestD = GRAB_RADIUS;
        for (int i = 0; i < 4; i++) {
            var s = toScreen(pts[i]);
            double d = s.distance(x, y);
            if (d <= bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ painting

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setColor(getBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        if (image == null) {
            g.setColor(new Color(0xBBBBBB));
            g.setFont(getFont().deriveFont(Font.PLAIN, 15f));
            int w = g.getFontMetrics().stringWidth(placeholder);
            g.drawString(placeholder, (getWidth() - w) / 2, getHeight() / 2);
            g.dispose();
            return;
        }

        int dw = (int) Math.round(image.getWidth() * scale()), dh = (int) Math.round(image.getHeight() * scale());
        int ox = (int) Math.round(offsetX()), oy = (int) Math.round(offsetY());
        g.drawImage(image, ox, oy, dw, dh, null);

        if (quad != null) {
            Point[] pts = quad.points();
            Polygon poly = new Polygon();
            for (Point p : pts) {
                var s = toScreen(p);
                poly.addPoint((int) Math.round(s.getX()), (int) Math.round(s.getY()));
            }
            g.setColor(new Color(quadColor.getRed(), quadColor.getGreen(), quadColor.getBlue(), 45));
            g.fill(poly);
            g.setColor(quadColor);
            g.setStroke(new BasicStroke(2.5f));
            g.draw(poly);

            g.setFont(getFont().deriveFont(Font.BOLD, 11f));
            for (int i = 0; i < 4; i++) {
                var s = toScreen(pts[i]);
                Shape handle = new Ellipse2D.Double(s.getX() - HANDLE_RADIUS, s.getY() - HANDLE_RADIUS,
                        2 * HANDLE_RADIUS, 2 * HANDLE_RADIUS);
                g.setColor(i == dragIndex ? quadColor : Color.WHITE);
                g.fill(handle);
                g.setColor(quadColor);
                g.setStroke(new BasicStroke(2f));
                g.draw(handle);
                g.setColor(Color.WHITE);
                g.drawString(LABELS[i], (float) s.getX() + 11, (float) s.getY() - 9);
            }
            if (dragIndex >= 0) paintLoupe(g, pts[dragIndex]);
        }
        g.dispose();
    }

    private void paintLoupe(Graphics2D g, Point center) {
        int size = LOUPE_SIZE;
        int lx = 12, ly = 12;
        var s = toScreen(center);
        if (s.getX() < lx + size + 30 && s.getY() < ly + size + 30) lx = getWidth() - size - 12;

        double half = size / (2 * LOUPE_ZOOM);
        int sx1 = (int) Math.round(center.x - half), sy1 = (int) Math.round(center.y - half);
        int sx2 = (int) Math.round(center.x + half), sy2 = (int) Math.round(center.y + half);

        Shape clip = new Ellipse2D.Double(lx, ly, size, size);
        Graphics2D lg = (Graphics2D) g.create();
        lg.setClip(clip);
        lg.setColor(Color.BLACK);
        lg.fill(clip);
        lg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        lg.drawImage(image, lx, ly, lx + size, ly + size, sx1, sy1, sx2, sy2, null);
        lg.setColor(quadColor);
        lg.drawLine(lx + size / 2, ly, lx + size / 2, ly + size);
        lg.drawLine(lx, ly + size / 2, lx + size, ly + size / 2);
        lg.dispose();
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2f));
        g.draw(clip);
    }
}
