package com.domain.pha.documentscanner.core.config;

/** Loads the OpenCV native library bundled with the openpnp artifact exactly once. */
public final class OpenCVLoader {
    private static volatile boolean loaded = false;

    private OpenCVLoader() {
    }

    public static synchronized void ensureLoaded() {
        if (loaded) return;
        nu.pattern.OpenCV.loadLocally();
        loaded = true;
    }
}
