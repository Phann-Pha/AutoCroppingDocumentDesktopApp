package com.domain.pha.documentscanner;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.evaluation.DetectionEvaluator;
import com.domain.pha.documentscanner.core.evaluation.EvaluationReport;
import com.domain.pha.documentscanner.core.evaluation.LabeledSample;
import com.domain.pha.documentscanner.core.evaluation.SyntheticCardGenerator;
import com.domain.pha.documentscanner.core.evaluation.SyntheticCardGenerator.Difficulty;
import com.domain.pha.documentscanner.core.manager.DocumentScannerManager;
import com.domain.pha.documentscanner.core.manager.ScanResult;
import com.domain.pha.documentscanner.core.options.DetectionMethod;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end pipeline accuracy on generated mock-card photos (proposal 3.4). */
class DocumentScannerManagerTest {
    private static DocumentScannerManager manager;

    @BeforeAll
    static void setUp() {
        manager = new DocumentScannerManager(DocumentScannerConfig.defaults());
    }

    @Test
    void cropsToIdCardProportions() {
        LabeledSample s = new SyntheticCardGenerator(7).generate("one.jpg", 1280, 960, Difficulty.EASY);
        ScanResult r = manager.scan(s.image());
        assertTrue(r.isAutoDetected(), "card should be detected");
        assertEquals(1012, r.cropped().cols());
        assertEquals(638, r.cropped().rows());
        assertTrue(DetectionEvaluator.cornerError(r.quad(), s.truth()) < 12);
        assertFalse(r.stages().isEmpty());
    }

    @Test
    void blankImageFallsBackToManualFrame() {
        Mat blank = new Mat(600, 800, CvType.CV_8UC3, new Scalar(128, 128, 128));
        ScanResult r = manager.scan(blank);
        assertEquals(DetectionMethod.FAILED, r.method());
        assertNull(r.cropped());
        assertTrue(manager.adjust(r, r.quad()).hasCrop());
    }

    @Test
    void easyAndNormalAccuracy() {
        report("EASY", Difficulty.EASY, 30, 0.90);
        report("NORMAL", Difficulty.NORMAL, 40, 0.70);
    }

    @Test
    void hardAccuracy() {
        report("HARD", Difficulty.HARD, 40, 0.50);
    }

    private static void report(String label, Difficulty d, int n, double minAccuracy) {
        List<LabeledSample> samples = new SyntheticCardGenerator(42 + d.ordinal()).generate(n, 1280, 960, d);
        EvaluationReport report = new DetectionEvaluator(manager).evaluate(samples, 12);
        System.out.println("=== " + label + " ===\n" + report.summary());
        assertTrue(report.accuracy() >= minAccuracy,
                label + " accuracy " + report.accuracy() + " below " + minAccuracy);
    }
}
