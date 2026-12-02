package com.domain.pha.documentscanner.core.processor;

import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.List;

/** Edge maps and binary morphology helpers. */
public final class EdgeDetector {
    private EdgeDetector() {
    }

    /** Canny with hysteresis thresholds derived from the median intensity: [(1-s)m, (1+s)m]. */
    public static Mat autoCanny(Mat gray, double sigma) {
        double m = median(gray);
        double lower = Math.max(10, (1.0 - sigma) * m);
        double upper = Math.min(255, Math.max(lower * 2, (1.0 + sigma) * m));
        return canny(gray, lower, upper);
    }

    public static Mat canny(Mat gray, double lower, double upper) {
        Mat edges = new Mat();
        Imgproc.Canny(gray, edges, lower, upper, 3, true);
        return edges;
    }

    /** Canny on each B, G, R channel, OR-ed: catches card/background boundaries that differ only in hue. */
    public static Mat colorCanny(Mat bgr, double lower, double upper) {
        List<Mat> channels = new ArrayList<>();
        Core.split(bgr, channels);
        Mat out = Mat.zeros(bgr.size(), CvType.CV_8UC1);
        for (Mat c : channels) Core.bitwise_or(out, canny(c, lower, upper), out);
        return out;
    }

    public static Mat close(Mat binary, int kernel, int iterations) {
        Mat out = new Mat();
        Mat k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(kernel, kernel));
        Imgproc.morphologyEx(binary, out, Imgproc.MORPH_CLOSE, k, new Point(-1, -1), iterations);
        return out;
    }

    public static Mat dilate(Mat binary, int kernel, int iterations) {
        Mat out = new Mat();
        Mat k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(kernel, kernel));
        Imgproc.dilate(binary, out, k, new Point(-1, -1), iterations);
        return out;
    }

    /**
     * Scales fixed gradient thresholds to the photo's dynamic range: (p99 - p1) / {@value #FULL_RANGE},
     * clamped to [0.5, 1]. Gradients shrink linearly with contrast, so a washed-out or
     * under-exposed photo needs proportionally lower Canny thresholds; normal photos keep 1.
     */
    public static double contrastFactor(Mat gray) {
        Mat m = gray.isContinuous() ? gray : gray.clone();
        byte[] data = new byte[(int) m.total()];
        m.get(0, 0, data);
        int[] hist = new int[256];
        for (byte b : data) hist[b & 0xFF]++;
        int clip = data.length / 100, lo = 0, hi = 255, acc = 0;
        while (lo < 255 && (acc += hist[lo]) <= clip) lo++;
        acc = 0;
        while (hi > 0 && (acc += hist[hi]) <= clip) hi--;
        return Math.max(0.5, Math.min(1.0, (hi - lo) / FULL_RANGE));
    }

    /** Luminance range (p99 - p1) at and above which the thresholds are used unscaled. */
    private static final double FULL_RANGE = 120;

    /** Median of an 8-bit single-channel image via its histogram. */
    public static double median(Mat gray) {
        Mat m = gray.isContinuous() ? gray : gray.clone();
        byte[] data = new byte[(int) m.total()];
        m.get(0, 0, data);
        int[] hist = new int[256];
        for (byte b : data) hist[b & 0xFF]++;
        int half = data.length / 2, acc = 0;
        for (int v = 0; v < 256; v++) {
            acc += hist[v];
            if (acc > half) return v;
        }
        return 127;
    }
}
