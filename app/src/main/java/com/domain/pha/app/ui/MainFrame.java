package com.domain.pha.app.ui;

import com.domain.pha.documentscanner.core.config.DocumentScannerConfig;
import com.domain.pha.documentscanner.core.config.FileUtils;
import com.domain.pha.documentscanner.core.config.ImageUtils;
import com.domain.pha.documentscanner.core.evaluation.DetectionEvaluator;
import com.domain.pha.documentscanner.core.evaluation.EvaluationReport;
import com.domain.pha.documentscanner.core.evaluation.LabeledSample;
import com.domain.pha.documentscanner.core.evaluation.SyntheticCardGenerator;
import com.domain.pha.documentscanner.core.evaluation.SyntheticCardGenerator.Difficulty;
import com.domain.pha.documentscanner.core.manager.DocumentScannerManager;
import com.domain.pha.documentscanner.core.manager.ScanResult;
import com.domain.pha.documentscanner.core.model.Quad;
import com.domain.pha.documentscanner.core.options.DetectionMethod;
import com.domain.pha.documentscanner.core.options.DocumentType;
import com.domain.pha.documentscanner.exceptions.DocumentScannerException;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import javax.swing.TransferHandler;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/** Main application window. */
public final class MainFrame extends JFrame {
    private static final String ORIGINAL_STAGE = "Original image";
    private static final Color AUTO_COLOR = new Color(0x43A047);
    private static final Color MANUAL_COLOR = new Color(0xFB8C00);
    private static final Color FAILED_COLOR = new Color(0xE53935);

    private DocumentScannerManager scanner = new DocumentScannerManager(DocumentScannerConfig.defaults());

    private final ImageCanvas canvas = new ImageCanvas();
    private final PreviewPanel preview = new PreviewPanel();
    private final JComboBox<String> stageBox = new JComboBox<>(new String[]{ORIGINAL_STAGE});
    private final JComboBox<DocumentType> typeBox = new JComboBox<>(DocumentType.values());
    private final JLabel status = new JLabel("Ready");
    private final JLabel info = new JLabel(" ");
    private final JProgressBar progress = new JProgressBar();
    private final List<JComponent> needsImage = new ArrayList<>();
    private final List<JComponent> needsCrop = new ArrayList<>();

    private ScanResult result;
    private Quad detectedQuad;
    private Mat cropped;
    private File lastDir = new File(System.getProperty("user.home"));

    public MainFrame() {
        super("Auto-Crop ID — Document / National ID Card Auto-Cropping");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setJMenuBar(buildMenu());
        add(buildToolbar(), BorderLayout.NORTH);
        add(buildCenter(), BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);
        setTransferHandler(new ImageDropHandler());
        canvas.setTransferHandler(getTransferHandler());

        canvas.onQuadDragged(this::applyManualQuad);
        stageBox.addActionListener(e -> showStage());
        typeBox.addActionListener(e -> changeDocumentType());

        updateEnabled();
        setSize(new Dimension(1320, 800));
        setLocationRelativeTo(null);
    }

    // ------------------------------------------------------------------ layout

    private JMenuBar buildMenu() {
        int mod = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        JMenuBar bar = new JMenuBar();

        JMenu file = new JMenu("File");
        file.add(item("Open image…", KeyStroke.getKeyStroke(KeyEvent.VK_O, mod), e -> openImage()));
        file.add(item("Capture from webcam…", KeyStroke.getKeyStroke(KeyEvent.VK_W, mod | KeyEvent.SHIFT_DOWN_MASK), e -> openWebcam()));
        file.add(item("Batch-crop a folder…", KeyStroke.getKeyStroke(KeyEvent.VK_B, mod), e -> batchFolder()));
        file.addSeparator();
        file.add(track(item("Save cropped image…", KeyStroke.getKeyStroke(KeyEvent.VK_S, mod), e -> saveCrop()), needsCrop));
        file.addSeparator();
        file.add(item("Exit", null, e -> dispose()));

        JMenu edit = new JMenu("Detect");
        edit.add(track(item("Run detection again", KeyStroke.getKeyStroke(KeyEvent.VK_D, mod), e -> redetect()), needsImage));
        edit.add(track(item("Reset corners to detection", KeyStroke.getKeyStroke(KeyEvent.VK_R, mod), e -> resetCorners()), needsImage));

        JMenu tools = new JMenu("Tools");
        tools.add(item("Generate mock ID card photo", KeyStroke.getKeyStroke(KeyEvent.VK_G, mod), e -> generateSample()));
        tools.add(item("Evaluate on generated mock cards…", null, e -> evaluateSynthetic()));
        tools.add(item("Evaluate on labelled folder (ground_truth.csv)…", null, e -> evaluateFolder()));

        JMenu help = new JMenu("Help");
        help.add(item("How it works", null, e -> showHelp()));

        bar.add(file);
        bar.add(edit);
        bar.add(tools);
        bar.add(help);
        return bar;
    }

    private JToolBar buildToolbar() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        tb.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        tb.add(button("Open image", e -> openImage()));
        tb.add(button("Webcam", e -> openWebcam()));
        tb.add(button("Batch folder", e -> batchFolder()));
        tb.addSeparator();
        tb.add(track(button("Detect", e -> redetect()), needsImage));
        tb.add(track(button("Reset corners", e -> resetCorners()), needsImage));
        tb.add(track(button("Save crop", e -> saveCrop()), needsCrop));
        tb.addSeparator();
        tb.add(new JLabel(" Document: "));
        typeBox.setMaximumSize(new Dimension(260, 28));
        tb.add(typeBox);
        tb.addSeparator();
        tb.add(new JLabel(" View: "));
        stageBox.setMaximumSize(new Dimension(300, 28));
        tb.add(track(stageBox, needsImage));
        return tb;
    }

    private JComponent buildCenter() {
        JPanel left = titled(canvas, "Input — drag the corner handles to adjust");
        JPanel right = new JPanel(new BorderLayout());
        right.add(titled(preview, "Cropped & straightened result"), BorderLayout.CENTER);
        info.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        info.setVerticalAlignment(JLabel.TOP);
        info.setFont(info.getFont().deriveFont(Font.PLAIN, 12f));
        right.add(info, BorderLayout.SOUTH);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setResizeWeight(0.62);
        split.setBorder(null);
        return split;
    }

    private JComponent buildStatusBar() {
        JPanel bar = new JPanel(new BorderLayout(8, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        progress.setVisible(false);
        progress.setPreferredSize(new Dimension(220, 16));
        bar.add(status, BorderLayout.CENTER);
        bar.add(progress, BorderLayout.EAST);
        return bar;
    }

    private static JPanel titled(JComponent c, String title) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder(title));
        p.add(c, BorderLayout.CENTER);
        return p;
    }

    private static JMenuItem item(String text, KeyStroke key, ActionListener l) {
        JMenuItem i = new JMenuItem(text);
        if (key != null) i.setAccelerator(key);
        i.addActionListener(l);
        return i;
    }

    private static JButton button(String text, ActionListener l) {
        JButton b = new JButton(text);
        b.setFocusable(false);
        b.addActionListener(l);
        return b;
    }

    private static <T extends JComponent> T track(T c, List<JComponent> group) {
        group.add(c);
        return c;
    }

    private void updateEnabled() {
        needsImage.forEach(c -> c.setEnabled(result != null));
        needsCrop.forEach(c -> c.setEnabled(cropped != null));
    }

    // ------------------------------------------------------------------ actions

    private void openImage() {
        JFileChooser chooser = new JFileChooser(lastDir);
        chooser.setFileFilter(new FileNameExtensionFilter("Images",
                FileUtils.IMAGE_EXTENSIONS.toArray(new String[0])));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        loadFile(chooser.getSelectedFile());
    }

    private void loadFile(File file) {
        lastDir = file.getParentFile();
        runScan("Scanning " + file.getName() + "…", () -> {
            try {
                return scanner.scan(file);
            } catch (DocumentScannerException e) {
                throw new RuntimeException(e.getMessage(), e);
            }
        });
    }

    private void openWebcam() {
        WebcamDialog.capture(this, scanner).ifPresent(frame -> runScan("Scanning webcam frame…", () -> scanner.scan(frame)));
    }

    private void generateSample() {
        Difficulty d = Difficulty.values()[(int) (Math.random() * 3)];
        LabeledSample s = new SyntheticCardGenerator(System.nanoTime()).generate("mock.jpg", 1280, 960, d);
        runScan("Scanning generated mock card (" + d + ")…", () -> scanner.scan(s.image()));
    }

    private void redetect() {
        if (result == null) return;
        Mat image = result.original();
        runScan("Detecting…", () -> scanner.scan(image));
    }

    private void resetCorners() {
        if (result == null) return;
        canvas.setQuad(detectedQuad, colorFor(result.method()));
        if (result.hasCrop()) {
            cropped = result.cropped();
            showCrop(result.method());
        } else {
            applyManualQuad(detectedQuad);
        }
    }

    private void changeDocumentType() {
        DocumentType type = (DocumentType) typeBox.getSelectedItem();
        scanner = new DocumentScannerManager(scanner.config().toBuilder().setDocumentType(type).build());
        if (result != null) redetect();
    }

    private void saveCrop() {
        if (cropped == null) return;
        String base = result.source() != null ? FileUtils.croppedFileFor(result.source(), lastDir,
                scanner.config().outputFormat()).getName() : "id_card_cropped.jpg";
        JFileChooser chooser = new JFileChooser(lastDir);
        chooser.setSelectedFile(new File(lastDir, base));
        chooser.setFileFilter(new FileNameExtensionFilter("JPEG / PNG / BMP", "jpg", "jpeg", "png", "bmp"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File target = chooser.getSelectedFile();
        if (!target.getName().contains(".")) target = new File(target.getPath() + ".jpg");
        if (target.exists() && JOptionPane.showConfirmDialog(this, target.getName() + " exists. Overwrite?",
                "Save", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            FileUtils.write(cropped, target,
                    com.domain.pha.documentscanner.core.options.DocumentScannerOptions.fromFileName(target.getName()),
                    scanner.config().jpegQuality());
            lastDir = target.getParentFile();
            status.setText("Saved " + target.getAbsolutePath());
        } catch (DocumentScannerException ex) {
            error(ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ scanning

    private void runScan(String message, Supplier<ScanResult> task) {
        busy(message);
        new SwingWorker<ScanResult, Void>() {
            @Override
            protected ScanResult doInBackground() {
                return task.get();
            }

            @Override
            protected void done() {
                idle();
                try {
                    show(get());
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    error(cause.getMessage());
                }
            }
        }.execute();
    }

    private void show(ScanResult r) {
        result = r;
        detectedQuad = r.quad();
        cropped = r.cropped();

        String selected = (String) stageBox.getSelectedItem();
        List<String> stages = new ArrayList<>();
        stages.add(ORIGINAL_STAGE);
        stages.addAll(r.stages().keySet());
        stageBox.setModel(new DefaultComboBoxModel<>(stages.toArray(new String[0])));
        stageBox.setSelectedItem(stages.contains(selected) ? selected : ORIGINAL_STAGE);
        showStage();

        canvas.setQuad(r.quad(), colorFor(r.method()));
        if (r.hasCrop()) {
            showCrop(r.method());
            String how = r.method() == DetectionMethod.CONTOUR ? "contour analysis" : "Hough-line fallback";
            status.setText(r.needsReview()
                    ? String.format("Low-confidence detection (%s, score %.2f) — please check the corners before saving.", how, r.score())
                    : String.format("Card detected by %s in %d ms. Drag the corners to fine-tune, then Save crop.", how, r.processingMillis()));
        } else {
            preview.setImage(null, "No card found — drag the four corners onto the card");
            info.setText(" ");
            status.setText("Automatic detection failed. Place the four corners manually; the crop updates live.");
        }
        updateEnabled();
    }

    private void applyManualQuad(Quad q) {
        if (result == null || q == null) return;
        cropped = scanner.crop(result.original(), q);
        canvas.setQuad(q, MANUAL_COLOR);
        showCrop(DetectionMethod.MANUAL);
        status.setText("Corners adjusted manually.");
        updateEnabled();
    }

    private void showCrop(DetectionMethod method) {
        preview.setImage(ImageUtils.toBufferedImage(cropped), "");
        Quad q = canvas.quad();
        String score = method == DetectionMethod.MANUAL ? "—" : String.format("%.2f", result.score());
        info.setText(String.format("<html><b>Method:</b> %s &nbsp; <b>Confidence:</b> %s<br>"
                        + "<b>Output:</b> %d × %d px &nbsp; <b>Measured ratio:</b> %.3f (ID-1 = 1.586)<br>"
                        + "<b>Corners:</b> %s</html>",
                method, score, cropped.cols(), cropped.rows(), q.aspectRatio(), q.toString().replace("Quad", "")));
    }

    private void showStage() {
        if (result == null) return;
        String stage = (String) stageBox.getSelectedItem();
        Mat m = result.original();
        if (stage != null && !ORIGINAL_STAGE.equals(stage) && result.stages().containsKey(stage)) {
            Mat small = result.stages().get(stage);
            m = new Mat();
            Imgproc.resize(small, m, new Size(result.original().cols(), result.original().rows()), 0, 0, Imgproc.INTER_NEAREST);
        }
        canvas.setImage(ImageUtils.toBufferedImage(m));
    }

    private static Color colorFor(DetectionMethod m) {
        return switch (m) {
            case CONTOUR, HOUGH -> AUTO_COLOR;
            case MANUAL -> MANUAL_COLOR;
            case FAILED -> FAILED_COLOR;
        };
    }

    // ------------------------------------------------------------------ batch & evaluation

    private void batchFolder() {
        File in = chooseDir("Choose the folder with ID card photos");
        if (in == null) return;
        File out = chooseDir("Choose the output folder for cropped images");
        if (out == null) return;
        File[] files = in.listFiles(FileUtils::isImage);
        if (files == null || files.length == 0) {
            error("No images found in " + in);
            return;
        }
        Arrays.sort(files);
        DocumentScannerManager batch = new DocumentScannerManager(scanner.config().toBuilder()
                .setOutputDirectory(out).setKeepDebugStages(false).build());
        progress.setMaximum(files.length);
        progress.setValue(0);
        busy("Batch processing " + files.length + " images…");

        new SwingWorker<String, Integer>() {
            @Override
            protected String doInBackground() {
                int ok = 0;
                List<String> manual = new ArrayList<>();
                List<String> review = new ArrayList<>();
                for (int i = 0; i < files.length; i++) {
                    try {
                        ScanResult r = batch.scan(files[i]);
                        if (r.hasCrop()) {
                            batch.save(r);
                            ok++;
                            if (r.needsReview()) review.add(String.format("%s (score %.2f)", files[i].getName(), r.score()));
                        } else {
                            manual.add(files[i].getName());
                        }
                    } catch (DocumentScannerException e) {
                        manual.add(files[i].getName() + " (" + e.getMessage() + ")");
                    }
                    publish(i + 1);
                }
                return String.format("Cropped %d of %d images into %s.%n%n"
                                + "Low confidence — open and check the corners (%d):%n%s%n%n"
                                + "No card found — open and place the corners manually (%d):%n%s",
                        ok, files.length, out.getAbsolutePath(),
                        review.size(), review.isEmpty() ? "none" : String.join("\n", review),
                        manual.size(), manual.isEmpty() ? "none" : String.join("\n", manual));
            }

            @Override
            protected void process(List<Integer> chunks) {
                progress.setValue(chunks.get(chunks.size() - 1));
            }

            @Override
            protected void done() {
                idle();
                try {
                    report("Batch finished", get());
                    status.setText("Batch finished.");
                } catch (Exception ex) {
                    error(ex.getMessage());
                }
            }
        }.execute();
    }

    private void evaluateSynthetic() {
        busy("Evaluating on 120 generated mock-card photos…");
        DocumentScannerManager eval = new DocumentScannerManager(scanner.config().toBuilder().setKeepDebugStages(false).build());
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                StringBuilder sb = new StringBuilder();
                long seed = System.currentTimeMillis();
                for (Difficulty d : Difficulty.values()) {
                    List<LabeledSample> samples = new SyntheticCardGenerator(seed + d.ordinal()).generate(40, 1280, 960, d);
                    EvaluationReport r = new DetectionEvaluator(eval).evaluate(samples, 12);
                    sb.append("== ").append(d).append(" ==\n").append(r.summary()).append('\n');
                }
                return sb.toString();
            }

            @Override
            protected void done() {
                idle();
                try {
                    report("Evaluation (generated mock cards, 1280×960, tolerance 12 px)", get());
                } catch (Exception ex) {
                    error(ex.getMessage());
                }
            }
        }.execute();
    }

    private void evaluateFolder() {
        File dir = chooseDir("Folder with images and " + DetectionEvaluator.GROUND_TRUTH_FILE);
        if (dir == null) return;
        String tol = JOptionPane.showInputDialog(this, "Corner tolerance in pixels:", "15");
        if (tol == null) return;
        double tolerance;
        try {
            tolerance = Double.parseDouble(tol.trim());
        } catch (NumberFormatException e) {
            error("Not a number: " + tol);
            return;
        }
        busy("Evaluating " + dir.getName() + "…");
        DocumentScannerManager eval = new DocumentScannerManager(scanner.config().toBuilder().setKeepDebugStages(false).build());
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return new DetectionEvaluator(eval).evaluate(DetectionEvaluator.loadDataset(dir), tolerance).summary();
            }

            @Override
            protected void done() {
                idle();
                try {
                    report("Evaluation: " + dir.getName(), get());
                } catch (Exception ex) {
                    error(ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage());
                }
            }
        }.execute();
    }

    private File chooseDir(String title) {
        JFileChooser chooser = new JFileChooser(lastDir);
        chooser.setDialogTitle(title);
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return null;
        lastDir = chooser.getSelectedFile();
        return chooser.getSelectedFile();
    }

    // ------------------------------------------------------------------ feedback

    private void busy(String message) {
        status.setText(message);
        progress.setVisible(true);
        if (progress.getMaximum() <= 1 || !message.startsWith("Batch")) progress.setIndeterminate(!message.startsWith("Batch"));
        setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
    }

    private void idle() {
        progress.setVisible(false);
        progress.setIndeterminate(false);
        setCursor(java.awt.Cursor.getDefaultCursor());
    }

    private void error(String message) {
        status.setText("Error: " + message);
        JOptionPane.showMessageDialog(this, message, "Error", JOptionPane.ERROR_MESSAGE);
    }

    private void report(String title, String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane scroll = new JScrollPane(area);
        scroll.setPreferredSize(new Dimension(560, 380));
        JOptionPane.showMessageDialog(this, scroll, title, JOptionPane.INFORMATION_MESSAGE);
    }

    private void showHelp() {
        report("How it works", """
                Pipeline (per image)
                 1. Pre-processing: down-scale to 800 px, grayscale, CLAHE contrast
                    normalisation, Gaussian blur (weighted neighbourhood mask).
                 2. Candidate maps: Canny (auto / fixed / per-colour-channel), Otsu
                    threshold, morphological gradient and a global threshold sweep.
                    Small blobs are removed with connected-component labeling.
                 3. findContours -> convex hull -> approxPolyDP (4 vertices), with a
                    line-fit refinement of each side for rounded card corners.
                 4. Hough-line candidates: dominant orientations, line clusters,
                    every pair intersected into a quadrilateral.
                 5. Validation: convexity, angles, minimum area and the ISO/IEC 7810
                    ID-1 aspect ratio (1.586 +/- 20 %). Score = edge support,
                    inside/outside colour contrast, area and ratio fit. The card is
                    preferred over rectangles printed inside it.
                 6. Side snapping, then a four-point perspective transform
                    (getPerspectiveTransform + warpPerspective) to 1012 x 638 px.

                Corrections
                 Drag any corner handle; the crop updates live (orange = manual).
                 Use View to inspect each intermediate stage.

                Tips
                 Contrast between card and background helps most; avoid placing a
                 white card on white paper.
                """);
    }

    /** Accepts image files dropped onto the window. */
    private final class ImageDropHandler extends TransferHandler {
        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean importData(TransferSupport support) {
            try {
                List<File> files = (List<File>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                for (File f : files) {
                    if (FileUtils.isImage(f)) {
                        loadFile(f);
                        return true;
                    }
                }
            } catch (Exception ignored) {
                // fall through
            }
            return false;
        }
    }
}
