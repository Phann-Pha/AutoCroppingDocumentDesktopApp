package com.domain.pha.documentscanner.core.processor;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.model.Quad;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/**
 * Four-point perspective correction (proposal 3.2). The homography H mapping the detected corners
 * to an upright rectangle is solved with {@code getPerspectiveTransform}; {@code warpPerspective}
 * then resamples the source so the card appears flat, front-facing and tightly cropped.
 */
public final class PerspectiveTransformer {
    private final DocumentScannerConfig config;

    public PerspectiveTransformer(DocumentScannerConfig config) {
        this.config = config;
    }

    public Mat warp(Mat source, Quad quad) {
        Quad q = (config.autoLandscape() && quad.isPortrait()) ? quad.rotatedLabels() : quad;
        Size size = outputSize(q);
        int w = (int) size.width, h = (int) size.height;

        MatOfPoint2f dst = new MatOfPoint2f(
                new Point(0, 0), new Point(w - 1, 0), new Point(w - 1, h - 1), new Point(0, h - 1));
        Mat homography = Imgproc.getPerspectiveTransform(q.toMat(), dst);
        Mat out = new Mat();
        Imgproc.warpPerspective(source, out, homography, size, Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE);
        return out;
    }

    Size outputSize(Quad q) {
        double measuredW = Math.max(1, q.width()), measuredH = Math.max(1, q.height());
        double w = config.outputWidth() > 0 ? config.outputWidth() : measuredW;
        double ratio = config.documentType().aspectRatio();
        double h;
        if (config.enforceAspect() && ratio > 0) {
            h = measuredW >= measuredH ? w / ratio : w * ratio;
        } else {
            h = w * measuredH / measuredW;
        }
        return new Size(Math.max(1, Math.round(w)), Math.max(1, Math.round(h)));
    }
}
