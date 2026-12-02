package com.domain.pha.documentscanner.core.options;

/** Which stage of the pipeline produced the document corners. */
public enum DetectionMethod {
    /** Primary path: edge/threshold maps -> findContours -> approxPolyDP. */
    CONTOUR,
    /** Fallback: probabilistic Hough lines, intersected into a quadrilateral. */
    HOUGH,
    /** Corners placed or adjusted by the user. */
    MANUAL,
    /** Nothing valid found; a default frame is offered for manual correction. */
    FAILED
}
