package com.domain.pha.documentscanner.core.options;

/**
 * Known document shapes. The long-to-short side ratio is used to validate quadrilateral
 * candidates (rejecting tables, shadows, photos printed on the card, ...) and to fix the
 * proportions of the flattened output.
 */
public enum DocumentType {
    /** ISO/IEC 7810 ID-1 (national ID, bank card): 85.60 mm x 53.98 mm. */
    ID_CARD("ID card (ISO/IEC 7810 ID-1)", 85.60 / 53.98),
    /** ISO 216 A-series paper (A4, A5, ...): 1 : sqrt(2). */
    A4_PAPER("A4 / A-series paper", Math.sqrt(2.0)),
    /** Any rectangle; no aspect-ratio validation, output keeps the measured proportions. */
    ANY("Any document (no ratio check)", 0.0);

    private final String label;
    private final double aspectRatio;

    DocumentType(String label, double aspectRatio) {
        this.label = label;
        this.aspectRatio = aspectRatio;
    }

    /** Long side / short side, or 0 when unconstrained. */
    public double aspectRatio() {
        return aspectRatio;
    }

    public boolean hasFixedAspect() {
        return aspectRatio > 0;
    }

    @Override
    public String toString() {
        return label;
    }
}
