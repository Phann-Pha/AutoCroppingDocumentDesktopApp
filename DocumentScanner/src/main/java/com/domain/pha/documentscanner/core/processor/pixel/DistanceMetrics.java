package com.domain.pha.documentscanner.core.processor.pixel;

import org.opencv.core.Point;

/**
 * Pixel distance measures (Lecture 03 - Distance Measures; Gonzalez &amp; Woods 2.5.3).
 * For p = (x, y) and q = (s, t):
 * <ul>
 *   <li>Euclidean   D_e(p,q) = sqrt((x-s)^2 + (y-t)^2)</li>
 *   <li>City-block  D_4(p,q) = |x-s| + |y-t|           (shortest 4-path)</li>
 *   <li>Chessboard  D_8(p,q) = max(|x-s|, |y-t|)       (shortest 8-path)</li>
 * </ul>
 */
public final class DistanceMetrics {
    private DistanceMetrics() {
    }

    public static double euclidean(Point p, Point q) {
        return Math.hypot(p.x - q.x, p.y - q.y);
    }

    public static double cityBlock(Point p, Point q) {
        return Math.abs(p.x - q.x) + Math.abs(p.y - q.y);
    }

    public static double chessboard(Point p, Point q) {
        return Math.max(Math.abs(p.x - q.x), Math.abs(p.y - q.y));
    }
}
