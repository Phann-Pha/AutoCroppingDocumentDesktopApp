package com.domain.pha.app.ui;

import com.domain.pha.documentscanner.core.config.ImageUtils;
import com.domain.pha.documentscanner.core.manager.DocumentScannerManager;
import com.domain.pha.documentscanner.core.model.DetectionResult;
import com.domain.pha.documentscanner.exceptions.DocumentScannerException;
import org.opencv.core.Mat;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Live webcam preview with the detected card outlined in real time. "Capture" returns the
 * current full-resolution frame to the main window.
 */
public final class WebcamDialog extends JDialog {
    private final DocumentScannerManager scanner;
    private final ImageCanvas canvas = new ImageCanvas();
    private final JLabel status = new JLabel("Starting camera…");
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "webcam-worker");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final Timer timer;
    private volatile Mat lastFrame;
    private Mat captured;

    private WebcamDialog(JFrame owner, DocumentScannerManager scanner) {
        super(owner, "Webcam capture", true);
        this.scanner = scanner;
        canvas.setPlaceholder("Waiting for camera…");

        JButton capture = new JButton("Capture");
        JButton cancel = new JButton("Cancel");
        capture.addActionListener(e -> {
            if (lastFrame != null) {
                captured = lastFrame.clone();
                close();
            }
        });
        cancel.addActionListener(e -> close());

        JPanel south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        south.add(status, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(cancel);
        buttons.add(capture);
        south.add(buttons, BorderLayout.EAST);

        getContentPane().add(canvas, BorderLayout.CENTER);
        getContentPane().add(south, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(capture);
        setSize(960, 680);
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                close();
            }
        });

        timer = new Timer(66, e -> tick());
    }

    /** Shows the dialog; returns the captured frame or empty if cancelled / no camera. */
    public static Optional<Mat> capture(JFrame owner, DocumentScannerManager scanner) {
        try {
            scanner.startCamera();
        } catch (DocumentScannerException ex) {
            JOptionPane.showMessageDialog(owner, ex.getMessage(), "Camera unavailable", JOptionPane.ERROR_MESSAGE);
            return Optional.empty();
        }
        WebcamDialog dialog = new WebcamDialog(owner, scanner);
        dialog.timer.start();
        dialog.setVisible(true); // blocks (modal)
        return Optional.ofNullable(dialog.captured);
    }

    private void tick() {
        if (!busy.compareAndSet(false, true)) return; // previous frame still processing
        worker.submit(() -> {
            try {
                Mat frame = scanner.captureFrame();
                Optional<DetectionResult> det = scanner.detect(frame);
                lastFrame = frame;
                var img = ImageUtils.toBufferedImage(frame);
                SwingUtilities.invokeLater(() -> {
                    canvas.setImage(img);
                    canvas.setQuad(det.map(DetectionResult::quad).orElse(null), new Color(0x43A047));
                    status.setText(det.map(d -> String.format("Card detected (%s, score %.2f) — press Capture",
                            d.method(), d.score())).orElse("No card detected — you can still capture and adjust corners"));
                });
            } catch (DocumentScannerException ex) {
                SwingUtilities.invokeLater(() -> status.setText(ex.getMessage()));
            } finally {
                busy.set(false);
            }
        });
    }

    private void close() {
        timer.stop();
        worker.shutdown();
        try {
            worker.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        scanner.stopCamera();
        dispose();
    }
}
