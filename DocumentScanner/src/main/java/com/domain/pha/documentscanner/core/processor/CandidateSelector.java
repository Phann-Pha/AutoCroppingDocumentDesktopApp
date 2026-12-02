package com.domain.pha.documentscanner.core.processor;

import com.domain.pha.documentscanner.core.model.DetectionResult;
import com.domain.pha.documentscanner.core.model.Quad;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.imgproc.Imgproc;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Chooses the final quad from all valid candidates.
 * <p>
 * The highest score alone is not enough: an ID card contains rectangles of its own (photo box,
 * header band, printed rules) that can be equally well supported by edges. Since the card is the
 * outermost of these nested rectangles, a candidate that <i>contains</i> the current choice, is
 * clearly larger, well supported by edges, fits the expected aspect ratio at least as well and is
 * not much worse in score replaces it.
 * <p>
 * Two guards keep that rule from swapping a correct document for the surface it lies on:
 * <ul>
 *   <li>the outer candidate must itself look like a document boundary: edge support &gt;= 0.6 and
 *       boundary contrast &gt;= {@value #MIN_OUTER_CONTRAST} (a table or shadow region bounded by
 *       faint lines has low contrast);</li>
 *   <li>a document with all four sides inside the photo cannot continue past it, so it is never
 *       replaced by a candidate that runs along the image border.</li>
 * </ul>
 */
public final class CandidateSelector {
    private static final double MAX_SCORE_DROP = 0.25;
    private static final double MIN_AREA_GAIN = 1.25;
    private static final double MIN_OUTER_SUPPORT = 0.60;
    private static final double MIN_OUTER_CONTRAST = 0.35;
    private static final double RATIO_SLACK = 0.02;
    private static final double NEAR_DUP_MIN_GAIN = 1.04;
    private static final double NEAR_DUP_SCORE_DROP = 0.15;
    private static final double NEAR_DUP_MIN_SUPPORT = 0.90;
    private static final double MIN_SHARPNESS = 0.70;
    /** Edge sharpness relative to the current quad's that an outer near-duplicate must reach. */
    private static final double RELATIVE_SHARPNESS = 0.90;

    private CandidateSelector() {
    }

    public static Optional<DetectionResult> best(List<DetectionResult> candidates) {
        return select(candidates, null, 0);
    }

    /**
     * @param validator    when given, outer candidates must have edge support >= 0.6, boundary contrast
     *                     >= 0.35, and must not reach the image border around a fully visible quad
     * @param targetAspect expected long/short ratio (0 = any); an outer candidate must match it at
     *                     least as well as the one it replaces, so a card lying on a placemat or a
     *                     sheet of paper is not swapped for the larger object underneath
     */
    public static Optional<DetectionResult> select(List<DetectionResult> candidates, QuadValidator validator,
                                                   double targetAspect) {
        Optional<DetectionResult> top = candidates.stream().max(Comparator.comparingDouble(DetectionResult::score));
        if (top.isEmpty()) return top;
        DetectionResult best = top.get();
        DetectionResult current = best;
        boolean changed = true;
        while (changed) {
            changed = false;
            DetectionResult chosen = null;
            for (DetectionResult c : candidates) {
                if (c.score() < best.score() - MAX_SCORE_DROP) continue;
                if (c.quad().area() < MIN_AREA_GAIN * current.quad().area()) continue;
                if (!contains(c.quad(), current.quad())) continue;
                if (validator != null && !plausibleOuter(c.quad(), current.quad(), validator)) continue;
                if (targetAspect > 0 && aspectError(c.quad(), targetAspect) > aspectError(current.quad(), targetAspect) + RATIO_SLACK) continue;
                if (chosen == null || c.score() > chosen.score()) chosen = c;
            }
            if (chosen == null && validator != null) chosen = nearDuplicateOuter(candidates, current, best, validator, targetAspect);
            if (chosen != null) {
                current = chosen;
                changed = true;
            }
        }
        return Optional.of(current);
    }

    /** The best-scoring slightly larger quad around {@code current} that passes the near-duplicate test, or null. */
    private static DetectionResult nearDuplicateOuter(List<DetectionResult> candidates, DetectionResult current,
                                                      DetectionResult best, QuadValidator validator, double targetAspect) {
        double currentSupport = validator.edgeSupport(current.quad());
        // Blur adaptation: under motion blur or defocus every edge is a ramp, so the true card
        // edge is as soft as the inner quad's edges. Judge sharpness relative to the current quad.
        double minSharpness = Math.min(MIN_SHARPNESS, RELATIVE_SHARPNESS * validator.edgeSharpness(current.quad()));
        DetectionResult chosen = null;
        for (DetectionResult c : candidates) {
            double gain = c.quad().area() / current.quad().area();
            if (gain < NEAR_DUP_MIN_GAIN || gain >= MIN_AREA_GAIN) continue;
            if (c.score() < best.score() - NEAR_DUP_SCORE_DROP) continue;
            if (!contains(c.quad(), current.quad())) continue;
            if (targetAspect > 0 && aspectError(c.quad(), targetAspect) > aspectError(current.quad(), targetAspect) + RATIO_SLACK) continue;
            double support = validator.edgeSupport(c.quad());
            if (support < NEAR_DUP_MIN_SUPPORT || support < currentSupport) continue;
            if (!plausibleOuter(c.quad(), current.quad(), validator)) continue;
            if (validator.edgeSharpness(c.quad()) < minSharpness) continue;
            if (chosen == null || c.score() > chosen.score()) chosen = c;
        }
        return chosen;
    }

    private static boolean plausibleOuter(Quad outer, Quad inner, QuadValidator validator) {
        if (validator.edgeSupport(outer) < MIN_OUTER_SUPPORT) return false;
        if (validator.boundaryContrast(outer) < MIN_OUTER_CONTRAST) return false;
        return validator.frameSideCount(inner) > 0 || validator.frameSideCount(outer) == 0;
    }

    private static double aspectError(Quad q, double target) {
        return Math.abs(q.aspectRatio() - target) / target;
    }

    /** True if every corner of {@code inner} lies inside {@code outer} (with a 4% tolerance). */
    static boolean contains(Quad outer, Quad inner) {
        MatOfPoint2f poly = outer.toMat();
        double tol = 0.04 * Math.max(outer.width(), outer.height());
        for (Point p : inner.points()) {
            if (Imgproc.pointPolygonTest(poly, p, true) < -tol) return false;
        }
        return true;
    }
}
