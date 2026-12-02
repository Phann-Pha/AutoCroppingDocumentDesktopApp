package com.domain.pha.documentscanner.core.config;

import com.domain.pha.documentscanner.core.options.DocumentScannerOptions;
import com.domain.pha.documentscanner.exceptions.DocumentScannerException;
import org.opencv.core.Mat;
import org.opencv.core.MatOfInt;
import org.opencv.imgcodecs.Imgcodecs;

import java.io.File;
import java.util.Locale;
import java.util.Set;

/** Reading and writing images from disk. */
public final class FileUtils {
    public static final Set<String> IMAGE_EXTENSIONS =
            Set.of("jpg", "jpeg", "png", "bmp", "tif", "tiff", "webp");

    private FileUtils() {
    }

    public static boolean isImage(File file) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return file.isFile() && dot > 0 && IMAGE_EXTENSIONS.contains(name.substring(dot + 1));
    }

    /** Loads an image as BGR; EXIF orientation is applied by OpenCV's decoder. */
    public static Mat read(File file) throws DocumentScannerException {
        if (!file.isFile()) throw new DocumentScannerException("File not found: " + file);
        Mat image = Imgcodecs.imread(file.getAbsolutePath(), Imgcodecs.IMREAD_COLOR);
        if (image.empty()) throw new DocumentScannerException("Unsupported or corrupt image: " + file.getName());
        return image;
    }

    public static File write(Mat image, File file, DocumentScannerOptions format, int jpegQuality)
            throws DocumentScannerException {
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new DocumentScannerException("Cannot create directory: " + parent);
        }
        MatOfInt params = (format == DocumentScannerOptions.JPEG || format == DocumentScannerOptions.JPG)
                ? new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, jpegQuality)
                : new MatOfInt();
        if (!Imgcodecs.imwrite(file.getAbsolutePath(), image, params)) {
            throw new DocumentScannerException("Failed to write image: " + file);
        }
        return file;
    }

    /** {@code photo.jpg -> <dir>/photo_cropped.<ext>} */
    public static File croppedFileFor(File input, File outputDir, DocumentScannerOptions format) {
        String name = input.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        File dir = outputDir != null ? outputDir : input.getAbsoluteFile().getParentFile();
        return new File(dir, base + "_cropped." + format.extension());
    }
}
