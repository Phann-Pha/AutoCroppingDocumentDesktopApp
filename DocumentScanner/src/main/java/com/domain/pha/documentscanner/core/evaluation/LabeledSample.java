package com.domain.pha.documentscanner.core.evaluation;

import com.domain.pha.documentscanner.core.model.Quad;
import org.opencv.core.Mat;

/** An image with manually marked (or generated) ground-truth corners. */
public record LabeledSample(String name, Mat image, Quad truth) {
}
