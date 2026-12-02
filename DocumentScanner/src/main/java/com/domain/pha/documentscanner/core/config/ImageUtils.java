package com.domain.pha.documentscanner.core.config;

import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.imgproc.Imgproc;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;

/** Conversions between OpenCV {@link Mat} and Java {@link BufferedImage}. */
public final class ImageUtils {
    private ImageUtils() {
    }

    /** Converts an 8-bit 1-, 3- (BGR) or 4-channel (BGRA) Mat to a BufferedImage. */
    public static BufferedImage toBufferedImage(Mat mat) {
        Mat src = mat;
        if (mat.depth() != CvType.CV_8U) {
            src = new Mat();
            mat.convertTo(src, CvType.CV_8U);
        }
        if (src.channels() == 4) {
            Mat bgr = new Mat();
            Imgproc.cvtColor(src, bgr, Imgproc.COLOR_BGRA2BGR);
            src = bgr;
        }
        int type = src.channels() == 1 ? BufferedImage.TYPE_BYTE_GRAY : BufferedImage.TYPE_3BYTE_BGR;
        BufferedImage image = new BufferedImage(src.cols(), src.rows(), type);
        byte[] target = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
        Mat continuous = src.isContinuous() ? src : src.clone();
        continuous.get(0, 0, target);
        return image;
    }

    /** Converts any BufferedImage into a BGR {@code CV_8UC3} Mat. */
    public static Mat toMat(BufferedImage image) {
        BufferedImage bgr = image;
        if (image.getType() != BufferedImage.TYPE_3BYTE_BGR) {
            bgr = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_3BYTE_BGR);
            Graphics2D g = bgr.createGraphics();
            g.drawImage(image, 0, 0, null);
            g.dispose();
        }
        byte[] data = ((DataBufferByte) bgr.getRaster().getDataBuffer()).getData();
        Mat mat = new Mat(bgr.getHeight(), bgr.getWidth(), CvType.CV_8UC3);
        mat.put(0, 0, data);
        return mat;
    }

    /** Ensures a 3-channel BGR image (gray and BGRA inputs are converted). */
    public static Mat ensureBgr(Mat mat) {
        if (mat.channels() == 3) return mat;
        Mat out = new Mat();
        if (mat.channels() == 1) Imgproc.cvtColor(mat, out, Imgproc.COLOR_GRAY2BGR);
        else Imgproc.cvtColor(mat, out, Imgproc.COLOR_BGRA2BGR);
        return out;
    }
}
