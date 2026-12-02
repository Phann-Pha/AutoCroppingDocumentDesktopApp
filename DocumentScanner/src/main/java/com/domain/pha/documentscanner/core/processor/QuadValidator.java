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
 *   <li>shading sides: {@value #SHADING_SIDE_PENALTY} is deducted per side whose brightness step
 *       keeps the chromaticity, i.e. a shadow rim or lighting change rather than the card's own
 *       boundary (see {@link #shadingSideCount}).</li>
 * </ul>
 * A document that continues past the photo has one or two sides lying on the image border. Such a
 * side cannot show an edge or a contrast, so instead of scoring 0 it gets a neutral credit of
 * {@value #FRAME_SIDE_CREDIT} x the mean of the visible sides (see {@link #frameSides}).
 * <p>
 * This applies only to {@link com.domain.pha.documentscanner.core.options.DocumentType#ANY}. Fixed-ratio
 * types (ID card, A4) are validated and warped with their known proportions, which assumes the whole
 * document is in view; there a quad running along the border is nearly always the surface under the
 * document, so it keeps the 0 score (measured on the synthetic card set: crediting it cost 2-3 cards).
 */
public final class QuadValidator {
    /** Score deducted per side that looks like a shading edge rather than an albedo edge. */
    static final double SHADING_SIDE_PENALTY = 0.06;
    /** Smallest brightness step |log(I_in / I_out)| that counts as an edge for shading classification. */
    static final double MIN_LOG_STEP = 0.15;
    /** Largest rg-chromaticity change |dr| + |dg| of a shading edge. */
    static final double MAX_SHADING_CHROMA = 0.02;
    /** Credit for a side on the image border, relative to the mean of the visible sides. */
    static final double FRAME_SIDE_CREDIT = 0.85;
    /** More frame sides than this means the quad is mostly the image border, not a document. */
    private static final int MAX_FRAME_SIDES = 2;

    private final DocumentScannerConfig config;
    private final boolean creditFrameSides;
    private final int width, height;
    private final byte[] edgeSupport;
    private final byte[] color;

    /**
     * @param supportMap dilated binary edge map used to measure how well each side is backed by edges
     * @param bgr        smoothed BGR image (same size) used for boundary contrast
     */
    public QuadValidator(DocumentScannerConfig config, Mat supportMap, Mat bgr) {
        this.config = config;
        this.creditFrameSides = !config.documentType().hasFixedAspect();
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

        return OptionalDouble.of(0.35 * support + 0.30 * contrast + 0.25 * Math.sqrt(areaRatio) + 0.10 * ratioScore
                - SHADING_SIDE_PENALTY * shadingSideCount(q));
    }

    /** 0.6 * mean + 0.4 * weakest side; each side = median inside/outside colour distance / 120. */
    public double boundaryContrast(Quad q) {
        Point[] p = q.points();
        Point centroid = centroid(p);
        double offset = Math.max(3, 0.012 * Math.min(width, height));
        double[] sides = new double[4];
        for (int i = 0; i < 4; i++) {
            sides[i] = Math.min(1, sideContrast(p[i], p[(i + 1) % 4], offset, centroid) / 120.0);
        }
        return combine(withFrameCredit(p, sides), 0.6);
    }

    /** {@code meanWeight * mean + (1 - meanWeight) * weakest side}. */
    private static double combine(double[] sides, double meanWeight) {
        double sum = 0, min = 1;
        for (double v : sides) {
            sum += v;
            min = Math.min(min, v);
        }
        return meanWeight * (sum / sides.length) + (1 - meanWeight) * min;
    }

    /**
     * Replaces the value of each side lying on the image border with {@link #FRAME_SIDE_CREDIT} x the
     * mean of the other sides. Unchanged for fixed-ratio document types, and when no side, or more than
     * {@link #MAX_FRAME_SIDES}, is on the border.
     */
    private double[] withFrameCredit(Point[] p, double[] sides) {
        boolean[] frame = frameSides(p);
        int n = 0;
        double visible = 0;
        for (int i = 0; i < 4; i++) {
            if (frame[i]) n++;
            else visible += sides[i];
        }
        if (!creditFrameSides || n == 0 || n > MAX_FRAME_SIDES) return sides;
        double credit = FRAME_SIDE_CREDIT * visible / (4 - n);
        double[] out = sides.clone();
        for (int i = 0; i < 4; i++) if (frame[i]) out[i] = credit;
        return out;
    }

    /** Number of sides lying on the image border (0 = the quad is fully inside the photo). */
    int frameSideCount(Quad q) {
        int n = 0;
        for (boolean f : frameSides(q.points())) if (f) n++;
        return n;
    }

    /** Side i (corner i to corner i+1) lies along one image border, within 1.5% of the larger dimension. */
    boolean[] frameSides(Point[] p) {
        double m = Math.max(2, 0.015 * Math.max(width, height));
        boolean[] out = new boolean[4];
        for (int i = 0; i < 4; i++) {
            Point a = p[i], b = p[(i + 1) % 4];
            out[i] = (a.x <= m && b.x <= m) || (a.y <= m && b.y <= m)
                    || (a.x >= width - 1 - m && b.x >= width - 1 - m)
                    || (a.y >= height - 1 - m && b.y >= height - 1 - m);
        }
        return out;
    }

    /**
     * Edge sharpness: for each side, contrast over a narrow +/-2 px probe divided by contrast over
     * the normal probe; returns the smallest ratio. A real card edge is a step, so both probes see
     * the same difference (ratio ~1). The rim of a soft drop shadow is a slow ramp, so the narrow
     * probe sees much less (ratio ~0.5). Sides with almost no contrast count as sharp (ratio 1).
     */
    public double edgeSharpness(Quad q) {
        Point[] p = q.points();
        Point centroid = centroid(p);
        double wide = Math.max(3, 0.012 * Math.min(width, height));
        double min = Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            double w = sideContrast(p[i], p[(i + 1) % 4], wide, centroid);
            if (w < 15) continue;
            min = Math.min(min, sideContrast(p[i], p[(i + 1) % 4], 2, centroid) / w);
        }
        return min == Double.MAX_VALUE ? 1 : min;
    }

    /**
     * Intrinsic-image edge classification (I = A x S; cf. Tappen, Freeman &amp; Adelson 2005).
     * A shading change (shadow, lighting gradient) scales R, G and B by the same factor, so the
     * rg-chromaticity r = R/(R+G+B), g = G/(R+G+B) is the same on both sides. A reflectance
     * (albedo) change, such as card against background, usually changes chromaticity too.
     * <p>
     * Returns how many sides are <i>shading edges</i>: a clear brightness step (median
     * |log(I_in / I_out)| &gt;= {@value #MIN_LOG_STEP}) with almost no chromaticity change (median
     * |dr| + |dg| &lt; {@value #MAX_SHADING_CHROMA}).
     */
    public int shadingSideCount(Quad q) {
        Point[] p = q.points();
        Point centroid = centroid(p);
        double offset = Math.max(3, 0.012 * Math.min(width, height));
        int n = 0;
        for (int i = 0; i < 4; i++) if (isShadingEdge(p[i], p[(i + 1) % 4], offset, centroid)) n++;
        return n;
    }

    private boolean isShadingEdge(Point a, Point b, double offset, Point centroid) {
        double len = Math.hypot(b.x - a.x, b.y - a.y);
        if (len < 1) return false;
        double nx = -(b.y - a.y) / len, ny = (b.x - a.x) / len;
        double mx = (a.x + b.x) / 2, my = (a.y + b.y) / 2;
        if ((mx - centroid.x) * nx + (my - centroid.y) * ny < 0) {
            nx = -nx;
            ny = -ny;
        }
        double[] step = new double[24], chroma = new double[24];
        int n = 0;
        for (int k = 0; k < 24; k++) {
            double t = 0.15 + 0.7 * k / 23;
            double x = a.x + (b.x - a.x) * t, y = a.y + (b.y - a.y) * t;
            int ix = (int) Math.round(x - nx * offset), iy = (int) Math.round(y - ny * offset);
            int ox = (int) Math.round(x + nx * offset), oy = (int) Math.round(y + ny * offset);
            if (!inside(ix, iy) || !inside(ox, oy)) continue;
            int pi = (iy * width + ix) * 3, po = (oy * width + ox) * 3;
            double bi = (color[pi] & 0xFF) + 1, gi = (color[pi + 1] & 0xFF) + 1, ri = (color[pi + 2] & 0xFF) + 1;
            double bo = (color[po] & 0xFF) + 1, go = (color[po + 1] & 0xFF) + 1, ro = (color[po + 2] & 0xFF) + 1;
            double si = bi + gi + ri, so = bo + go + ro;
            step[n] = Math.abs(Math.log(si / so));
            chroma[n] = Math.abs(ri / si - ro / so) + Math.abs(gi / si - go / so);
            n++;
        }
        if (n < 6) return false;
        java.util.Arrays.sort(step, 0, n);
        java.util.Arrays.sort(chroma, 0, n);
        return step[n / 2] >= MIN_LOG_STEP && chroma[n / 2] < MAX_SHADING_CHROMA;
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
        double[] sides = new double[4];
        for (int i = 0; i < 4; i++) sides[i] = sideSupport(p[i], p[(i + 1) % 4]);
        return combine(withFrameCredit(p, sides), 0.7);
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
