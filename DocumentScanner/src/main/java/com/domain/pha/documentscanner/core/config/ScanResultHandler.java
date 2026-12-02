package com.domain.pha.documentscanner.core.config;

import com.domain.pha.documentscanner.core.manager.ScanResult;
import com.domain.pha.documentscanner.exceptions.DocumentScannerException;

import java.io.File;

/** Callback interface decoupling scanning from application-level handling. */
public interface ScanResultHandler {
    /** Called when detection finished (successfully or with a default frame for manual correction). */
    default void onScanned(ScanResult result) {
    }

    /** Called after the cropped document has been written to disk. */
    default void onSaved(File file) {
    }

    default void onError(DocumentScannerException error) {
    }
}
