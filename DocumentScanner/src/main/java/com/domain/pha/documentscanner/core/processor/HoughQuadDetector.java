package com.domain.pha.documentscanner.core.processor;

import com.domain.pha.documentscanner.core.model.DetectionResult;
import com.domain.pha.documentscanner.core.model.Quad;
import com.domain.pha.documentscanner.core.options.DetectionMethod;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Fallback detector (proposal 3.3) for cards whose boundary is partly occluded or low-contrast,
 * so no closed contour exists.
 * <ol>
 *   <li>Probabilistic Hough transform (Duda &amp; Hart, 1972) on the edge map.</li>
 *   <li>Length-weighted orientation histogram -&gt; up to {@value #ORIENTATION_PAIRS} dominant
 *       directions, each paired with the strongest roughly perpendicular direction (they are
 *       "horizontal" and "vertical" relative to the card, so any rotation works). Several pairs are
 *       needed because straight clutter (a sheet of paper, a table edge) can dominate the
 *       histogram while the card lies at another angle.</li>
 *   <li>Within each direction, merge collinear segments into line clusters by their offset along
 *       the normal and keep the strongest clusters.</li>
 *   <li>Try every pair of clusters from each direction, intersect the four lines and keep the
 *       quad with the best validator score (edge support + area + aspect ratio).</li>
 * </ol>
 */
public final class HoughQuadDetector {
    private static final double GROUP_TOLERANCE_DEG = 14;
    private static final int MAX_CLUSTERS = 10;
    /** Dominant orientation pairs tried. */
    private static final int ORIENTATION_PAIRS = 3;
    /** Peaks closer than this (degrees) belong to the same direction. */
    private static final int PEAK_SEPARATION_DEG = 15;

    private record Segment(double x1, double y1, double x2, double y2, double angle, double length) {
        Point mid() {
            return new Point((x1 + x2) / 2, (y1 + y2) / 2);
        }
    }

    /** A line as point + unit direction; weight = longest continuous segment in the cluster. */
    private record LineCluster(double offset, double weight, Segment representative) {
        double[] asLine() {
            Segment s = representative;
            return new double[]{(s.x2 - s.x1) / s.length, (s.y2 - s.y1) / s.length, s.x1, s.y1};
        }
    }

    public Optional<DetectionResult> detect(PreprocessedImage img, Mat edges, QuadValidator validator) {
        return CandidateSelector.best(candidates(img, edges, validator));
    }

    /** Every valid quad built from pairs of line clusters, scored by the validator. */
    public List<DetectionResult> candidates(PreprocessedImage img, Mat edges, QuadValidator validator) {
        List<DetectionResult> out = new ArrayList<>();
        int minDim = Math.min(img.width(), img.height());
        Mat lines = new Mat();
        Imgproc.HoughLinesP(edges, lines, 1, Math.PI / 180, 40, 0.10 * minDim, 0.02 * minDim);
        if (lines.rows() < 4) return out;

        List<Segment> segments = new ArrayList<>();
        double[] hist = new double[180];
        for (int i = 0; i < lines.rows(); i++) {
            double[] l = lines.get(i, 0);
            double dx = l[2] - l[0], dy = l[3] - l[1];
            double len = Math.hypot(dx, dy);
            double angle = (Math.toDegrees(Math.atan2(dy, dx)) + 180) % 180;
            segments.add(new Segment(l[0], l[1], l[2], l[3], angle, len));
            hist[(int) angle % 180] += len;
        }

        double[] smooth = new double[180];
        for (int a = 0; a < 180; a++) {
            for (int d = -3; d <= 3; d++) smooth[a] += hist[Math.floorMod(a + d, 180)];
        }
        List<int[]> pairs = orientationPairs(smooth);
        if (pairs.isEmpty()) return out;

        for (int[] pair : pairs) {
            List<LineCluster> groupA = clusters(segments, pair[0]);
            List<LineCluster> groupB = clusters(segments, pair[1]);
            if (groupA.size() < 2 || groupB.size() < 2) continue;
            for (int i = 0; i < groupA.size(); i++) {
                for (int j = i + 1; j < groupA.size(); j++) {
                    for (int k = 0; k < groupB.size(); k++) {
                        for (int m = k + 1; m < groupB.size(); m++) {
                            Quad q = quadFrom(groupA.get(i), groupA.get(j), groupB.get(k), groupB.get(m));
                            if (q == null) continue;
                            OptionalDouble s = validator.score(q);
                            if (s.isPresent()) out.add(new DetectionResult(q, DetectionMethod.HOUGH, s.getAsDouble()));
                        }
                    }
                }
            }
        }
        return out;
    }

    /**
     * Up to {@value #ORIENTATION_PAIRS} (direction, perpendicular direction) pairs: histogram peaks
     * in decreasing strength, skipping peaks within {@value #PEAK_SEPARATION_DEG} degrees of an
     * already used direction (on either side of a pair).
     */
    static List<int[]> orientationPairs(double[] smooth) {
        List<int[]> pairs = new ArrayList<>();
        List<Integer> used = new ArrayList<>();
        double[] h = smooth.clone();
        for (int n = 0; n < 180 && pairs.size() < ORIENTATION_PAIRS; n++) {
            int theta1 = argmax(h, -1, 0);
            if (theta1 < 0 || h[theta1] <= 0) break;
            h[theta1] = 0; // consume this peak
            if (near(used, theta1)) continue;
            int theta2 = argmax(smooth, theta1, 25); // within 90 +/- 25 degrees of theta1
            if (theta2 < 0 || smooth[theta2] == 0) continue;
            pairs.add(new int[]{theta1, theta2});
            used.add(theta1);
            used.add(theta2);
        }
        return pairs;
    }

    private static boolean near(List<Integer> used, int theta) {
        for (int u : used) {
            int d = Math.abs(u - theta) % 180;
            if (Math.min(d, 180 - d) < PEAK_SEPARATION_DEG) return true;
        }
        return false;
    }

    private static int argmax(double[] h, int perpendicularTo, int window) {
        int best = -1;
        for (int a = 0; a < 180; a++) {
            if (perpendicularTo >= 0) {
                int diff = Math.abs(a - perpendicularTo) % 180;
                diff = Math.min(diff, 180 - diff);
                if (Math.abs(diff - 90) > window) continue;
            }
            if (best < 0 || h[a] > h[best]) best = a;
        }
        return best;
    }

    private static List<LineCluster> clusters(List<Segment> segments, int theta) {
        double nx = -Math.sin(Math.toRadians(theta)), ny = Math.cos(Math.toRadians(theta));
        List<Segment> group = new ArrayList<>();
        for (Segment s : segments) {
            double diff = Math.abs(s.angle - theta) % 180;
            diff = Math.min(diff, 180 - diff);
            if (diff <= GROUP_TOLERANCE_DEG) group.add(s);
        }
        group.sort(Comparator.comparingDouble(s -> s.mid().x * nx + s.mid().y * ny));

        List<LineCluster> out = new ArrayList<>();
        double mergeDist = 8;
        int i = 0;
        while (i < group.size()) {
            Segment first = group.get(i);
            double start = first.mid().x * nx + first.mid().y * ny;
            double lengthSum = 0, offsetSum = 0;
            Segment rep = first;
            int j = i;
            while (j < group.size()) {
                Segment s = group.get(j);
                double off = s.mid().x * nx + s.mid().y * ny;
                if (off - start > mergeDist) break;
                lengthSum += s.length;
                offsetSum += off * s.length;
                if (s.length > rep.length) rep = s;
                j++;
            }
            out.add(new LineCluster(offsetSum / lengthSum, rep.length, rep));
            i = j;
        }
        out.sort(Comparator.comparingDouble(LineCluster::weight).reversed());
        return out.size() > MAX_CLUSTERS ? new ArrayList<>(out.subList(0, MAX_CLUSTERS)) : out;
    }

    private static Quad quadFrom(LineCluster a1, LineCluster a2, LineCluster b1, LineCluster b2) {
        Point p1 = ContourQuadDetector.intersect(a1.asLine(), b1.asLine());
        Point p2 = ContourQuadDetector.intersect(a1.asLine(), b2.asLine());
        Point p3 = ContourQuadDetector.intersect(a2.asLine(), b2.asLine());
        Point p4 = ContourQuadDetector.intersect(a2.asLine(), b1.asLine());
        if (p1 == null || p2 == null || p3 == null || p4 == null) return null;
        return Quad.fromUnordered(new Point[]{p1, p2, p3, p4});
    }
}
