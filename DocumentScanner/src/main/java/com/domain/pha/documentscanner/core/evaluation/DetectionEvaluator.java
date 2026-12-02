package com.domain.pha.documentscanner.core.evaluation;

import com.domain.pha.documentscanner.core.config.FileUtils;
import com.domain.pha.documentscanner.core.manager.DocumentScannerManager;
import com.domain.pha.documentscanner.core.model.DetectionResult;
import com.domain.pha.documentscanner.core.model.Quad;
import com.domain.pha.documentscanner.core.options.DetectionMethod;
import com.domain.pha.documentscanner.exceptions.DocumentScannerException;
import org.opencv.core.Point;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Evaluates detection against ground truth: an image counts as correct when every detected
 * corner lies within {@code tolerancePx} (Euclidean distance) of the true corner.
 * <p>
 * Dataset format (for real, self-collected photos): a folder with the images and a
 * {@value #GROUND_TRUTH_FILE} file containing {@code file,x1,y1,x2,y2,x3,y3,x4,y4} per line
 * (corner order does not matter).
 */
public final class DetectionEvaluator {
    public static final String GROUND_TRUTH_FILE = "ground_truth.csv";

    private final DocumentScannerManager manager;

    public DetectionEvaluator(DocumentScannerManager manager) {
        this.manager = manager;
    }

    public EvaluationReport evaluate(List<LabeledSample> samples, double tolerancePx) {
        int correct = 0, wrong = 0, missing = 0, detected = 0;
        double errorSum = 0, millisSum = 0;
        Map<DetectionMethod, Integer> byMethod = new EnumMap<>(DetectionMethod.class);
        List<String> failures = new ArrayList<>();

        for (LabeledSample s : samples) {
            long t0 = System.nanoTime();
            Optional<DetectionResult> r = manager.detect(s.image());
            millisSum += (System.nanoTime() - t0) / 1e6;
            if (r.isEmpty()) {
                missing++;
                failures.add(s.name());
                continue;
            }
            detected++;
            double err = cornerError(r.get().quad(), s.truth());
            errorSum += err;
            if (err <= tolerancePx) {
                correct++;
                byMethod.merge(r.get().method(), 1, Integer::sum);
            } else {
                wrong++;
                failures.add(String.format("%s (%.0fpx)", s.name(), err));
            }
        }
        return new EvaluationReport(samples.size(), correct, wrong, missing, tolerancePx,
                detected == 0 ? 0 : errorSum / detected, samples.isEmpty() ? 0 : millisSum / samples.size(),
                byMethod, failures);
    }

    /**
     * Max corner distance, invariant to the 90-degree relabelling used for portrait cards:
     * the smallest error over the four cyclic corner correspondences.
     */
    public static double cornerError(Quad detected, Quad truth) {
        Point[] d = detected.points(), t = truth.points();
        double best = Double.MAX_VALUE;
        for (int shift = 0; shift < 4; shift++) {
            double max = 0;
            for (int i = 0; i < 4; i++) {
                Point a = d[(i + shift) % 4], b = t[i];
                max = Math.max(max, Math.hypot(a.x - b.x, a.y - b.y));
            }
            best = Math.min(best, max);
        }
        return best;
    }

    public static List<LabeledSample> loadDataset(File dir) throws DocumentScannerException {
        File csv = new File(dir, GROUND_TRUTH_FILE);
        List<String> lines;
        try {
            lines = Files.readAllLines(csv.toPath(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DocumentScannerException("Cannot read " + csv, e);
        }
        List<LabeledSample> samples = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("file")) continue;
            String[] f = trimmed.split(",");
            if (f.length < 9) throw new DocumentScannerException("Malformed line in " + csv + ": " + line);
            Point[] pts = new Point[4];
            for (int i = 0; i < 4; i++) {
                pts[i] = new Point(Double.parseDouble(f[1 + 2 * i].trim()), Double.parseDouble(f[2 + 2 * i].trim()));
            }
            samples.add(new LabeledSample(f[0].trim(), FileUtils.read(new File(dir, f[0].trim())), Quad.fromUnordered(pts)));
        }
        return samples;
    }

    public static void writeGroundTruth(File dir, List<LabeledSample> samples) throws IOException {
        try (PrintWriter w = new PrintWriter(new File(dir, GROUND_TRUTH_FILE), StandardCharsets.UTF_8)) {
            w.println("file,x1,y1,x2,y2,x3,y3,x4,y4");
            for (LabeledSample s : samples) {
                StringBuilder sb = new StringBuilder(s.name());
                for (Point p : s.truth().points()) sb.append(String.format(",%.1f,%.1f", p.x, p.y));
                w.println(sb);
            }
        }
    }
}
