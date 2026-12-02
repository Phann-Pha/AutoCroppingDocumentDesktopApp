package com.domain.pha.documentscanner.exceptions;

/** Single checked exception type surfaced by the DocumentScanner library. */
public class DocumentScannerException extends Exception {
    public DocumentScannerException(String message) {
        super(message);
    }

    public DocumentScannerException(String message, Throwable cause) {
        super(message, cause);
    }
}
