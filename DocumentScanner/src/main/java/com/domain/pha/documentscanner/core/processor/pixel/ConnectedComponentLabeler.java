package com.domain.pha.documentscanner.core.processor.pixel;

import org.opencv.core.CvType;
import org.opencv.core.Mat;

/**
 * Two-pass connected-component labeling (Lecture 02 - Connected Component Labeling).
 * <p>
 * The image is scanned left-to-right, top-to-bottom. For a foreground pixel p the already-visited
 * neighbours are examined: the upper (r) and left (t) neighbours for 4-connectivity, plus the two
 * upper diagonals (q, s) for 8-connectivity.
 * <ul>
 *   <li>no labelled neighbour  -&gt; assign a new label</li>
 *   <li>one labelled neighbour -&gt; copy its label</li>
 *   <li>several different labels -&gt; take one and record the labels as equivalent</li>
 * </ul>
 * A second pass replaces every label with the representative of its equivalence class
 * (union-find), giving one label per connected component.
 */
public final class ConnectedComponentLabeler {

    public enum Connectivity { FOUR, EIGHT }

    /** Labeling output: {@code labels[y*width+x]} is 0 for background, 1..count for components. */
    public record Result(int width, int height, int[] labels, int count, int[] areas) {
        public int largestLabel() {
            int best = 0;
            for (int i = 1; i <= count; i++) if (areas[i] > areas[best]) best = i;
            return best;
        }
    }

    private ConnectedComponentLabeler() {
    }

    /** Labels pixels whose value is non-zero (V = {1..255}). */
    public static Result label(byte[] pixels, int width, int height, Connectivity connectivity) {
        int[] labels = new int[width * height];
        int[] parent = new int[width * height / 2 + 2];
        int next = 1;

        // ---- Pass 1: provisional labels + equivalences
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                if (pixels[i] == 0) continue;

                int best = 0;
                int[] neighbours = previousNeighbours(labels, width, x, y, connectivity);
                for (int n : neighbours) {
                    if (n == 0) continue;
                    if (best == 0) best = n;
                    else if (n != best) union(parent, best, n);
                }
                if (best == 0) {
                    if (next >= parent.length) parent = java.util.Arrays.copyOf(parent, parent.length * 2);
                    parent[next] = next;
                    best = next++;
                }
                labels[i] = best;
            }
        }

        // ---- Pass 2: resolve equivalences, relabel 1..count
        int[] compact = new int[next];
        int count = 0;
        for (int l = 1; l < next; l++) {
            int root = find(parent, l);
            if (compact[root] == 0) compact[root] = ++count;
            compact[l] = compact[root];
        }
        int[] areas = new int[count + 1];
        for (int i = 0; i < labels.length; i++) {
            if (labels[i] != 0) {
                labels[i] = compact[labels[i]];
                areas[labels[i]]++;
            }
        }
        return new Result(width, height, labels, count, areas);
    }

    public static Result label(Mat binary, Connectivity connectivity) {
        if (binary.type() != CvType.CV_8UC1) throw new IllegalArgumentException("Expected CV_8UC1 binary image");
        Mat m = binary.isContinuous() ? binary : binary.clone();
        byte[] data = new byte[(int) m.total()];
        m.get(0, 0, data);
        return label(data, m.cols(), m.rows(), connectivity);
    }

    /** Returns a copy of {@code binary} without components smaller than {@code minArea} pixels. */
    public static Mat removeSmallComponents(Mat binary, int minArea, Connectivity connectivity) {
        Result r = label(binary, connectivity);
        byte[] out = new byte[r.labels.length];
        for (int i = 0; i < out.length; i++) {
            int l = r.labels[i];
            if (l != 0 && r.areas[l] >= minArea) out[i] = (byte) 255;
        }
        Mat mat = new Mat(binary.rows(), binary.cols(), CvType.CV_8UC1);
        mat.put(0, 0, out);
        return mat;
    }

    private static int[] previousNeighbours(int[] labels, int w, int x, int y, Connectivity c) {
        int left = x > 0 ? labels[y * w + x - 1] : 0;                      // t
        int up = y > 0 ? labels[(y - 1) * w + x] : 0;                       // r
        if (c == Connectivity.FOUR) return new int[]{up, left};
        int upLeft = (x > 0 && y > 0) ? labels[(y - 1) * w + x - 1] : 0;    // q
        int upRight = (x < w - 1 && y > 0) ? labels[(y - 1) * w + x + 1] : 0; // s
        return new int[]{up, left, upLeft, upRight};
    }

    private static int find(int[] parent, int a) {
        while (parent[a] != a) {
            parent[a] = parent[parent[a]];
            a = parent[a];
        }
        return a;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a), rb = find(parent, b);
        if (ra != rb) parent[Math.max(ra, rb)] = Math.min(ra, rb);
    }
}
