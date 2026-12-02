package com.domain.pha.documentscanner;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.manager.DocumentScannerManager;
import com.domain.pha.documentscanner.core.model.Quad;
import com.domain.pha.documentscanner.core.processor.EdgeDetector;
import com.domain.pha.documentscanner.core.processor.QuadValidator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Intrinsic-image edge classification: a shadow multiplies the table colour (I = A x S), so its rim
 * keeps the chromaticity; the card boundary is an albedo change and does not.
 */
class ShadingEdgeTest {
    private static final Quad CARD = rect(300, 200, 728, 470);
    private static final Quad CARD_WITH_SHADOW = rect(300, 200, 760, 502); // right and bottom sides on the shadow rim
    private static Mat scene;
    private static QuadValidator validator;

    @BeforeAll
    static void setUp() {
        new DocumentScannerManager(DocumentScannerConfig.defaults()); // loads OpenCV
        scene = new Mat(700, 1000, CvType.CV_8UC3, new Scalar(60, 100, 150)); // brown table (BGR)
        Mat shadowMask = Mat.zeros(700, 1000, CvType.CV_8UC1);
        Imgproc.rectangle(shadowMask, new Point(332, 232), new Point(760, 502), new Scalar(255), -1);
        Mat shadowed = new Mat();
        scene.convertTo(shadowed, -1, 0.55, 0); // same factor on every channel: pure shading
        shadowed.copyTo(scene, shadowMask);
        Imgproc.rectangle(scene, new Point(300, 200), new Point(728, 470), new Scalar(225, 215, 200), -1); // bluish card

        Mat gray = new Mat();
        Imgproc.cvtColor(scene, gray, Imgproc.COLOR_BGR2GRAY);
        Mat edges = EdgeDetector.canny(gray, 20, 60);
        Core.bitwise_or(edges, EdgeDetector.colorCanny(scene, 20, 60), edges);
        validator = new QuadValidator(DocumentScannerConfig.defaults(), EdgeDetector.dilate(edges, 3, 2), scene);
    }

    private static Quad rect(double x0, double y0, double x1, double y1) {
        return new Quad(new Point(x0, y0), new Point(x1, y0), new Point(x1, y1), new Point(x0, y1));
    }

    @Test
    void cardBoundaryIsAnAlbedoEdge() {
        assertEquals(0, validator.shadingSideCount(CARD));
    }

    @Test
    void shadowRimIsAShadingEdge() {
        assertEquals(2, validator.shadingSideCount(CARD_WITH_SHADOW));
    }
}
