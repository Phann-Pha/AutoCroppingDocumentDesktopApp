package com.domain.pha.documentscanner.core.evaluation;

import com.domain.pha.documentscanner.core.model.Quad;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfInt;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Generates photos of a <b>mock</b> ID-1 card (no real personal data, per the proposal's privacy
 * note) placed on a cluttered background with random rotation, perspective tilt, scale, shadow,
 * lighting gradient and sensor noise. The exact corners are known, so detection accuracy can be
 * measured automatically.
 * <p>
 * {@link #withCaptureArtifacts} adds a second, optional degradation stage modelled on the
 * sim-to-real augmentation of the Open-SciLay dataset (Kaggle, vafaeii/open-scilay): motion blur,
 * defocus, ISO sensor grain, global brightness/contrast shift and JPEG compression. It draws from
 * its own random stream so the base images for a given seed are unchanged when it is off.
 */
public final class SyntheticCardGenerator {
    private static final int CARD_W = 856, CARD_H = 540; // 85.6 x 54.0 mm * 10

    public enum Difficulty { EASY, NORMAL, HARD }

    private final Random rnd;
    private final long seed;
    private int sampleIndex;
    private Random artifactRnd;

    public SyntheticCardGenerator(long seed) {
        this.rnd = new Random(seed);
        this.seed = seed;
    }

    /** Enables the handheld-capture degradation stage (motion blur, grain, exposure, JPEG). */
    public SyntheticCardGenerator withCaptureArtifacts(long seed) {
        this.artifactRnd = new Random(seed ^ 0x5C1L);
        return this;
    }

    public List<LabeledSample> generate(int count, int width, int height, Difficulty difficulty) {
        List<LabeledSample> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(generate(String.format("mock_card_%03d.jpg", i + 1), width, height, difficulty));
        }
        return out;
    }

    public LabeledSample generate(String name, int width, int height, Difficulty difficulty) {
        // Core.randn draws from OpenCV's global RNG, not from rnd: reseed it per sample so a seed
        // always gives the same images, whatever ran before in the JVM.
        Core.setRNGSeed((int) (seed * 1_000_003L + sampleIndex++));
        Mat card = drawCard();
        Mat cardMask = roundedMask(CARD_W, CARD_H, 34);

        Mat image = background(width, height, difficulty, card);

        Point[] dst = placement(width, height, difficulty);
        MatOfPoint2f src = new MatOfPoint2f(new Point(0, 0), new Point(CARD_W - 1, 0),
                new Point(CARD_W - 1, CARD_H - 1), new Point(0, CARD_H - 1));
        Mat h = Imgproc.getPerspectiveTransform(src, new MatOfPoint2f(dst));
        Size size = new Size(width, height);

        Mat warpedMask = new Mat();
        Imgproc.warpPerspective(cardMask, warpedMask, h, size, Imgproc.INTER_LINEAR);

        // soft drop shadow
        if (difficulty != Difficulty.EASY) {
            Mat shadow = new Mat();
            Mat shift = Mat.eye(2, 3, CvType.CV_32F);
            shift.put(0, 2, 6 + rnd.nextInt(14));
            shift.put(1, 2, 6 + rnd.nextInt(14));
            Imgproc.warpAffine(warpedMask, shadow, shift, size);
            Imgproc.GaussianBlur(shadow, shadow, new Size(31, 31), 0);
            darken(image, shadow, 0.45);
        }

        Mat warpedCard = new Mat();
        Imgproc.warpPerspective(card, warpedCard, h, size, Imgproc.INTER_LINEAR);
        Mat binaryMask = new Mat();
        Imgproc.threshold(warpedMask, binaryMask, 127, 255, Imgproc.THRESH_BINARY);
        warpedCard.copyTo(image, binaryMask);

        Imgproc.GaussianBlur(image, image, new Size(3, 3), 0);
        lighting(image, difficulty == Difficulty.EASY ? 0.1 : (difficulty == Difficulty.NORMAL ? 0.3 : 0.45));
        noise(image, difficulty == Difficulty.HARD ? 9 : 4);
        if (artifactRnd != null) captureArtifacts(image, artifactRnd);

        return new LabeledSample(name, image, Quad.fromUnordered(dst));
    }

    // ------------------------------------------------------------------ card

    private Mat drawCard() {
        Scalar base = new Scalar(200 + rnd.nextInt(50), 195 + rnd.nextInt(55), 190 + rnd.nextInt(60));
        Mat card = new Mat(CARD_H, CARD_W, CvType.CV_8UC3, base);
        Scalar accent = new Scalar(rnd.nextInt(160), 60 + rnd.nextInt(120), 80 + rnd.nextInt(150));
        Imgproc.rectangle(card, new Point(0, 0), new Point(CARD_W, 95), accent, -1);
        Imgproc.putText(card, "MOCK IDENTITY CARD", new Point(40, 62), Imgproc.FONT_HERSHEY_SIMPLEX, 1.4,
                new Scalar(255, 255, 255), 3);
        // photo placeholder
        Mat photo = new Mat(290, 220, CvType.CV_8UC3, new Scalar(170, 170, 170));
        Imgproc.ellipse(photo, new Point(110, 290), new Size(95, 75), 0, 180, 360, new Scalar(120, 120, 130), -1);
        Imgproc.ellipse(photo, new Point(110, 120), new Size(55, 68), 0, 0, 360, new Scalar(120, 120, 130), -1);
        photo.copyTo(card.submat(130, 420, 40, 260));
        String[] lines = {"NAME: SAMPLE PERSON", "ID NO: 000000000", "DOB: 01.01.2000", "SEX: -   HEIGHT: ---"};
        for (int i = 0; i < lines.length; i++) {
            Imgproc.putText(card, lines[i], new Point(300, 170 + i * 55), Imgproc.FONT_HERSHEY_SIMPLEX, 1.0,
                    new Scalar(40, 40, 40), 2);
        }
        for (int i = 0; i < 3; i++) {
            Imgproc.line(card, new Point(40, 455 + i * 22), new Point(CARD_W - 40, 455 + i * 22),
                    new Scalar(90, 90, 90), 3);
        }
        return card;
    }

    private static Mat roundedMask(int w, int h, int r) {
        Mat m = Mat.zeros(h, w, CvType.CV_8UC1);
        Scalar white = new Scalar(255);
        Imgproc.rectangle(m, new Point(r, 0), new Point(w - 1 - r, h - 1), white, -1);
        Imgproc.rectangle(m, new Point(0, r), new Point(w - 1, h - 1 - r), white, -1);
        for (Point c : new Point[]{new Point(r, r), new Point(w - 1 - r, r), new Point(w - 1 - r, h - 1 - r), new Point(r, h - 1 - r)}) {
            Imgproc.circle(m, c, r, white, -1);
        }
        return m;
    }

    // ------------------------------------------------------------------ scene

    private Mat background(int w, int h, Difficulty difficulty, Mat card) {
        Scalar base;
        if (difficulty == Difficulty.HARD && rnd.nextDouble() < 0.4) {
            // low contrast: background close to the card colour
            double[] c = card.get(CARD_H - 10, CARD_W / 2);
            base = new Scalar(c[0] - 35 - rnd.nextInt(20), c[1] - 35 - rnd.nextInt(20), c[2] - 35 - rnd.nextInt(20));
        } else {
            base = new Scalar(30 + rnd.nextInt(130), 30 + rnd.nextInt(130), 30 + rnd.nextInt(130));
        }
        Mat bg = new Mat(h, w, CvType.CV_8UC3, base);

        // texture (wood/fabric-like): blurred noise
        Mat tex = new Mat(h, w, CvType.CV_16SC3);
        Core.randn(tex, 0, 25);
        Imgproc.GaussianBlur(tex, tex, new Size(0, 0), 2 + rnd.nextInt(4), 0.8);
        Mat bg16 = new Mat();
        bg.convertTo(bg16, CvType.CV_16SC3);
        Core.add(bg16, tex, bg16);
        bg16.convertTo(bg, CvType.CV_8UC3);

        int clutter = difficulty == Difficulty.EASY ? 2 : (difficulty == Difficulty.NORMAL ? 6 : 12);
        for (int i = 0; i < clutter; i++) {
            Scalar c = new Scalar(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256));
            switch (rnd.nextInt(4)) {
                case 0 -> Imgproc.line(bg, rndPoint(w, h), rndPoint(w, h), c, 2 + rnd.nextInt(6));
                case 1 -> Imgproc.circle(bg, rndPoint(w, h), 20 + rnd.nextInt(80), c, rnd.nextBoolean() ? -1 : 3);
                case 2 -> { // object-sized box (phone, notebook, wallet)
                    Point p = rndPoint(w, h);
                    Point q = new Point(p.x + (rnd.nextDouble() - 0.5) * 0.6 * w, p.y + (rnd.nextDouble() - 0.5) * 0.6 * h);
                    Imgproc.rectangle(bg, p, q, c, rnd.nextBoolean() ? -1 : 4);
                }
                default -> { // a sheet of paper partly outside the frame (wrong aspect ratio)
                    Point p = new Point(rnd.nextBoolean() ? -w * 0.1 : w * 0.75, rnd.nextInt(h));
                    Imgproc.rectangle(bg, p, new Point(p.x + w * 0.35, p.y + h * 0.6),
                            new Scalar(225, 225, 225), -1);
                }
            }
        }
        return bg;
    }

    private Point[] placement(int w, int h, Difficulty difficulty) {
        double maxAngle = difficulty == Difficulty.EASY ? 15 : (difficulty == Difficulty.NORMAL ? 35 : 90);
        double jitter = difficulty == Difficulty.EASY ? 0.02 : (difficulty == Difficulty.NORMAL ? 0.06 : 0.09);
        for (int attempt = 0; attempt < 100; attempt++) {
            double cardW = w * (0.35 + rnd.nextDouble() * 0.30);
            double cardH = cardW * CARD_H / CARD_W;
            double angle = Math.toRadians((rnd.nextDouble() * 2 - 1) * maxAngle);
            double cx = w * (0.3 + rnd.nextDouble() * 0.4), cy = h * (0.3 + rnd.nextDouble() * 0.4);
            double[][] rel = {{-cardW / 2, -cardH / 2}, {cardW / 2, -cardH / 2}, {cardW / 2, cardH / 2}, {-cardW / 2, cardH / 2}};
            Point[] pts = new Point[4];
            boolean inside = true;
            for (int i = 0; i < 4; i++) {
                double x = rel[i][0] * Math.cos(angle) - rel[i][1] * Math.sin(angle);
                double y = rel[i][0] * Math.sin(angle) + rel[i][1] * Math.cos(angle);
                x += cx + (rnd.nextDouble() * 2 - 1) * jitter * cardW;
                y += cy + (rnd.nextDouble() * 2 - 1) * jitter * cardH;
                pts[i] = new Point(x, y);
                if (x < 0.03 * w || y < 0.03 * h || x > 0.97 * w || y > 0.97 * h) inside = false;
            }
            if (inside) return pts;
        }
        double cw = w * 0.5, ch = cw * CARD_H / CARD_W;
        return new Point[]{new Point(w / 2.0 - cw / 2, h / 2.0 - ch / 2), new Point(w / 2.0 + cw / 2, h / 2.0 - ch / 2),
                new Point(w / 2.0 + cw / 2, h / 2.0 + ch / 2), new Point(w / 2.0 - cw / 2, h / 2.0 + ch / 2)};
    }

    private Point rndPoint(int w, int h) {
        return new Point(rnd.nextInt(w), rnd.nextInt(h));
    }

    private static void darken(Mat image, Mat mask, double strength) {
        Mat factor = new Mat();
        mask.convertTo(factor, CvType.CV_32F, -strength / 255.0, 1.0);
        Mat f3 = new Mat();
        Core.merge(List.of(factor, factor, factor), f3);
        Mat img = new Mat();
        image.convertTo(img, CvType.CV_32FC3);
        Core.multiply(img, f3, img);
        img.convertTo(image, CvType.CV_8UC3);
    }

    /** Linear illumination gradient across a random direction: gain in [1-s, 1+s/2]. */
    private void lighting(Mat image, double strength) {
        int w = image.cols(), h = image.rows();
        double a = rnd.nextDouble() * Math.PI * 2, dx = Math.cos(a), dy = Math.sin(a);
        double norm = Math.abs(dx) * w + Math.abs(dy) * h;
        float[] gain = new float[w * h];
        double minProj = Math.min(0, dx * w) + Math.min(0, dy * h);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double t = (x * dx + y * dy - minProj) / norm; // 0..1
                gain[y * w + x] = (float) (1 - strength + 1.5 * strength * t);
            }
        }
        Mat g = new Mat(h, w, CvType.CV_32F);
        g.put(0, 0, gain);
        Mat g3 = new Mat();
        Core.merge(List.of(g, g, g), g3);
        Mat img = new Mat();
        image.convertTo(img, CvType.CV_32FC3);
        Core.multiply(img, g3, img);
        img.convertTo(image, CvType.CV_8UC3);
    }

    private static void noise(Mat image, double sigma) {
        Mat n = new Mat(image.size(), CvType.CV_16SC3);
        Core.randn(n, 0, sigma);
        Mat img = new Mat();
        image.convertTo(img, CvType.CV_16SC3);
        Core.add(img, n, img);
        img.convertTo(image, CvType.CV_8UC3);
    }

    // ------------------------------------------------------------------ capture artifacts

    /**
     * Each artifact is applied independently with its own probability, so samples see a random
     * mix (as in an Albumentations {@code Compose} of {@code OneOf}/probabilistic transforms).
     */
    static void captureArtifacts(Mat image, Random r) {
        if (r.nextDouble() < 0.5) motionBlur(image, 5 + r.nextInt(11), r.nextDouble() * 180);
        else if (r.nextDouble() < 0.5) Imgproc.GaussianBlur(image, image, new Size(0, 0), 1.0 + r.nextDouble() * 1.5);
        if (r.nextDouble() < 0.7) {
            double alpha = 0.6 + r.nextDouble() * 0.7;          // contrast 0.6..1.3
            double beta = (r.nextDouble() * 2 - 1) * 45;         // brightness +-45
            image.convertTo(image, -1, alpha, beta);
        }
        if (r.nextDouble() < 0.6) isoNoise(image, 0.6 + r.nextDouble() * 1.2, r.nextDouble() * 6);
        if (r.nextDouble() < 0.7) jpeg(image, 35 + r.nextInt(46));
    }

    /** Linear motion-blur PSF: a 1-px line of {@code length} at {@code angleDeg}, normalised to sum 1. */
    static void motionBlur(Mat image, int length, double angleDeg) {
        Mat k = Mat.zeros(length, length, CvType.CV_32F);
        double c = (length - 1) / 2.0, a = Math.toRadians(angleDeg);
        Point p1 = new Point(c - Math.cos(a) * c, c - Math.sin(a) * c);
        Point p2 = new Point(c + Math.cos(a) * c, c + Math.sin(a) * c);
        Imgproc.line(k, p1, p2, new Scalar(1), 1, Imgproc.LINE_AA);
        Core.divide(k, new Scalar(Core.sumElems(k).val[0]), k);
        Imgproc.filter2D(image, image, -1, k);
    }

    /**
     * ISO grain: luminance (shot) noise whose sigma grows with sqrt(intensity), as for photon
     * counting, plus a smaller per-channel colour noise.
     */
    static void isoNoise(Mat image, double shotGain, double colorSigma) {
        Mat img = new Mat();
        image.convertTo(img, CvType.CV_32FC3);
        Mat gray = new Mat();
        Imgproc.cvtColor(img, gray, Imgproc.COLOR_BGR2GRAY);
        Mat sigma = new Mat();
        Core.sqrt(gray, sigma);
        Core.multiply(sigma, new Scalar(shotGain), sigma);
        Mat n = new Mat(gray.size(), CvType.CV_32F);
        Core.randn(n, 0, 1);
        Core.multiply(n, sigma, n);
        Mat n3 = new Mat();
        Core.merge(List.of(n, n, n), n3);
        Core.add(img, n3, img);
        if (colorSigma > 0) {
            Mat cn = new Mat(img.size(), CvType.CV_32FC3);
            Core.randn(cn, 0, colorSigma);
            Core.add(img, cn, img);
        }
        img.convertTo(image, CvType.CV_8UC3);
    }

    static void jpeg(Mat image, int quality) {
        MatOfByte buf = new MatOfByte();
        Imgcodecs.imencode(".jpg", image, buf, new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, quality));
        Imgcodecs.imdecode(buf, Imgcodecs.IMREAD_COLOR).copyTo(image);
    }
}
