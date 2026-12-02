package com.domain.pha.documentscanner.core.processor;

import org.opencv.core.Mat;

/**
 * Output of the pre-processing stage, all at working resolution.
 *
 * @param color    down-scaled BGR image
 * @param gray     grayscale conversion
 * @param enhanced contrast-normalised (CLAHE) grayscale
 * @param blurred  Gaussian-smoothed enhanced image (input to edge detection)
 * @param scale    working size / original size
 */
public record PreprocessedImage(Mat color, Mat gray, Mat enhanced, Mat blurred, Mat blurredColor, double scale) {
    public int width() {
        return color.cols();
    }

    public int height() {
        return color.rows();
    }
}
