package com.domain.pha.documentscanner.core.processor;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.config.ImageUtils;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.CLAHE;
import org.opencv.imgproc.Imgproc;

/**
 * Pre-processing (proposal 3.2): down-scale, grayscale conversion, brightness/contrast
 * normalisation and Gaussian low-pass filtering.
 * <p>
 * The Gaussian blur is the weighted neighbourhood (mask) operation Z = sum(W_i * Z_i) from
 * Lecture 03, with Gaussian weights instead of the 1/9 box average, which suppresses sensor
 * noise and fine background texture before edge detection.
 */
public final class DocumentImageProcessor {
    private final DocumentScannerConfig config;

    public DocumentImageProcessor(DocumentScannerConfig config) {
        this.config = config;
    }

    public PreprocessedImage preprocess(Mat source) {
        Mat bgr = ImageUtils.ensureBgr(source);
        double longest = Math.max(bgr.cols(), bgr.rows());
        double scale = Math.min(1.0, config.processingSize() / longest);

        Mat color = new Mat();
        if (scale < 1.0) Imgproc.resize(bgr, color, new Size(), scale, scale, Imgproc.INTER_AREA);
        else bgr.copyTo(color);

        Mat gray = new Mat();
        Imgproc.cvtColor(color, gray, Imgproc.COLOR_BGR2GRAY);

        // Contrast-limited adaptive histogram equalisation evens out uneven lighting and shadows.
        Mat enhanced = new Mat();
        CLAHE clahe = Imgproc.createCLAHE(2.0, new Size(8, 8));
        clahe.apply(gray, enhanced);

        int k = config.blurKernel();
        Mat blurred = new Mat();
        Imgproc.GaussianBlur(enhanced, blurred, new Size(k, k), 0);

        Mat blurredColor = new Mat();
        Imgproc.GaussianBlur(color, blurredColor, new Size(k, k), 0);

        return new PreprocessedImage(color, gray, enhanced, blurred, blurredColor, scale);
    }
}
