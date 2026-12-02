package com.domain.pha.documentscanner.core.evaluation;

import com.domain.pha.documentscanner.core.options.DetectionMethod;

import java.util.List;
import java.util.Map;

/**
 * Detection accuracy summary (proposal 3.4).
 *
 * @param total          number of evaluated images
 * @param correct        detected automatically with every corner within the tolerance
 * @param detectedWrong  a quad was found, but at least one corner is outside the tolerance
 * @param notDetected    nothing found (user must place corners)
 * @param tolerancePx    corner tolerance (Euclidean, px)
 * @param meanCornerErr  mean corner error over automatically detected images (px)
 * @param byMethod       successful detections per method
 * @param failures       names of images that need manual correction
 */
public record EvaluationReport(int total, int correct, int detectedWrong, int notDetected, double tolerancePx,
                               double meanCornerErr, double meanMillis, Map<DetectionMethod, Integer> byMethod,
                               List<String> failures) {

    public double accuracy() {
        return total == 0 ? 0 : (double) correct / total;
    }

    public int needsManualCorrection() {
        return total - correct;
    }

    public String summary() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Images evaluated          : %d%n", total));
        sb.append(String.format("Correct (auto, <= %.0f px) : %d  (%.1f%%)%n", tolerancePx, correct, 100 * accuracy()));
        sb.append(String.format("  via contour / Hough     : %d / %d%n",
                byMethod.getOrDefault(DetectionMethod.CONTOUR, 0), byMethod.getOrDefault(DetectionMethod.HOUGH, 0)));
        sb.append(String.format("Detected but inaccurate   : %d%n", detectedWrong));
        sb.append(String.format("Not detected              : %d%n", notDetected));
        sb.append(String.format("Need manual correction    : %d  (%.1f%%)%n", needsManualCorrection(),
                total == 0 ? 0 : 100.0 * needsManualCorrection() / total));
        sb.append(String.format("Mean corner error         : %.2f px%n", meanCornerErr));
        sb.append(String.format("Mean processing time      : %.0f ms%n", meanMillis));
        if (!failures.isEmpty()) sb.append("Failures: ").append(String.join(", ", failures)).append('\n');
        return sb.toString();
    }
}
