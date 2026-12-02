package com.domain.pha.documentscanner.core.processor;

import com.domain.pha.documentscanner.core.model.Quad;
import org.opencv.core.Point;

/**
 * Final local refinement ("side snapping") of the chosen quad.
 * <p>
 * Candidate quads can sit a few pixels off the true boundary: on the outer border of a drop
 * shadow, on the arc of a rounded corner, or on a slightly mis-merged Hough line. For each side,
 * both endpoints are shifted independently along the side's normal within +/-{@code RANGE} px and
 * the position with the strongest narrow inside/outside colour gradient is kept (a 1-D search for
 * the step edge, i.e. the maximum of a first-derivative mask across the boundary). Adjacent
 * refined sides are then intersected to give the corners.
 */
public final class QuadRefiner {
    private static final int RANGE = 6;
    private static final double PROBE = 2.0;

    private QuadRefiner() {
    }

    public static Quad snap(Quad quad, QuadValidator validator) {
        Point[] c = quad.points();
        Point centroid = QuadValidator.centroid(c);
        double[][] lines = new double[4][];
        for (int i = 0; i < 4; i++) {
            Point a = c[i], b = c[(i + 1) % 4];
            double len = Math.hypot(b.x - a.x, b.y - a.y);
            if (len < 20) return quad;
            double nx = -(b.y - a.y) / len, ny = (b.x - a.x) / len;
            double best = validator.sideContrast(a, b, PROBE, centroid);
            int bestDa = 0, bestDb = 0;
            for (int da = -RANGE; da <= RANGE; da++) {
                for (int db = -RANGE; db <= RANGE; db++) {
                    if (da == 0 && db == 0) continue;
                    Point a2 = new Point(a.x + nx * da, a.y + ny * da);
                    Point b2 = new Point(b.x + nx * db, b.y + ny * db);
                    double s = validator.sideContrast(a2, b2, PROBE, centroid);
                    // prefer the smaller move on (near-)ties
                    if (s > best * 1.02 || (s >= best * 0.98 && Math.abs(da) + Math.abs(db) < Math.abs(bestDa) + Math.abs(bestDb) && s >= best)) {
                        best = s;
                        bestDa = da;
                        bestDb = db;
                    }
                }
            }
            Point a2 = new Point(a.x + nx * bestDa, a.y + ny * bestDa);
            Point b2 = new Point(b.x + nx * bestDb, b.y + ny * bestDb);
            double l2 = Math.hypot(b2.x - a2.x, b2.y - a2.y);
            lines[i] = new double[]{(b2.x - a2.x) / l2, (b2.y - a2.y) / l2, a2.x, a2.y};
        }
        Point[] out = new Point[4];
        for (int i = 0; i < 4; i++) {
            Point p = ContourQuadDetector.intersect(lines[(i + 3) % 4], lines[i]);
            if (p == null) return quad;
            out[i] = p;
        }
        Quad refined = new Quad(out[0], out[1], out[2], out[3]);
        return refined.isConvex() && refined.maxCornerDistance(quad) < 4 * RANGE ? refined : quad;
    }
}
