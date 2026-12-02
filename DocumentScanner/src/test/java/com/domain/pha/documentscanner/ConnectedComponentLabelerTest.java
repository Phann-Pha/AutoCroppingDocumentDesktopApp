package com.domain.pha.documentscanner;

import com.domain.pha.documentscanner.core.processor.pixel.ConnectedComponentLabeler;
import com.domain.pha.documentscanner.core.processor.pixel.ConnectedComponentLabeler.Connectivity;
import com.domain.pha.documentscanner.core.processor.pixel.DistanceMetrics;
import org.junit.jupiter.api.Test;
import org.opencv.core.Point;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Examples taken from Lecture 02 (connected components) and Lecture 03 (distance measures). */
class ConnectedComponentLabelerTest {

    // Lecture 02: "3 4-connected components of S" / the diagonal pixel joins under 8-connectivity
    private static final byte[] LECTURE_S = {
            1, 0, 1, 1,
            1, 0, 1, 0,
            0, 0, 0, 1};

    @Test
    void fourConnectivityFindsThreeComponents() {
        var r = ConnectedComponentLabeler.label(LECTURE_S, 4, 3, Connectivity.FOUR);
        assertEquals(3, r.count());
    }

    @Test
    void eightConnectivityFindsTwoComponents() {
        var r = ConnectedComponentLabeler.label(LECTURE_S, 4, 3, Connectivity.EIGHT);
        assertEquals(2, r.count());
        assertEquals(4, r.areas()[r.largestLabel()]);
    }

    @Test
    void equivalentLabelsAreMerged() {
        // U-shape: the two arms get different provisional labels that must be merged on the last row
        byte[] u = {
                1, 0, 1,
                1, 0, 1,
                1, 1, 1};
        var r = ConnectedComponentLabeler.label(u, 3, 3, Connectivity.FOUR);
        assertEquals(1, r.count());
        assertEquals(7, r.areas()[1]);
    }

    @Test
    void distanceMeasures() {
        Point p = new Point(0, 0), q = new Point(3, 4);
        assertEquals(5.0, DistanceMetrics.euclidean(p, q), 1e-9);
        assertEquals(7.0, DistanceMetrics.cityBlock(p, q), 1e-9);
        assertEquals(4.0, DistanceMetrics.chessboard(p, q), 1e-9);
    }
}
