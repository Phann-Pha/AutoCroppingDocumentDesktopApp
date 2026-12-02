package com.domain.pha.documentscanner.core.config;

import com.domain.pha.documentscanner.core.options.DocumentScannerOptions;
import com.domain.pha.documentscanner.core.options.DocumentType;

import java.io.File;

/**
 * Immutable configuration shared across the scanner components. Build it with {@link Builder}.
 */
public final class DocumentScannerConfig {
    private final DocumentType documentType;
    private final double aspectTolerance;
    private final double minAreaRatio;
    private final int processingSize;
    private final int blurKernel;
    private final int outputWidth;
    private final boolean enforceAspect;
    private final boolean autoLandscape;
    private final boolean houghFallback;
    private final boolean keepDebugStages;
    private final DocumentScannerOptions outputFormat;
    private final int jpegQuality;
    private final File outputDirectory;
    private final int cameraIndex;

    private DocumentScannerConfig(Builder b) {
        this.documentType = b.documentType;
        this.aspectTolerance = b.aspectTolerance;
        this.minAreaRatio = b.minAreaRatio;
        this.processingSize = b.processingSize;
        this.blurKernel = b.blurKernel;
        this.outputWidth = b.outputWidth;
        this.enforceAspect = b.enforceAspect;
        this.autoLandscape = b.autoLandscape;
        this.houghFallback = b.houghFallback;
        this.keepDebugStages = b.keepDebugStages;
        this.outputFormat = b.outputFormat;
        this.jpegQuality = b.jpegQuality;
        this.outputDirectory = b.outputDirectory;
        this.cameraIndex = b.cameraIndex;
    }

    public static DocumentScannerConfig defaults() {
        return new Builder().build();
    }

    public DocumentType documentType() { return documentType; }

    /** Maximum relative deviation of the measured aspect ratio from the expected one. */
    public double aspectTolerance() { return aspectTolerance; }

    /** Minimum candidate area as a fraction of the image area. */
    public double minAreaRatio() { return minAreaRatio; }

    /** Longest side (px) of the down-scaled working image used for detection. */
    public int processingSize() { return processingSize; }

    public int blurKernel() { return blurKernel; }

    /** Output width in px (0 = keep the measured width). */
    public int outputWidth() { return outputWidth; }

    /** Force output proportions to the document type's aspect ratio. */
    public boolean enforceAspect() { return enforceAspect; }

    /** Rotate portrait detections so the output is always landscape (cards). */
    public boolean autoLandscape() { return autoLandscape; }

    public boolean houghFallback() { return houghFallback; }

    /** Keep intermediate images (gray, blur, edges...) on the scan result for display. */
    public boolean keepDebugStages() { return keepDebugStages; }

    public DocumentScannerOptions outputFormat() { return outputFormat; }

    public int jpegQuality() { return jpegQuality; }

    public File outputDirectory() { return outputDirectory; }

    public int cameraIndex() { return cameraIndex; }

    public Builder toBuilder() {
        return new Builder()
                .setDocumentType(documentType)
                .setAspectTolerance(aspectTolerance)
                .setMinAreaRatio(minAreaRatio)
                .setProcessingSize(processingSize)
                .setBlurKernel(blurKernel)
                .setOutputWidth(outputWidth)
                .setEnforceAspect(enforceAspect)
                .setAutoLandscape(autoLandscape)
                .setHoughFallback(houghFallback)
                .setKeepDebugStages(keepDebugStages)
                .setOutputFormat(outputFormat)
                .setJpegQuality(jpegQuality)
                .setOutputDirectory(outputDirectory)
                .setCameraIndex(cameraIndex);
    }

    public static final class Builder {
        private DocumentType documentType = DocumentType.ID_CARD;
        private double aspectTolerance = 0.20;
        private double minAreaRatio = 0.04;
        private int processingSize = 800;
        private int blurKernel = 5;
        private int outputWidth = 1012; // ID-1 width at 300 dpi
        private boolean enforceAspect = true;
        private boolean autoLandscape = true;
        private boolean houghFallback = true;
        private boolean keepDebugStages = true;
        private DocumentScannerOptions outputFormat = DocumentScannerOptions.JPEG;
        private int jpegQuality = 95;
        private File outputDirectory = null;
        private int cameraIndex = 0;

        public Builder setDocumentType(DocumentType type) { this.documentType = type; return this; }

        public Builder setAspectTolerance(double tolerance) { this.aspectTolerance = tolerance; return this; }

        public Builder setMinAreaRatio(double ratio) { this.minAreaRatio = ratio; return this; }

        public Builder setProcessingSize(int px) { this.processingSize = px; return this; }

        public Builder setBlurKernel(int k) { this.blurKernel = (k % 2 == 0) ? k + 1 : k; return this; }

        public Builder setOutputWidth(int px) { this.outputWidth = px; return this; }

        public Builder setEnforceAspect(boolean v) { this.enforceAspect = v; return this; }

        public Builder setAutoLandscape(boolean v) { this.autoLandscape = v; return this; }

        public Builder setHoughFallback(boolean v) { this.houghFallback = v; return this; }

        public Builder setKeepDebugStages(boolean v) { this.keepDebugStages = v; return this; }

        public Builder setOutputFormat(DocumentScannerOptions f) { this.outputFormat = f; return this; }

        public Builder setJpegQuality(int q) { this.jpegQuality = Math.max(1, Math.min(100, q)); return this; }

        public Builder setOutputDirectory(File dir) { this.outputDirectory = dir; return this; }

        public Builder setCameraIndex(int index) { this.cameraIndex = index; return this; }

        public DocumentScannerConfig build() {
            if (processingSize < 200) throw new IllegalArgumentException("processingSize must be >= 200");
            if (minAreaRatio <= 0 || minAreaRatio >= 1) throw new IllegalArgumentException("minAreaRatio must be in (0,1)");
            return new DocumentScannerConfig(this);
        }
    }
}
