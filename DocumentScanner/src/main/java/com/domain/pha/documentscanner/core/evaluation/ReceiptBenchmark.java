package com.domain.pha.documentscanner.core.evaluation;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.config.FileUtils;
import com.domain.pha.documentscanner.core.evaluation.CvatReceiptDataset.ReceiptSample;
import com.domain.pha.documentscanner.core.manager.DocumentScannerManager;
import com.domain.pha.documentscanner.core.manager.ScanResult;
import com.domain.pha.documentscanner.core.model.Quad;
import com.domain.pha.documentscanner.core.options.DetectionMethod;
import com.domain.pha.documentscanner.core.options.DocumentScannerOptions;
import com.domain.pha.documentscanner.core.options.DocumentType;
import com.domain.pha.documentscanner.exceptions.DocumentScannerException;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs the scanner on real receipt photos ({@link CvatReceiptDataset}) under several
 * configurations and scores each detection against the annotated outline.
 * <p>
 * Pixel corner error is not comparable across this dataset (photos range from 450 to 4032 px),
 * and receipts are often curled or torn, so the main metric is the IoU between the detected
 * quadrilateral and the annotated polygon. Corner error is reported normalised by the image
 * diagonal.
 */
public final class ReceiptBenchmark {
    /** IoU at or above which a detection counts as a usable crop. */
    public static final double IOU_PASS = 0.85;
    private static final int MASK_SIZE = 1000;

    /** Per-image outcome. {@code iou} and {@code cornerErrPct} are 0 / NaN when nothing was detected. */
    public record Row(String image, boolean cutOff, DetectionMethod method, double score, double iou,
                      double cornerErrPct, long millis) {
        public boolean detected() {
            return method != DetectionMethod.FAILED;
        }

        public boolean pass() {
            return iou >= IOU_PASS;
        }
    }

    public record Result(String configName, List<Row> rows) {
        public long detected() {
            return rows.stream().filter(Row::detected).count();
        }

        public long passed() {
            return rows.stream().filter(Row::pass).count();
        }

        /** Mean IoU over all images (missed images count as 0). */
        public double meanIou() {
            return rows.stream().mapToDouble(Row::iou).average().orElse(0);
        }

        public double medianCornerErrPct() {
            double[] v = rows.stream().filter(Row::detected).mapToDouble(Row::cornerErrPct).sorted().toArray();
            if (v.length == 0) return Double.NaN;
            return v.length % 2 == 1 ? v[v.length / 2] : (v[v.length / 2 - 1] + v[v.length / 2]) / 2;
        }

        public double meanMillis() {
            return rows.stream().mapToLong(Row::millis).average().orElse(0);
        }

        public String summaryLine() {
            int n = rows.size();
            return String.format("%-22s detected %2d/%d   IoU>=%.2f %2d/%d (%5.1f%%)   mean IoU %.3f   median corner err %5.2f%% diag   %4.0f ms",
                    configName, detected(), n, IOU_PASS, passed(), n, n == 0 ? 0 : 100.0 * passed() / n,
                    meanIou(), medianCornerErrPct(), meanMillis());
        }

        public String table() {
            StringBuilder sb = new StringBuilder("== " + configName + " ==\n");
            sb.append(String.format("%-16s %-7s %-8s %6s %6s %9s %6s%n", "image", "cutoff", "method", "score", "IoU", "corner%", "ms"));
            for (Row r : rows) {
                sb.append(String.format("%-16s %-7s %-8s %6.2f %6.3f %9s %6d%s%n", r.image(), r.cutOff() ? "yes" : "",
                        r.method(), r.score(), r.iou(), r.detected() ? String.format("%.2f", r.cornerErrPct()) : "-",
                        r.millis(), r.pass() ? "" : "   <-- fail"));
            }
            return sb.append(summaryLine()).append('\n').toString();
        }
    }

    /**
     * Configurations compared by default. The receipt aspect ratio (roughly 1:2 to 1:4) fails the
     * ID-card and A4 ratio checks, so those rows show how strict validation behaves on other documents.
     */
    public static Map<String, DocumentScannerConfig> defaultConfigs() {
        DocumentScannerConfig base = DocumentScannerConfig.defaults().toBuilder()
                .setKeepDebugStages(false).setAutoLandscape(false).setOutputWidth(0).build();
        Map<String, DocumentScannerConfig> m = new LinkedHashMap<>();
        m.put("ANY", base.toBuilder().setDocumentType(DocumentType.ANY).build());
        m.put("ANY (contour only)", base.toBuilder().setDocumentType(DocumentType.ANY).setHoughFallback(false).build());
        m.put("A4_PAPER", base.toBuilder().setDocumentType(DocumentType.A4_PAPER).build());
        m.put("ID_CARD (app default)", base.toBuilder().setDocumentType(DocumentType.ID_CARD).build());
        return m;
    }

    /**
     * @param overlayDir if not null, writes {@code <config>/<image>_overlay.jpg} (green = annotated
     *                   polygon, yellow = 4-corner ground truth, red = detection) and the crop
     */
    public static Result run(String configName, DocumentScannerConfig config, List<ReceiptSample> samples,
                             File overlayDir) throws DocumentScannerException {
        DocumentScannerManager manager = new DocumentScannerManager(config);
        List<Row> rows = new ArrayList<>();
        File dir = overlayDir == null ? null : new File(overlayDir, configName.replaceAll("[^A-Za-z0-9_]+", "_"));
        for (ReceiptSample s : samples) {
            Mat image = s.sample().image();
            ScanResult r = manager.scan(image);
            boolean found = r.method() != DetectionMethod.FAILED;
            double iou = found ? iou(r.quad(), s.polygon(), image.cols(), image.rows()) : 0;
            double diag = Math.hypot(image.cols(), image.rows());
            double err = found ? 100 * DetectionEvaluator.cornerError(r.quad(), s.sample().truth()) / diag : Double.NaN;
            rows.add(new Row(new File(s.name()).getName(), s.cutOff(), r.method(), r.score(), iou, err, r.processingMillis()));
            if (dir != null) writeOverlay(dir, s, found ? r : null);
        }
        return new Result(configName, rows);
    }

    /** Intersection over union of a quadrilateral and a polygon, rasterised at most {@value #MASK_SIZE} px. */
    public static double iou(Quad quad, Point[] polygon, int width, int height) {
        double s = Math.min(1.0, (double) MASK_SIZE / Math.max(width, height));
        int w = (int) Math.ceil(width * s), h = (int) Math.ceil(height * s);
        Mat a = mask(quad.points(), s, w, h), b = mask(polygon, s, w, h);
        Mat inter = new Mat(), union = new Mat();
        Core.bitwise_and(a, b, inter);
        Core.bitwise_or(a, b, union);
        int u = Core.countNonZero(union);
        return u == 0 ? 0 : (double) Core.countNonZero(inter) / u;
    }

    private static Mat mask(Point[] pts, double s, int w, int h) {
        Mat m = Mat.zeros(h, w, CvType.CV_8UC1);
        Point[] scaled = Arrays.stream(pts).map(p -> new Point(p.x * s, p.y * s)).toArray(Point[]::new);
        Imgproc.fillPoly(m, List.of(new MatOfPoint(scaled)), new Scalar(255));
        return m;
    }

    private static void writeOverlay(File dir, ReceiptSample s, ScanResult r) throws DocumentScannerException {
        Mat vis = s.sample().image().clone();
        int t = Math.max(2, vis.cols() / 300);
        Imgproc.polylines(vis, List.of(new MatOfPoint(s.polygon())), true, new Scalar(0, 200, 0), t);
        Imgproc.polylines(vis, List.of(new MatOfPoint(s.sample().truth().points())), true, new Scalar(0, 220, 255), t);
        if (r != null) Imgproc.polylines(vis, List.of(new MatOfPoint(r.quad().points())), true, new Scalar(0, 0, 255), t + 1);
        String base = new File(s.name()).getName().replaceFirst("\\.[^.]+$", "");
        FileUtils.write(vis, new File(dir, base + "_overlay.jpg"), DocumentScannerOptions.JPEG, 85);
        if (r != null && r.hasCrop()) FileUtils.write(r.cropped(), new File(dir, base + "_crop.jpg"), DocumentScannerOptions.JPEG, 90);
    }
}
