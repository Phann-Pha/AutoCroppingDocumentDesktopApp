package com.domain.pha.documentscanner;

import com.domain.pha.documentscanner.core.model.Quad;
import org.junit.jupiter.api.Test;
import org.opencv.core.Point;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuadTest {

    @Test
    void ordersCornersClockwiseFromTopLeft() {
        Quad q = Quad.fromUnordered(new Point[]{
                new Point(100, 80), new Point(10, 90), new Point(15, 5), new Point(95, 10)});
        assertEquals(new Point(15, 5), q.tl());
        assertEquals(new Point(95, 10), q.tr());
        assertEquals(new Point(100, 80), q.br());
        assertEquals(new Point(10, 90), q.bl());
    }

    @Test
    void geometry() {
        Quad q = new Quad(new Point(0, 0), new Point(160, 0), new Point(160, 100), new Point(0, 100));
        assertEquals(16000, q.area(), 1e-9);
        assertEquals(1.6, q.aspectRatio(), 1e-9);
        assertTrue(q.isConvex());
        assertFalse(q.isPortrait());
        assertTrue(q.rotatedLabels().isPortrait());
    }

    @Test
    void detectsNonConvex() {
        Quad bowtie = new Quad(new Point(0, 0), new Point(100, 100), new Point(100, 0), new Point(0, 100));
        assertFalse(bowtie.isConvex());
    }
}
