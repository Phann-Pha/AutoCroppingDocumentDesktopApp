package com.domain.pha.documentscanner.core.processor;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.model.Quad;
import org.opencv.core.Mat;
import org.opencv.core.Point;

import java.util.OptionalDouble;

/**
 * Accepts or rejects quadrilateral candidates and scores the accepted ones.
 * <ul>
 *   <li>geometry: convex, interior angles within [45, 135] degrees, area &gt;= minAreaRatio</li>
 *   <li>aspect ratio: |r - r_card| / r_card &lt;= tolerance (ISO/IEC 7810 ID-1 r = 1.586)</li>
 *   <li>edge support: fraction of the four sides lying on detected edge pixels</li>
 *   <li>boundary contrast: colour difference between just inside and just outside each side.
 *       A real card edge separates card from background; a line printed <i>on</i> the card
 *       (rules, photo frame) has card colour on both sides and scores low.</li>
 * </ul>
 */
public final class QuadValidator {
    private final DocumentScannerConfig config;
    private final int width, height;
    private final byte[] edgeSupport;
    private final byte[] color;

    /**
     * @param supportMap dilated binary edge map used to measure how well each side is backed by edges
     * @param bgr        smoothed BGR image (same size) used for boundary contrast
     */
    public QuadValidator(DocumentScannerConfig config, Mat supportMap, Mat bgr) {
        this.config = config;
        this.width = supportMap.cols();
        this.height = supportMap.rows();
        Mat m = supportMap.isContinuous() ? supportMap : supportMap.clone();
        this.edgeSupport = new byte[(int) m.total()];
        m.get(0, 0, edgeSupport);
        Mat c = bgr.isContinuous() ? bgr : bgr.clone();
        this.color = new byte[(int) c.total() * 3];
        c.get(0, 0, color);
    }

    public OptionalDouble score(Quad q) {
        if (!q.isConvex()) return OptionalDouble.empty();

        double imageArea = (double) width * height;
        double areaRatio = q.area() / imageArea;
        if (areaRatio < config.minAreaRatio() || areaRatio > 0.995) return OptionalDouble.empty();
        if (hugsImageFrame(q)) return OptionalDouble.empty();

        double[] angles = q.angleRange();
        if (angles[0] < 45 || angles[1] > 135) return OptionalDouble.empty();

        double ratioScore = 1.0;
        double target = config.documentType().aspectRatio();
        if (target > 0) {
            double err = Math.abs(q.aspectRatio() - target) / target;
            if (err > config.aspectTolerance()) return OptionalDouble.empty();
            ratioScore = 1.0 - err / config.aspectTolerance();
        }

        double support = edgeSupport(q);
        if (support < 0.30) return OptionalDouble.empty();
        double contrast = boundaryContrast(q);

        return OptionalDouble.of(0.35 * support + 0.30 * contrast + 0.25 * Math.sqrt(areaRatio) + 0.10 * ratioScore);
    }

    /** 0.6 * mean + 0.4 * weakest side; each side = median inside/outside colour distance / 120. */
    public double boundaryContrast(Quad q) {
        Point[] p = q.points();
        Point centroid = centroid(p);
        double offset = Math.max(3, 0.012 * Math.min(width, height));
        double sum = 0, min = 1;
        for (int i = 0; i < 4; i++) {
            double side = Math.min(1, sideContrast(p[i], p[(i + 1) % 4], offset, centroid) / 120.0);
            sum += side;
            min = Math.min(min, side);
        }
        return 0.6 * (sum / 4) + 0.4 * min;
    }

    static Point centroid(Point[] p) {
        double cx = 0, cy = 0;
        for (Point c : p) {
            cx += c.x / p.length;
            cy += c.y / p.length;
        }
        return new Point(cx, cy);
    }

    /**
     * Median colour distance between points {@code offset} px inside and outside the segment a-b
     * (sampled over its middle 70%), "inside" being the side of {@code centroid}. 0 if mostly off-image.
     */
    public double sideContrast(Point a, Point b, double offset, Point centroid) {
        double len = Math.hypot(b.x - a.x, b.y - a.y);
        if (len < 1) return 0;
        double nx = -(b.y - a.y) / len, ny = (b.x - a.x) / len;
        double mx = (a.x + b.x) / 2, my = (a.y + b.y) / 2;
        if ((mx - centroid.x) * nx + (my - centroid.y) * ny < 0) {
            nx = -nx;
            ny = -ny;
        }
        double[] d = new double[24];
        int n = 0;
        for (int k = 0; k < 24; k++) {
            double t = 0.15 + 0.7 * k / 23;
            double x = a.x + (b.x - a.x) * t, y = a.y + (b.y - a.y) * t;
            int ix = (int) Math.round(x - nx * offset), iy = (int) Math.round(y - ny * offset);
            int ox = (int) Math.round(x + nx * offset), oy = (int) Math.round(y + ny * offset);
            if (!inside(ix, iy) || !inside(ox, oy)) continue;
            int pi = (iy * width + ix) * 3, po = (oy * width + ox) * 3;
            double db = (color[pi] & 0xFF) - (color[po] & 0xFF);
            double dg = (color[pi + 1] & 0xFF) - (color[po + 1] & 0xFF);
            double dr = (color[pi + 2] & 0xFF) - (color[po + 2] & 0xFF);
            d[n++] = Math.sqrt(db * db + dg * dg + dr * dr);
        }
        if (n < 6) return 0;
        java.util.Arrays.sort(d, 0, n);
        return d[n / 2];
    }

    private boolean inside(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height;
    }

    /** 0.7 * mean + 0.3 * weakest side, sampled away from (possibly rounded) corners. */
    public double edgeSupport(Quad q) {
        Point[] p = q.points();
        double sum = 0, min = 1;
        for (int i = 0; i < 4; i++) {
            double s = sideSupport(p[i], p[(i + 1) % 4]);
            sum += s;
            min = Math.min(min, s);
        }
        return 0.7 * (sum / 4) + 0.3 * min;
    }

    private double sideSupport(Point a, Point b) {
        int samples = 48, hits = 0, valid = 0;
        for (int i = 0; i < samples; i++) {
            double t = 0.1 + 0.8 * i / (samples - 1);
            int x = (int) Math.round(a.x + (b.x - a.x) * t);
            int y = (int) Math.round(a.y + (b.y - a.y) * t);
            if (x < 0 || y < 0 || x >= width || y >= height) continue;
            valid++;
            if (edgeSupport[y * width + x] != 0) hits++;
        }
        return valid < samples / 2 ? 0 : (double) hits / samples;
    }

    /** True when the quad is just the image border (typical artefact of threshold maps). */
    private boolean hugsImageFrame(Quad q) {
        double tol = 0.02 * Math.max(width, height);
        Point[] corners = {new Point(0, 0), new Point(width - 1, 0),
                new Point(width - 1, height - 1), new Point(0, height - 1)};
        Point[] p = q.points();
        for (int i = 0; i < 4; i++) {
            if (Math.hypot(p[i].x - corners[i].x, p[i].y - corners[i].y) > tol) return false;
        }
        return true;
    }
}
