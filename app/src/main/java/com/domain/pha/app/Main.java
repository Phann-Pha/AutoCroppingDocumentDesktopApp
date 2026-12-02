package com.domain.pha.app;

import com.domain.pha.app.ui.MainFrame;
import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.config.FileUtils;
import com.domain.pha.documentscanner.core.evaluation.CvatReceiptDataset;
import com.domain.pha.documentscanner.core.evaluation.DetectionEvaluator;
import com.domain.pha.documentscanner.core.evaluation.LabeledSample;
import com.domain.pha.documentscanner.core.evaluation.ReceiptBenchmark;
import com.domain.pha.documentscanner.core.evaluation.SyntheticCardGenerator;
import com.domain.pha.documentscanner.core.evaluation.SyntheticCardGenerator.Difficulty;
import com.domain.pha.documentscanner.core.manager.DocumentScannerManager;
import com.domain.pha.documentscanner.core.manager.ScanResult;
import com.domain.pha.documentscanner.core.options.DocumentType;
import com.domain.pha.documentscanner.exceptions.DocumentScannerException;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.io.File;
import java.util.Arrays;
import java.util.List;

/**
 * Entry point. Without arguments the Swing GUI starts; otherwise a command-line mode runs:
 * <pre>
 *   --batch &lt;inputDir&gt; &lt;outputDir&gt; [--type ID_CARD|A4_PAPER|ANY]
 *   --generate &lt;outputDir&gt; [count] [EASY|NORMAL|HARD]   mock-card photos + ground_truth.csv
 *   --evaluate &lt;datasetDir&gt; [tolerancePx]              uses ground_truth.csv
 *   --evaluate-synthetic [countPerLevel] [seed] [--artifacts]   (--artifacts: motion blur, grain, exposure, JPEG)
 *   --evaluate-receipts &lt;datasetDir&gt; [overlayDir]     Kaggle receipts (CVAT annotations.xml)
 * </pre>
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        if (args.length == 0) {
            launchGui();
            return;
        }
        try {
            System.exit(runCli(args));
        } catch (DocumentScannerException | RuntimeException e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(1);
        }
    }

    private static void launchGui() {
        System.setProperty("apple.laf.useScreenMenuBar", "true");
        System.setProperty("apple.awt.application.name", "Auto-Crop ID");
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // default look and feel
            }
            new MainFrame().setVisible(true);
        });
    }

    private static int runCli(String[] args) throws DocumentScannerException {
        List<String> a = Arrays.asList(args);
        switch (a.get(0)) {
            case "--batch" -> {
                require(a, 3);
                DocumentType type = a.contains("--type") ? DocumentType.valueOf(a.get(a.indexOf("--type") + 1)) : DocumentType.ID_CARD;
                return batch(new File(a.get(1)), new File(a.get(2)), type);
            }
            case "--generate" -> {
                require(a, 2);
                int n = a.size() > 2 ? Integer.parseInt(a.get(2)) : 20;
                Difficulty d = a.size() > 3 ? Difficulty.valueOf(a.get(3)) : Difficulty.NORMAL;
                return generate(new File(a.get(1)), n, d);
            }
            case "--evaluate" -> {
                require(a, 2);
                double tol = a.size() > 2 ? Double.parseDouble(a.get(2)) : 15;
                var manager = new DocumentScannerManager(DocumentScannerConfig.defaults().toBuilder().setKeepDebugStages(false).build());
                System.out.print(new DetectionEvaluator(manager).evaluate(DetectionEvaluator.loadDataset(new File(a.get(1))), tol).summary());
                return 0;
            }
            case "--evaluate-synthetic" -> {
                boolean artifacts = a.contains("--artifacts");
                List<String> pos = a.stream().filter(x -> !x.startsWith("--")).toList();
                int n = pos.size() > 0 ? Integer.parseInt(pos.get(0)) : 50;
                long seed = pos.size() > 1 ? Long.parseLong(pos.get(1)) : 2026;
                var manager = new DocumentScannerManager(DocumentScannerConfig.defaults().toBuilder().setKeepDebugStages(false).build());
                for (Difficulty d : Difficulty.values()) {
                    var gen = new SyntheticCardGenerator(seed + d.ordinal());
                    if (artifacts) gen.withCaptureArtifacts(seed + d.ordinal());
                    List<LabeledSample> samples = gen.generate(n, 1280, 960, d);
                    System.out.println("== " + d + " ==");
                    System.out.println(new DetectionEvaluator(manager).evaluate(samples, 12).summary());
                }
                return 0;
            }
            case "--evaluate-receipts" -> {
                require(a, 2);
                return evaluateReceipts(new File(a.get(1)), a.size() > 2 ? new File(a.get(2)) : null);
            }
            default -> {
                System.err.println("""
                        Usage:
                          (no arguments)                                    start the GUI
                          --batch <inputDir> <outputDir> [--type ID_CARD|A4_PAPER|ANY]
                          --generate <outputDir> [count] [EASY|NORMAL|HARD]
                          --evaluate <datasetDir> [tolerancePx]             (needs ground_truth.csv)
                          --evaluate-synthetic [countPerLevel] [seed] [--artifacts]
                          --evaluate-receipts <datasetDir> [overlayDir]     (Kaggle receipts, annotations.xml)""");
                return 2;
            }
        }
    }

    private static void require(List<String> a, int n) {
        if (a.size() < n) throw new IllegalArgumentException("Missing arguments for " + a.get(0));
    }

    private static int batch(File in, File out, DocumentType type) throws DocumentScannerException {
        File[] files = in.listFiles(FileUtils::isImage);
        if (files == null || files.length == 0) throw new DocumentScannerException("No images in " + in);
        Arrays.sort(files);
        var manager = new DocumentScannerManager(new DocumentScannerConfig.Builder()
                .setDocumentType(type).setOutputDirectory(out).setKeepDebugStages(false).build());
        int ok = 0, review = 0;
        for (File f : files) {
            ScanResult r = manager.scan(f);
            if (r.hasCrop()) {
                File saved = manager.save(r);
                ok++;
                if (r.needsReview()) review++;
                System.out.printf("%-7s %-40s %-8s score %.2f %4d ms -> %s%n", r.needsReview() ? "REVIEW" : "OK",
                        f.getName(), r.method(), r.score(), r.processingMillis(), saved.getName());
            } else {
                System.out.printf("MANUAL  %-40s no card found%n", f.getName());
            }
        }
        System.out.printf("%nCropped %d / %d images (%d low-confidence, please check); %d need manual corners in the GUI.%n",
                ok, files.length, review, files.length - ok);
        return 0;
    }

    private static int evaluateReceipts(File dir, File overlayDir) throws DocumentScannerException {
        new DocumentScannerManager(DocumentScannerConfig.defaults()); // loads OpenCV
        List<CvatReceiptDataset.ReceiptSample> samples = CvatReceiptDataset.load(dir);
        long cut = samples.stream().filter(CvatReceiptDataset.ReceiptSample::cutOff).count();
        System.out.printf("Loaded %d receipt photos from %s (%d extend past the image border)%n%n", samples.size(), dir, cut);
        List<ReceiptBenchmark.Result> results = new java.util.ArrayList<>();
        for (var e : ReceiptBenchmark.defaultConfigs().entrySet()) {
            ReceiptBenchmark.Result r = ReceiptBenchmark.run(e.getKey(), e.getValue(), samples, overlayDir);
            System.out.println(r.table());
            results.add(r);
        }
        System.out.println("== Summary ==");
        results.forEach(r -> System.out.println(r.summaryLine()));
        if (overlayDir != null) System.out.println("\nOverlays and crops written to " + overlayDir.getAbsolutePath());
        return 0;
    }

    private static int generate(File dir, int count, Difficulty d) throws DocumentScannerException {
        new DocumentScannerManager(DocumentScannerConfig.defaults()); // loads OpenCV
        List<LabeledSample> samples = new SyntheticCardGenerator(System.currentTimeMillis()).generate(count, 1280, 960, d);
        for (LabeledSample s : samples) {
            FileUtils.write(s.image(), new File(dir, s.name()),
                    com.domain.pha.documentscanner.core.options.DocumentScannerOptions.JPEG, 95);
        }
        try {
            DetectionEvaluator.writeGroundTruth(dir, samples);
        } catch (java.io.IOException e) {
            throw new DocumentScannerException("Cannot write ground truth", e);
        }
        System.out.printf("Wrote %d mock-card photos and %s to %s%n", count, DetectionEvaluator.GROUND_TRUTH_FILE, dir.getAbsolutePath());
        return 0;
    }
}
