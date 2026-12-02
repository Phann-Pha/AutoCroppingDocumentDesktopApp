package com.domain.pha.documentscanner;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.evaluation.LabeledSample;
import com.domain.pha.documentscanner.core.evaluation.SyntheticCardGenerator;
import com.domain.pha.documentscanner.core.evaluation.SyntheticCardGenerator.Difficulty;
import com.domain.pha.documentscanner.core.manager.DocumentScannerManager;
import com.domain.pha.documentscanner.core.processor.EdgeDetector;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** Generator reproducibility, capture-artifact stage and contrast-adaptive Canny thresholds. */
class CaptureRobustnessTest {
    @BeforeAll
    static void setUp() {
        new DocumentScannerManager(DocumentScannerConfig.defaults()); // loads OpenCV
    }

    private static double diff(Mat a, Mat b) {
        return Core.norm(a, b, Core.NORM_L1);
    }

    @Test
    void sameSeedGivesSameImagesWhateverRanBefore() {
        Mat first = new SyntheticCardGenerator(11).generate("a.jpg", 320, 240, Difficulty.HARD).image();
        Core.randn(new Mat(50, 50, CvType.CV_32F), 0, 1); // advances OpenCV's global RNG
        Mat second = new SyntheticCardGenerator(11).generate("a.jpg", 320, 240, Difficulty.HARD).image();
        assertEquals(0, diff(first, second));
    }

    @Test
    void captureArtifactsChangeOnlyThePixels() {
        LabeledSample plain = new SyntheticCardGenerator(5).generate("a.jpg", 320, 240, Difficulty.NORMAL);
        LabeledSample degraded = new SyntheticCardGenerator(5).withCaptureArtifacts(5).generate("a.jpg", 320, 240, Difficulty.NORMAL);
        assertEquals(plain.truth().toString(), degraded.truth().toString());
        assertNotEquals(0, diff(plain.image(), degraded.image()));
    }

    @Test
    void contrastFactorScalesOnlyLowContrastPhotos() {
        Mat normal = gradient(0, 255);
        Mat flat = gradient(100, 160);   // range 60 -> 0.5
        Mat veryFlat = gradient(120, 140);
        assertEquals(1.0, EdgeDetector.contrastFactor(normal), 1e-9);
        assertEquals(0.5, EdgeDetector.contrastFactor(flat), 0.03);
        assertEquals(0.5, EdgeDetector.contrastFactor(veryFlat), 1e-9, "clamped");
    }

    private static Mat gradient(int from, int to) {
        Mat m = new Mat(100, 256, CvType.CV_8UC1, new Scalar(0));
        for (int x = 0; x < 256; x++) {
            double v = from + (to - from) * x / 255.0;
            m.colRange(x, x + 1).setTo(new Scalar(Math.round(v)));
        }
        return m;
    }
}
