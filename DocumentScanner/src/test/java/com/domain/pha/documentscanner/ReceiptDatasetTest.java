package com.domain.pha.documentscanner;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.config.FileUtils;
import com.domain.pha.documentscanner.core.evaluation.CvatReceiptDataset;
import com.domain.pha.documentscanner.core.evaluation.CvatReceiptDataset.ReceiptSample;
import com.domain.pha.documentscanner.core.evaluation.DetectionEvaluator;
import com.domain.pha.documentscanner.core.evaluation.ReceiptBenchmark;
import com.domain.pha.documentscanner.core.manager.DocumentScannerManager;
import com.domain.pha.documentscanner.core.model.Quad;
import com.domain.pha.documentscanner.core.options.DocumentScannerOptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** CVAT receipt loader, polygon-to-quad reduction, IoU, and the real-photo benchmark (if downloaded). */
class ReceiptDatasetTest {

    @BeforeAll
    static void loadOpenCv() {
        new DocumentScannerManager(DocumentScannerConfig.defaults());
    }

    @Test
    void jaggedOutlineReducesToItsCorners() {
        // A 200x600 receipt with a torn (zig-zag) top edge and slightly bowed sides.
        Point[] poly = {
                new Point(100, 100), new Point(130, 92), new Point(160, 104), new Point(190, 95), new Point(220, 103),
                new Point(250, 94), new Point(300, 100), new Point(303, 400), new Point(300, 700),
                new Point(200, 702), new Point(100, 700), new Point(97, 400)};
        Quad q = CvatReceiptDataset.polygonToQuad(poly);
        Quad expected = new Quad(new Point(100, 100), new Point(300, 100), new Point(300, 700), new Point(100, 700));
        assertTrue(DetectionEvaluator.cornerError(q, expected) < 6, "got " + q);
    }

    @Test
    void iouOfIdenticalAndDisjointShapes() {
        Quad q = new Quad(new Point(10, 10), new Point(110, 10), new Point(110, 210), new Point(10, 210));
        assertEquals(1.0, ReceiptBenchmark.iou(q, q.points(), 300, 300), 0.02);
        Point[] other = {new Point(150, 10), new Point(250, 10), new Point(250, 210), new Point(150, 210)};
        assertEquals(0.0, ReceiptBenchmark.iou(q, other, 300, 300), 1e-9);
        Point[] half = {new Point(60, 10), new Point(160, 10), new Point(160, 210), new Point(60, 210)};
        assertEquals(1.0 / 3, ReceiptBenchmark.iou(q, half, 300, 300), 0.02);
    }

    @Test
    void loadsCvatExportAndDetectsSyntheticReceipt(@TempDir Path dir) throws Exception {
        Mat img = new Mat(900, 700, CvType.CV_8UC3, new Scalar(60, 70, 80));
        Point[] outline = {new Point(220, 80), new Point(480, 95), new Point(470, 820), new Point(210, 805)};
        Imgproc.fillPoly(img, List.of(new MatOfPoint(outline)), new Scalar(240, 240, 240));
        FileUtils.write(img, dir.resolve("images/0.jpg").toFile(), DocumentScannerOptions.JPEG, 95);
        Files.writeString(dir.resolve(CvatReceiptDataset.ANNOTATIONS_FILE), """
                <?xml version="1.0" encoding="utf-8"?>
                <annotations><version>1.1</version>
                  <image id="0" name="images/0.jpg" width="700" height="900">
                    <polygon label="receipt" source="manual" occluded="0" points="220,80;350,88;480,95;475,450;470,820;340,812;210,805;215,440" z_order="0"/>
                    <box label="total" xtl="300" ytl="700" xbr="450" ybr="730"/>
                  </image>
                </annotations>
                """);

        List<ReceiptSample> samples = CvatReceiptDataset.load(dir.toFile());
        assertEquals(1, samples.size());
        assertFalse(samples.get(0).cutOff());
        assertTrue(DetectionEvaluator.cornerError(samples.get(0).sample().truth(), Quad.fromUnordered(outline)) < 3);

        ReceiptBenchmark.Result r = ReceiptBenchmark.run("ANY", ReceiptBenchmark.defaultConfigs().get("ANY"), samples, null);
        assertTrue(r.rows().get(0).iou() > 0.9, r.table());
    }

    /** Runs only after {@code scripts/download_receipts_dataset.sh}; prints the comparison table. */
    @Test
    void kaggleReceiptsBenchmark() throws Exception {
        File dir = new File(System.getProperty("receipts.dataset", "datasets/ocr-receipts-text-detection"));
        assumeTrue(new File(dir, CvatReceiptDataset.ANNOTATIONS_FILE).isFile(), "Kaggle receipts dataset not downloaded");

        List<ReceiptSample> samples = CvatReceiptDataset.load(dir);
        assertEquals(20, samples.size());

        StringBuilder summary = new StringBuilder("\n== Kaggle receipts summary ==\n");
        ReceiptBenchmark.Result any = null;
        for (Map.Entry<String, DocumentScannerConfig> e : ReceiptBenchmark.defaultConfigs().entrySet()) {
            ReceiptBenchmark.Result r = ReceiptBenchmark.run(e.getKey(), e.getValue(), samples, null);
            System.out.println(r.table());
            summary.append(r.summaryLine()).append('\n');
            if (e.getKey().equals("ANY")) any = r;
        }
        System.out.println(summary);
        // Regression floor: 9/20 before the frame-aware selector fix (docs/datasets/kaggle-ocr-receipts.md).
        assertTrue(any.passed() >= 14, "ANY config regressed on real receipts:\n" + any.table());
    }
}
