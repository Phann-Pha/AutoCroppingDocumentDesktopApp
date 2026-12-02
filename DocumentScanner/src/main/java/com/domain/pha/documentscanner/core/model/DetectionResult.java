package com.domain.pha.documentscanner.core.model;

import com.domain.pha.documentscanner.core.options.DetectionMethod;

/**
 * A detected document boundary.
 *
 * @param quad   ordered corners
 * @param method stage that produced it
 * @param score  candidate quality in [0,1] (edge support, area, aspect-ratio match)
 */
public record DetectionResult(Quad quad, DetectionMethod method, double score) {
    public DetectionResult scaled(double factor) {
        return new DetectionResult(quad.scale(factor), method, score);
    }
}
