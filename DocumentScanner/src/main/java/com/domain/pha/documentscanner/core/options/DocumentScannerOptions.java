package com.domain.pha.documentscanner.core.options;

/** Output image formats supported when exporting a cropped document. */
public enum DocumentScannerOptions {
    JPEG("jpg"), JPG("jpg"), PNG("png"), BMP("bmp");

    private final String extension;

    DocumentScannerOptions(String extension) {
        this.extension = extension;
    }

    public String extension() {
        return extension;
    }

    /** Resolves a format from a file name's extension, defaulting to JPEG. */
    public static DocumentScannerOptions fromFileName(String name) {
        String lower = name.toLowerCase();
        if (lower.endsWith(".png")) return PNG;
        if (lower.endsWith(".bmp")) return BMP;
        return JPEG;
    }
}
