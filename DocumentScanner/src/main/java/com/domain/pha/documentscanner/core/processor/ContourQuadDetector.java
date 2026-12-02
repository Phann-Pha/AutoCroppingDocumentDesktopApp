package com.domain.pha.documentscanner.core.processor;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.model.DetectionResult;
import com.domain.pha.documentscanner.core.model.Quad;
import com.domain.pha.documentscanner.core.options.DetectionMethod;
import com.domain.pha.documentscanner.core.processor.pixel.ConnectedComponentLabeler;
import com.domain.pha.documentscanner.core.processor.pixel.ConnectedComponentLabeler.Connectivity;
import org.opencv.core.Mat;
import org.opencv.core.MatOfInt;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.RotatedRect;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Primary detector: contour analysis on several binary maps.
 * <ol>
 *   <li>Build candidate maps: Canny (automatic + fixed thresholds, per-channel colour Canny),
 *       Otsu threshold (both polarities), morphological gradient, and a global threshold sweep
 *       (the multi-threshold contour search of Irimia et al., 2022).</li>
 *   <li>Remove tiny blobs from threshold maps with connected-component labeling (Lecture 02).</li>
 *   <li>{@code findContours}; keep the largest contours.</li>
 *   <li>{@code approxPolyDP} on the convex hull; accept 4-vertex results, or the minimum-area
 *       rectangle for very rectangular hulls (rounded card corners).</li>
 *   <li>Refine each side with a robust line fit through its contour points and intersect
 *       adjacent sides, recovering the virtual corners of rounded cards.</li>
 *   <li>Validate and score with {@link QuadValidator}; return the best.</li>
 * </ol>
 */
public final class ContourQuadDetector {
    private static final double[] EPSILONS = {0.02, 0.015, 0.03, 0.04, 0.05};
    private static final int CONTOURS_PER_MAP = 12;

    private final DocumentScannerConfig config;

    public ContourQuadDetector(DocumentScannerConfig config) {
        this.config = config;
    }

    /** Candidate binary maps, keyed by a human-readable name (also shown as debug stages). */
    public Map<String, Mat> candidateMaps(PreprocessedImage img) {
        Map<String, Mat> maps = new LinkedHashMap<>();
        Mat blurred = img.blurred();
        int minBlob = (int) Math.max(20, 0.001 * img.width() * img.height());

        maps.put("Edges: auto Canny", EdgeDetector.close(EdgeDetector.autoCanny(blurred, 0.33), 3, 1));
        maps.put("Edges: Canny 30/90", EdgeDetector.close(EdgeDetector.canny(blurred, 30, 90), 3, 1));
        maps.put("Edges: colour Canny", EdgeDetector.close(EdgeDetector.colorCanny(img.blurredColor(), 40, 120), 3, 1));
        maps.put("Edges: colour Canny (low)", EdgeDetector.close(EdgeDetector.colorCanny(img.blurredColor(), 20, 60), 3, 1));

        Mat otsu = new Mat();
        Imgproc.threshold(blurred, otsu, 0, 255, Imgproc.THRESH_BINARY | Imgproc.THRESH_OTSU);
        otsu = ConnectedComponentLabeler.removeSmallComponents(otsu, minBlob, Connectivity.EIGHT);
        maps.put("Threshold: Otsu", otsu);
        Mat otsuInv = new Mat();
        Imgproc.threshold(blurred, otsuInv, 0, 255, Imgproc.THRESH_BINARY_INV | Imgproc.THRESH_OTSU);
        maps.put("Threshold: Otsu inverted",
                ConnectedComponentLabeler.removeSmallComponents(otsuInv, minBlob, Connectivity.EIGHT));

        Mat gradient = new Mat();
        Imgproc.morphologyEx(blurred, gradient, Imgproc.MORPH_GRADIENT,
                Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new Size(5, 5)));
        Imgproc.threshold(gradient, gradient, 0, 255, Imgproc.THRESH_BINARY | Imgproc.THRESH_OTSU);
        maps.put("Morphological gradient", EdgeDetector.close(gradient, 3, 1));

        for (int level = 60; level <= 200; level += 35) {
            Mat t = new Mat();
            Imgproc.threshold(blurred, t, level, 255, Imgproc.THRESH_BINARY);
            maps.put("Threshold sweep " + level,
                    ConnectedComponentLabeler.removeSmallComponents(t, minBlob, Connectivity.EIGHT));
        }
        return maps;
    }

    public Optional<DetectionResult> detect(PreprocessedImage img, QuadValidator validator) {
        return detect(img, validator, candidateMaps(img));
    }

    public Optional<DetectionResult> detect(PreprocessedImage img, QuadValidator validator, Map<String, Mat> maps) {
        return CandidateSelector.best(candidates(img, validator, maps));
    }

    /** Every valid quad found across all maps, scored by the validator. */
    public List<DetectionResult> candidates(PreprocessedImage img, QuadValidator validator, Map<String, Mat> maps) {
        double minArea = config.minAreaRatio() * img.width() * img.height();
        List<DetectionResult> out = new ArrayList<>();

        for (Mat map : maps.values()) {
            List<MatOfPoint> contours = new ArrayList<>();
            Imgproc.findContours(map.clone(), contours, new Mat(), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_NONE);

            List<MatOfPoint> large = new ArrayList<>();
            List<Double> areas = new ArrayList<>();
            for (MatOfPoint c : contours) {
                Rect box = Imgproc.boundingRect(c);
                if ((double) box.width * box.height < minArea) continue; // cheap reject
                double a = Math.max(Imgproc.contourArea(c), hullArea(c));
                if (a >= minArea) {
                    large.add(c);
                    areas.add(a);
                }
            }
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < large.size(); i++) order.add(i);
            order.sort((x, y) -> Double.compare(areas.get(y), areas.get(x)));

            for (int k = 0; k < Math.min(CONTOURS_PER_MAP, order.size()); k++) {
                MatOfPoint contour = large.get(order.get(k));
                for (Quad q : quadCandidates(contour)) {
                    Quad refined = refine(q, contour);
                    for (Quad cand : refined == q ? List.of(q) : List.of(refined, q)) {
                        OptionalDouble s = validator.score(cand);
                        if (s.isPresent()) out.add(new DetectionResult(cand, DetectionMethod.CONTOUR, s.getAsDouble()));
                    }
                }
            }
        }
        return out;
    }

    private static double hullArea(MatOfPoint contour) {
        return Imgproc.contourArea(hull(contour));
    }

    private static MatOfPoint hull(MatOfPoint contour) {
        MatOfInt idx = new MatOfInt();
        Imgproc.convexHull(contour, idx);
        Point[] pts = contour.toArray();
        int[] ids = idx.toArray();
        Point[] hp = new Point[ids.length];
        for (int i = 0; i < ids.length; i++) hp[i] = pts[ids[i]];
        return new MatOfPoint(hp);
    }

    /** Four-point approximations of a contour's convex hull. */
    private static List<Quad> quadCandidates(MatOfPoint contour) {
        List<Quad> out = new ArrayList<>();
        MatOfPoint hull = hull(contour);
        MatOfPoint2f hull2f = new MatOfPoint2f(hull.toArray());
        double perimeter = Imgproc.arcLength(hull2f, true);
        boolean found = false;
        for (double eps : EPSILONS) {
            MatOfPoint2f approx = new MatOfPoint2f();
            Imgproc.approxPolyDP(hull2f, approx, eps * perimeter, true);
            if (approx.total() == 4) {
                out.add(Quad.fromUnordered(approx.toArray()));
                found = true;
                break;
            }
        }
        if (!found) {
            // An object touching the card (finger, pen, cable) adds extra hull vertices:
            // try every 4-vertex subset of a 5..8-vertex approximation; the validator decides.
            MatOfPoint2f approx = new MatOfPoint2f();
            Imgproc.approxPolyDP(hull2f, approx, 0.02 * perimeter, true);
            Point[] v = approx.toArray();
            if (v.length >= 5 && v.length <= 8) {
                for (int a = 0; a < v.length; a++)
                    for (int b = a + 1; b < v.length; b++)
                        for (int c = b + 1; c < v.length; c++)
                            for (int d = c + 1; d < v.length; d++)
                                out.add(Quad.fromUnordered(new Point[]{v[a], v[b], v[c], v[d]}));
            }
        }
        RotatedRect rect = Imgproc.minAreaRect(hull2f);
        double rectArea = rect.size.area();
        if (rectArea > 0 && Imgproc.contourArea(hull) / rectArea > 0.90) {
            Point[] pts = new Point[4];
            rect.points(pts);
            out.add(Quad.fromUnordered(pts));
        }
        return out;
    }

    /**
     * Fits a line to the contour points that lie along the middle 76% of each side, then
     * intersects consecutive lines. Returns the input quad if any side lacks support or the
     * refinement moves a corner implausibly far.
     */
    static Quad refine(Quad q, MatOfPoint contour) {
        Point[] corners = q.points();
        Point[] pts = contour.toArray();
        double[][] lines = new double[4][];
        for (int i = 0; i < 4; i++) {
            Point a = corners[i], b = corners[(i + 1) % 4];
            double len = Math.hypot(b.x - a.x, b.y - a.y);
            if (len < 10) return q;
            double dx = (b.x - a.x) / len, dy = (b.y - a.y) / len;
            double band = Math.max(3, 0.03 * len);
            List<Point> side = new ArrayList<>();
            for (Point c : pts) {
                double rx = c.x - a.x, ry = c.y - a.y;
                double t = (rx * dx + ry * dy) / len;
                double d = Math.abs(-rx * dy + ry * dx);
                if (t > 0.12 && t < 0.88 && d < band) side.add(c);
            }
            if (side.size() < 10) return q;
            Mat line = new Mat();
            Imgproc.fitLine(new MatOfPoint2f(side.toArray(new Point[0])), line, Imgproc.DIST_HUBER, 0, 0.01, 0.01);
            float[] l = new float[4];
            line.get(0, 0, l);
            lines[i] = new double[]{l[0], l[1], l[2], l[3]};
        }
        Point[] out = new Point[4];
        for (int i = 0; i < 4; i++) {
            // corner i is the intersection of side (i-1) and side i
            Point p = intersect(lines[(i + 3) % 4], lines[i]);
            if (p == null) return q;
            out[i] = p;
        }
        Quad refined = new Quad(out[0], out[1], out[2], out[3]);
        double limit = 0.08 * Math.min(q.width(), q.height());
        return refined.maxCornerDistance(q) <= limit ? refined : q;
    }

    /** Intersection of two lines given as (vx, vy, x0, y0). */
    static Point intersect(double[] l1, double[] l2) {
        double det = l1[0] * l2[1] - l1[1] * l2[0];
        if (Math.abs(det) < 1e-6) return null;
        double dx = l2[2] - l1[2], dy = l2[3] - l1[3];
        double t = (dx * l2[1] - dy * l2[0]) / det;
        return new Point(l1[2] + t * l1[0], l1[3] + t * l1[1]);
    }
}
