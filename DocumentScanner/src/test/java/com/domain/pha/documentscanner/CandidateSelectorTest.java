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

    /**
     * Card (light grey) whose left edge lies on a white sheet, so that edge is faint, with a grey
     * photo box printed 20 px inside it. The inner quad (photo-box line as left side) scores higher,
     * but the slightly larger, fully supported, sharp quad is the card.
     */
    @Test
    void faintCardEdgeWinsOverParallelPrintedLine() {
        Mat img = new Mat(700, 1000, CvType.CV_8UC3, new Scalar(70, 60, 50));
        Imgproc.rectangle(img, new Point(0, 100), new Point(340, 650), new Scalar(248, 248, 248), -1); // white sheet
        Imgproc.rectangle(img, new Point(300, 200), new Point(728, 470), new Scalar(212, 214, 216), -1); // card
        Imgproc.rectangle(img, new Point(320, 240), new Point(450, 430), new Scalar(150, 150, 150), -1); // photo box
        QuadValidator v = idCardValidator(img);
        Quad card = rect(300, 200, 728, 470), inner = rect(320, 200, 728, 470);
        DetectionResult wrong = new DetectionResult(inner, DetectionMethod.HOUGH, 0.80);
        DetectionResult right = new DetectionResult(card, DetectionMethod.HOUGH, 0.72);
        assertTrue(v.edgeSupport(card) >= 0.9, "precondition: faint edge is still edge-supported " + v.edgeSupport(card));
        assertEquals(card.toString(), CandidateSelector.select(List.of(wrong, right), v, 85.60 / 53.98).orElseThrow().quad().toString());
    }

    /**
     * Same card and printed photo box, but the whole photo has horizontal motion blur: every edge,
     * the card's own included, is a ramp, so the card fails the absolute sharpness test that is
     * meant for drop-shadow rims. Judged relative to the (equally blurred) inner quad it is accepted.
     */
    @Test
    void blurredCardEdgeWinsOverParallelPrintedLine() {
        Mat img = new Mat(700, 1000, CvType.CV_8UC3, new Scalar(70, 60, 50));
        Imgproc.rectangle(img, new Point(300, 200), new Point(728, 470), new Scalar(212, 214, 216), -1); // card
        Imgproc.rectangle(img, new Point(320, 240), new Point(450, 430), new Scalar(150, 150, 150), -1); // photo box
        Mat kernel = new Mat(1, 9, CvType.CV_32F, new Scalar(1.0 / 9));
        Imgproc.filter2D(img, img, -1, kernel);
        Imgproc.GaussianBlur(img, img, new org.opencv.core.Size(0, 0), 1.5);
        QuadValidator v = idCardValidator(img);
        Quad card = rect(300, 200, 728, 470), inner = rect(320, 200, 728, 470);
        assertTrue(v.edgeSupport(card) >= 0.9, "precondition: blurred card edge is still edge-supported " + v.edgeSupport(card));
        assertTrue(v.edgeSharpness(card) < 0.7, "precondition: blur makes the card edge fail the absolute test " + v.edgeSharpness(card));
        DetectionResult wrong = new DetectionResult(inner, DetectionMethod.HOUGH, 0.80);
        DetectionResult right = new DetectionResult(card, DetectionMethod.HOUGH, 0.72);
        assertEquals(card.toString(), CandidateSelector.select(List.of(wrong, right), v, 85.60 / 53.98).orElseThrow().quad().toString());
    }

    private static Mat shadowScene(int blur) {
        Mat img = new Mat(700, 1000, CvType.CV_8UC3, new Scalar(120, 120, 120));
        Mat shadow = Mat.zeros(700, 1000, CvType.CV_8UC1);
        Imgproc.rectangle(shadow, new Point(316, 216), new Point(744, 486), new Scalar(255), -1);
        Imgproc.GaussianBlur(shadow, shadow, new org.opencv.core.Size(blur, blur), 0);
        Mat alpha = new Mat();
        shadow.convertTo(alpha, CvType.CV_32F, 1 / 255.0);
        for (int y = 0; y < 700; y++) {
            for (int x = 0; x < 1000; x++) {
                double a = alpha.get(y, x)[0];
                if (a <= 0) continue;
                double val = 120 * (1 - a) + 40 * a;
                img.put(y, x, val, val, val);
            }
        }
        Imgproc.rectangle(img, new Point(300, 200), new Point(728, 470), new Scalar(225, 228, 230), -1);
        return img;
    }

    /**
     * A card with a soft drop shadow (offset 16 px). The quad on the shadow's outer rim is slightly
     * larger and fully edge-supported, but the rim is a soft ramp, so the card must not grow into it.
     */
    @Test
    void cardDoesNotGrowIntoItsDropShadow() {
        Mat img = shadowScene(19);
        QuadValidator v = idCardValidator(img);
        Quad card = rect(300, 200, 728, 470), withShadow = rect(300, 200, 744, 486);
        assertTrue(v.edgeSupport(withShadow) >= 0.9, "precondition: only the sharpness test can reject it");
        assertTrue(v.edgeSharpness(withShadow) < 0.7, "shadow rim should be soft: " + v.edgeSharpness(withShadow));
        assertTrue(v.edgeSharpness(card) > 0.7, "card edge should be sharp: " + v.edgeSharpness(card));
        DetectionResult right = new DetectionResult(card, DetectionMethod.CONTOUR, 0.80);
        DetectionResult wrong = new DetectionResult(withShadow, DetectionMethod.HOUGH, 0.78);
        // No target ratio: the shadow quad's ratio would also be rejected, and this test is about sharpness.
        assertSame(right, CandidateSelector.select(List.of(right, wrong), v, 0).orElseThrow());
    }

    private static QuadValidator idCardValidator(Mat img) {
        Mat gray = new Mat();
        Imgproc.cvtColor(img, gray, Imgproc.COLOR_BGR2GRAY);
        Mat edges = EdgeDetector.canny(gray, 20, 60);
        org.opencv.core.Core.bitwise_or(edges, EdgeDetector.colorCanny(img, 20, 60), edges);
        return new QuadValidator(DocumentScannerConfig.defaults(), EdgeDetector.dilate(edges, 3, 2), img);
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
