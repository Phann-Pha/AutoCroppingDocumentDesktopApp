package com.domain.pha.documentscanner.core.manager;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.config.FileUtils;
import com.domain.pha.documentscanner.core.config.OpenCVLoader;
import com.domain.pha.documentscanner.core.config.ScanResultHandler;
import com.domain.pha.documentscanner.core.model.DetectionResult;
import com.domain.pha.documentscanner.core.model.Quad;
import com.domain.pha.documentscanner.core.options.DetectionMethod;
import com.domain.pha.documentscanner.core.options.DocumentScannerOptions;
import com.domain.pha.documentscanner.core.processor.CandidateSelector;
import com.domain.pha.documentscanner.core.processor.ContourQuadDetector;
import com.domain.pha.documentscanner.core.processor.DocumentImageProcessor;
import com.domain.pha.documentscanner.core.processor.EdgeDetector;
import com.domain.pha.documentscanner.core.processor.HoughQuadDetector;
import com.domain.pha.documentscanner.core.processor.PerspectiveTransformer;
import com.domain.pha.documentscanner.core.processor.PreprocessedImage;
import com.domain.pha.documentscanner.core.processor.QuadRefiner;
import com.domain.pha.documentscanner.core.processor.QuadValidator;
import com.domain.pha.documentscanner.exceptions.DocumentScannerException;
import org.opencv.core.Core;
import org.opencv.core.Mat;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Single entry point of the library. Coordinates pre-processing, detection (contour first,
 * Hough fallback), perspective correction, export and the optional webcam session.
 *
 * <pre>{@code
 * DocumentScannerManager scanner = new DocumentScannerManager(DocumentScannerConfig.defaults());
 * ScanResult r = scanner.scan(new File("id.jpg"));
 * if (r.hasCrop()) scanner.save(r, new File("id_cropped.jpg"));
 * }</pre>
 */
public final class DocumentScannerManager {
    private final DocumentScannerConfig config;
    private final DocumentImageProcessor processor;
    private final ContourQuadDetector contourDetector;
    private final HoughQuadDetector houghDetector;
    private final PerspectiveTransformer transformer;
    private final DocumentScannerSession session;

    public DocumentScannerManager(DocumentScannerConfig config) {
        OpenCVLoader.ensureLoaded();
        this.config = config;
        this.processor = new DocumentImageProcessor(config);
        this.contourDetector = new ContourQuadDetector(config);
        this.houghDetector = new HoughQuadDetector();
        this.transformer = new PerspectiveTransformer(config);
        this.session = new DocumentScannerSession(config);
    }

    public DocumentScannerConfig config() {
        return config;
    }

    // ------------------------------------------------------------------ detection

    /** Detects the document corners only (no crop, no debug stages); coordinates in {@code image}. */
    public Optional<DetectionResult> detect(Mat image) {
        return run(image, null);
    }

    public ScanResult scan(Mat image) {
        return scan(image, null);
    }

    public ScanResult scan(File file) throws DocumentScannerException {
        return scan(FileUtils.read(file), file);
    }

    /** Callback style, mirroring the reference SDK's result handler. */
    public void scan(File file, ScanResultHandler handler) {
        try {
            handler.onScanned(scan(file));
        } catch (DocumentScannerException e) {
            handler.onError(e);
        }
    }

    private ScanResult scan(Mat image, File source) {
        long start = System.nanoTime();
        Map<String, Mat> stages = config.keepDebugStages() ? new LinkedHashMap<>() : null;
        Optional<DetectionResult> detection = run(image, stages);
        long millis = (System.nanoTime() - start) / 1_000_000;

        if (detection.isEmpty()) {
            Quad frame = Quad.inset(image.cols(), image.rows(), 0.15);
            return new ScanResult(source, image, frame, DetectionMethod.FAILED, 0, null,
                    stages == null ? Map.of() : stages, millis);
        }
        DetectionResult d = detection.get();
        Mat cropped = transformer.warp(image, d.quad());
        return new ScanResult(source, image, d.quad(), d.method(), d.score(), cropped,
                stages == null ? Map.of() : stages, millis);
    }

    private Optional<DetectionResult> run(Mat image, Map<String, Mat> stages) {
        PreprocessedImage p = processor.preprocess(image);
        Map<String, Mat> maps = contourDetector.candidateMaps(p);

        Mat edges = EdgeDetector.autoCanny(p.blurred(), 0.33);
        double k = EdgeDetector.contrastFactor(p.gray());
        Core.bitwise_or(edges, EdgeDetector.colorCanny(p.blurredColor(), 20 * k, 60 * k), edges);
        QuadValidator validator = new QuadValidator(config, EdgeDetector.dilate(edges, 3, 2), p.blurredColor());

        // Contour candidates first; Hough-line quads cover boundaries that never close into a contour
        // (occlusion, low contrast on one side, a drop shadow merging with the card).
        List<DetectionResult> candidates = new ArrayList<>(contourDetector.candidates(p, validator, maps));
        if (config.houghFallback()) candidates.addAll(houghDetector.candidates(p, edges, validator));
        Optional<DetectionResult> result =
                CandidateSelector.select(candidates, validator, config.documentType().aspectRatio())
                        .map(r -> new DetectionResult(QuadRefiner.snap(r.quad(), validator), r.method(), r.score()));

        if (stages != null) {
            stages.put("Grayscale", p.gray());
            stages.put("Contrast normalised (CLAHE)", p.enhanced());
            stages.put("Gaussian blur", p.blurred());
            stages.put("Edge map (Canny, gray + colour)", edges);
            stages.putAll(maps);
        }
        double back = 1.0 / p.scale();
        return result.map(r -> {
            DetectionResult scaled = r.scaled(back);
            return new DetectionResult(scaled.quad().clamp(image.cols(), image.rows()), r.method(), r.score());
        });
    }

    // ------------------------------------------------------------------ cropping

    /** Perspective-corrects {@code image} using the given corners. */
    public Mat crop(Mat image, Quad quad) {
        return transformer.warp(image, quad);
    }

    /** Applies user-adjusted corners to an existing result. */
    public ScanResult adjust(ScanResult result, Quad manualQuad) {
        return result.withManual(manualQuad, crop(result.original(), manualQuad));
    }

    // ------------------------------------------------------------------ export

    public File save(ScanResult result, File target) throws DocumentScannerException {
        if (!result.hasCrop()) throw new DocumentScannerException("Nothing to save: no document was cropped");
        return FileUtils.write(result.cropped(), target, DocumentScannerOptions.fromFileName(target.getName()),
                config.jpegQuality());
    }

    /** Saves into the configured output directory (or next to the source) as {@code <name>_cropped.<ext>}. */
    public File save(ScanResult result) throws DocumentScannerException {
        File source = result.source() != null ? result.source() : new File("scan.jpg");
        File target = FileUtils.croppedFileFor(source, config.outputDirectory(), config.outputFormat());
        return FileUtils.write(result.cropped(), target, config.outputFormat(), config.jpegQuality());
    }

    // ------------------------------------------------------------------ webcam

    public void startCamera() throws DocumentScannerException {
        session.start();
    }

    public Mat captureFrame() throws DocumentScannerException {
        return session.grabFrame();
    }

    public boolean isCameraRunning() {
        return session.isRunning();
    }

    public void stopCamera() {
        session.stop();
    }
}
