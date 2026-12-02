package com.domain.pha.documentscanner.core.manager;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.exceptions.DocumentScannerException;
import org.opencv.core.Mat;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

/** Webcam lifecycle (OpenCV VideoCapture): open, grab frames, release. */
public final class DocumentScannerSession implements AutoCloseable {
    private final DocumentScannerConfig config;
    private VideoCapture capture;

    DocumentScannerSession(DocumentScannerConfig config) {
        this.config = config;
    }

    public synchronized void start() throws DocumentScannerException {
        if (isRunning()) return;
        capture = new VideoCapture(config.cameraIndex());
        if (!capture.isOpened()) {
            capture.release();
            capture = null;
            throw new DocumentScannerException("Cannot open camera #" + config.cameraIndex()
                    + ". Check that a webcam is connected and camera permission is granted.");
        }
        capture.set(Videoio.CAP_PROP_FRAME_WIDTH, 1920);
        capture.set(Videoio.CAP_PROP_FRAME_HEIGHT, 1080);
    }

    public synchronized boolean isRunning() {
        return capture != null && capture.isOpened();
    }

    public synchronized Mat grabFrame() throws DocumentScannerException {
        if (!isRunning()) throw new DocumentScannerException("Camera is not running");
        Mat frame = new Mat();
        if (!capture.read(frame) || frame.empty()) throw new DocumentScannerException("Failed to read a camera frame");
        return frame;
    }

    public synchronized void stop() {
        if (capture != null) {
            capture.release();
            capture = null;
        }
    }

    @Override
    public void close() {
        stop();
    }
}
