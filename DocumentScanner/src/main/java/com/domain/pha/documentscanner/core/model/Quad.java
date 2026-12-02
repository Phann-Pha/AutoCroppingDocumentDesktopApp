package com.domain.pha.documentscanner.core.model;

import com.domain.pha.documentscanner.core.processor.pixel.DistanceMetrics;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;

import java.util.Arrays;
import java.util.Comparator;

/** A quadrilateral with corners ordered top-left, top-right, bottom-right, bottom-left (clockwise). */
public final class Quad {
    private final Point tl, tr, br, bl;

    public Quad(Point tl, Point tr, Point br, Point bl) {
        this.tl = tl.clone();
        this.tr = tr.clone();
        this.br = br.clone();
        this.bl = bl.clone();
    }

    /**
     * Orders four arbitrary points clockwise around their centroid (image y-axis points down),
     * starting with the point closest to the image origin (min x+y).
     */
    public static Quad fromUnordered(Point[] pts) {
        if (pts.length != 4) throw new IllegalArgumentException("Need exactly 4 points, got " + pts.length);
        double cx = 0, cy = 0;
        for (Point p : pts) {
            cx += p.x / 4;
            cy += p.y / 4;
        }
        final double fx = cx, fy = cy;
        Point[] sorted = pts.clone();
        Arrays.sort(sorted, Comparator.comparingDouble(p -> Math.atan2(p.y - fy, p.x - fx)));
        int start = 0;
        for (int i = 1; i < 4; i++) {
            if (sorted[i].x + sorted[i].y < sorted[start].x + sorted[start].y) start = i;
        }
        return new Quad(sorted[start], sorted[(start + 1) % 4], sorted[(start + 2) % 4], sorted[(start + 3) % 4]);
    }

    /** Default frame inset by {@code fraction} of each dimension, for manual correction. */
    public static Quad inset(int width, int height, double fraction) {
        double dx = width * fraction, dy = height * fraction;
        return new Quad(new Point(dx, dy), new Point(width - dx, dy),
                new Point(width - dx, height - dy), new Point(dx, height - dy));
    }

    public Point tl() { return tl.clone(); }

    public Point tr() { return tr.clone(); }

    public Point br() { return br.clone(); }

    public Point bl() { return bl.clone(); }

    public Point[] points() {
        return new Point[]{tl.clone(), tr.clone(), br.clone(), bl.clone()};
    }

    public Point get(int i) {
        return points()[i];
    }

    public Quad with(int index, Point p) {
        Point[] pts = points();
        pts[index] = p.clone();
        return new Quad(pts[0], pts[1], pts[2], pts[3]);
    }

    public MatOfPoint2f toMat() {
        return new MatOfPoint2f(points());
    }

    public Quad scale(double factor) {
        return new Quad(mul(tl, factor), mul(tr, factor), mul(br, factor), mul(bl, factor));
    }

    public Quad clamp(int width, int height) {
        Point[] p = points();
        for (Point q : p) {
            q.x = Math.max(0, Math.min(width - 1, q.x));
            q.y = Math.max(0, Math.min(height - 1, q.y));
        }
        return new Quad(p[0], p[1], p[2], p[3]);
    }

    /** Mean length of top and bottom edges. */
    public double width() {
        return (DistanceMetrics.euclidean(tl, tr) + DistanceMetrics.euclidean(bl, br)) / 2;
    }

    /** Mean length of left and right edges. */
    public double height() {
        return (DistanceMetrics.euclidean(tl, bl) + DistanceMetrics.euclidean(tr, br)) / 2;
    }

    /** Long side / short side (>= 1). */
    public double aspectRatio() {
        double w = width(), h = height();
        double min = Math.min(w, h);
        return min <= 0 ? Double.POSITIVE_INFINITY : Math.max(w, h) / min;
    }

    public boolean isPortrait() {
        return height() > width();
    }

    /** Re-labels the corners as if the view were rotated 90 degrees, turning a portrait quad landscape. */
    public Quad rotatedLabels() {
        return new Quad(bl, tl, tr, br);
    }

    /** Shoelace formula. */
    public double area() {
        Point[] p = points();
        double s = 0;
        for (int i = 0; i < 4; i++) {
            Point a = p[i], b = p[(i + 1) % 4];
            s += a.x * b.y - b.x * a.y;
        }
        return Math.abs(s) / 2;
    }

    public boolean isConvex() {
        Point[] p = points();
        int sign = 0;
        for (int i = 0; i < 4; i++) {
            Point a = p[i], b = p[(i + 1) % 4], c = p[(i + 2) % 4];
            double cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x);
            int s = (int) Math.signum(cross);
            if (s == 0) return false;
            if (sign == 0) sign = s;
            else if (s != sign) return false;
        }
        return true;
    }

    /** Smallest and largest interior angle in degrees. */
    public double[] angleRange() {
        Point[] p = points();
        double min = 180, max = 0;
        for (int i = 0; i < 4; i++) {
            Point prev = p[(i + 3) % 4], cur = p[i], next = p[(i + 1) % 4];
            double ax = prev.x - cur.x, ay = prev.y - cur.y, bx = next.x - cur.x, by = next.y - cur.y;
            double cos = (ax * bx + ay * by) / (Math.hypot(ax, ay) * Math.hypot(bx, by));
            double deg = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos))));
            min = Math.min(min, deg);
            max = Math.max(max, deg);
        }
        return new double[]{min, max};
    }

    /** Largest Euclidean distance between corresponding corners. */
    public double maxCornerDistance(Quad other) {
        Point[] a = points(), b = other.points();
        double max = 0;
        for (int i = 0; i < 4; i++) max = Math.max(max, DistanceMetrics.euclidean(a[i], b[i]));
        return max;
    }

    public double meanCornerDistance(Quad other) {
        Point[] a = points(), b = other.points();
        double sum = 0;
        for (int i = 0; i < 4; i++) sum += DistanceMetrics.euclidean(a[i], b[i]);
        return sum / 4;
    }

    private static Point mul(Point p, double f) {
        return new Point(p.x * f, p.y * f);
    }

    @Override
    public String toString() {
        return String.format("Quad[TL(%.0f,%.0f) TR(%.0f,%.0f) BR(%.0f,%.0f) BL(%.0f,%.0f)]",
                tl.x, tl.y, tr.x, tr.y, br.x, br.y, bl.x, bl.y);
    }
}
