package com.domain.pha.documentscanner.core.processor;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Several orientation pairs are tried, so a tilted card is not hidden by axis-aligned clutter. */
class HoughOrientationPairsTest {

    private static void peak(double[] h, int angle, double height) {
        for (int d = -3; d <= 3; d++) h[Math.floorMod(angle + d, 180)] += height * (4 - Math.abs(d)) / 4;
    }

    @Test
    void weakerTiltedDirectionIsStillPaired() {
        double[] h = new double[180];
        peak(h, 0, 1000);   // long paper / table edges
        peak(h, 90, 800);
        peak(h, 28, 300);   // the card, rotated 28 degrees
        peak(h, 118, 250);
        List<int[]> pairs = HoughQuadDetector.orientationPairs(h);
        assertTrue(pairs.size() >= 2, "expected the card's direction pair too");
        assertArrayEquals(new int[]{0, 90}, pairs.get(0));
        assertArrayEquals(new int[]{28, 118}, pairs.get(1));
    }

    @Test
    void neighbouringBinsOfOnePeakAreNotSeparatePairs() {
        double[] h = new double[180];
        peak(h, 45, 1000);
        peak(h, 135, 900);
        List<int[]> pairs = HoughQuadDetector.orientationPairs(h);
        assertEquals(1, pairs.size());
        assertArrayEquals(new int[]{45, 135}, pairs.get(0));
    }
}
