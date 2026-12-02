package com.domain.pha.documentscanner.core.manager;

import com.domain.pha.documentscanner.core.model.Quad;
import com.domain.pha.documentscanner.core.options.DetectionMethod;
import org.opencv.core.Mat;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Outcome of scanning one image. Corners are in original-image coordinates. When detection
 * fails, {@link #quad()} holds a default frame for manual correction and {@link #cropped()} is null.
 */
public final class ScanResult {
    /**
     * Below this score an automatic detection should be reviewed by the user. On generated test
     * photos every correct detection scored at least 0.70, while about a third of wrong ones scored
     * below 0.72.
     */
    public static final double REVIEW_THRESHOLD = 0.72;

    private final File source;
    private final Mat original;
    private final Quad quad;
    private final DetectionMethod method;
    private final double score;
    private final Mat cropped;
    private final Map<String, Mat> stages;
    private final long processingMillis;

    ScanResult(File source, Mat original, Quad quad, DetectionMethod method, double score,
               Mat cropped, Map<String, Mat> stages, long processingMillis) {
        this.source = source;
        this.original = original;
        this.quad = quad;
        this.method = method;
        this.score = score;
        this.cropped = cropped;
        this.stages = Collections.unmodifiableMap(new LinkedHashMap<>(stages));
        this.processingMillis = processingMillis;
    }

    /** Input file, or null for webcam frames / in-memory images. */
    public File source() { return source; }

    public Mat original() { return original; }

    public Quad quad() { return quad; }

    public DetectionMethod method() { return method; }

    public double score() { return score; }

    /** Flattened, cropped document; null when detection failed and no manual corners were given. */
    public Mat cropped() { return cropped; }

    /** Intermediate images at working resolution, in pipeline order (empty if disabled). */
    public Map<String, Mat> stages() { return stages; }

    public long processingMillis() { return processingMillis; }

    public boolean isAutoDetected() {
        return method == DetectionMethod.CONTOUR || method == DetectionMethod.HOUGH;
    }

    /** Detected automatically, but with a score low enough that the corners should be checked. */
    public boolean needsReview() {
        return isAutoDetected() && score < REVIEW_THRESHOLD;
    }

    public boolean hasCrop() {
        return cropped != null;
    }

    ScanResult withManual(Quad manualQuad, Mat manualCrop) {
        return new ScanResult(source, original, manualQuad, DetectionMethod.MANUAL, 1.0, manualCrop, stages, processingMillis);
    }
}
