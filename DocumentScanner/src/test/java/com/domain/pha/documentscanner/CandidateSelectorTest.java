package com.domain.pha.documentscanner;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.manager.DocumentScannerManager;
import com.domain.pha.documentscanner.core.model.DetectionResult;
import com.domain.pha.documentscanner.core.model.Quad;
import com.domain.pha.documentscanner.core.options.DetectionMethod;
import com.domain.pha.documentscanner.core.options.DocumentType;
import com.domain.pha.documentscanner.core.processor.CandidateSelector;
import com.domain.pha.documentscanner.core.processor.EdgeDetector;
import com.domain.pha.documentscanner.core.processor.QuadValidator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Scene: dark floor, a grey table running off the top-left of the photo, a white document on the
 * table. The table is a well-supported rectangle that contains the document; it must not be chosen.
 */
class CandidateSelectorTest {
    private static final Quad DOC = rect(150, 100, 450, 350);
    private static final Quad TABLE = rect(0, 0, 600, 450);  // top and left sides on the image border
    private static final Quad INNER = rect(200, 150, 400, 300); // e.g. a printed box on the document
    private static Mat scene;

    @BeforeAll
    static void setUp() {
        new DocumentScannerManager(DocumentScannerConfig.defaults()); // loads OpenCV
        scene = new Mat(600, 800, CvType.CV_8UC3, new Scalar(40, 40, 40));
        Imgproc.rectangle(scene, new Point(0, 0), new Point(600, 450), new Scalar(130, 130, 130), -1);
        Imgproc.rectangle(scene, new Point(150, 100), new Point(450, 350), new Scalar(245, 245, 245), -1);
        Imgproc.rectangle(scene, new Point(200, 150), new Point(400, 300), new Scalar(200, 200, 200), 2);
    }

    private static Quad rect(double x0, double y0, double x1, double y1) {
        return new Quad(new Point(x0, y0), new Point(x1, y0), new Point(x1, y1), new Point(x0, y1));
    }

    private static QuadValidator validator(DocumentType type) {
        DocumentScannerConfig cfg = DocumentScannerConfig.defaults().toBuilder().setDocumentType(type).build();
        Mat gray = new Mat();
        Imgproc.cvtColor(scene, gray, Imgproc.COLOR_BGR2GRAY);
        return new QuadValidator(cfg, EdgeDetector.dilate(EdgeDetector.canny(gray, 50, 150), 3, 2), scene);
    }

    @Test
    void borderSidesGetCreditOnlyForUnconstrainedDocuments() {
        double any = validator(DocumentType.ANY).edgeSupport(TABLE);
        double card = validator(DocumentType.ID_CARD).edgeSupport(TABLE);
        assertTrue(any > 0.6, "visible sides are strong, border sides should be credited: " + any);
        assertTrue(card < 0.6, "fixed-ratio documents keep the old penalty: " + card);
    }

    @Test
    void fullyVisibleDocumentIsNotSwappedForTheSurfaceRunningOffFrame() {
        QuadValidator v = validator(DocumentType.ANY);
        assertTrue(v.boundaryContrast(TABLE) > 0.35 && v.edgeSupport(TABLE) > 0.6,
                "precondition: the table passes the support/contrast guards, so only the frame rule can reject it");
        DetectionResult doc = new DetectionResult(DOC, DetectionMethod.CONTOUR, 0.87);
        DetectionResult table = new DetectionResult(TABLE, DetectionMethod.CONTOUR, 0.80);
        assertSame(doc, CandidateSelector.select(List.of(doc, table), v, 0).orElseThrow());
    }

    @Test
    void innerPrintedBoxStillGrowsToTheDocument() {
        QuadValidator v = validator(DocumentType.ANY);
        DetectionResult inner = new DetectionResult(INNER, DetectionMethod.HOUGH, 0.85);
        DetectionResult doc = new DetectionResult(DOC, DetectionMethod.CONTOUR, 0.75);
        DetectionResult table = new DetectionResult(TABLE, DetectionMethod.CONTOUR, 0.74);
        assertEquals(DOC.toString(), CandidateSelector.select(List.of(inner, doc, table), v, 0).orElseThrow().quad().toString());
    }

    @Test
    void lowContrastOuterIsRejected() {
        // Same grey on both sides of the outer outline: lines on the table, not an object boundary.
        Mat flat = new Mat(600, 800, CvType.CV_8UC3, new Scalar(130, 130, 130));
        Imgproc.rectangle(flat, new Point(150, 100), new Point(450, 350), new Scalar(245, 245, 245), -1);
        Imgproc.rectangle(flat, new Point(100, 60), new Point(520, 400), new Scalar(110, 110, 110), 2);
        Mat gray = new Mat();
        Imgproc.cvtColor(flat, gray, Imgproc.COLOR_BGR2GRAY);
        DocumentScannerConfig cfg = DocumentScannerConfig.defaults().toBuilder().setDocumentType(DocumentType.ANY).build();
        QuadValidator v = new QuadValidator(cfg, EdgeDetector.dilate(EdgeDetector.canny(gray, 20, 60), 3, 2), flat);

        DetectionResult doc = new DetectionResult(DOC, DetectionMethod.CONTOUR, 0.87);
        DetectionResult lines = new DetectionResult(rect(100, 60, 520, 400), DetectionMethod.HOUGH, 0.80);
        assertTrue(v.edgeSupport(lines.quad()) > 0.6, "precondition: drawn outline is edge-supported");
        assertSame(doc, CandidateSelector.select(List.of(doc, lines), v, 0).orElseThrow());
    }
}
