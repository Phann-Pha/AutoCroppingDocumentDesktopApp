package com.domain.pha.documentscanner.core.evaluation;

import com.domain.pha.documentscanner.core.config.FileUtils;
import com.domain.pha.documentscanner.core.model.Quad;
import com.domain.pha.documentscanner.exceptions.DocumentScannerException;
import org.opencv.core.MatOfInt;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.imgproc.Imgproc;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Loader for the Kaggle "OCR Receipts Text Detection" dataset
 * ({@code trainingdatapro/ocr-receipts-text-detection}, CC BY-NC-ND 4.0), and for any CVAT 1.1
 * image export with the same shape.
 * <p>
 * Layout: {@code images/*.jpg} plus {@code annotations.xml}. Each {@code <image>} holds one
 * {@code <polygon label="receipt">} outlining the whole receipt (6 to 81 vertices, following torn
 * or curled edges) and {@code <box>} elements for the text fields (shop, item, date_time, total),
 * which are ignored here. The receipt polygon is reduced to four corners
 * ({@link #polygonToQuad}) so it can be compared with the scanner's quadrilateral.
 */
public final class CvatReceiptDataset {
    public static final String ANNOTATIONS_FILE = "annotations.xml";
    public static final String DOCUMENT_LABEL = "receipt";

    private CvatReceiptDataset() {
    }

    /**
     * One annotated photo.
     *
     * @param sample  image plus the 4-corner ground truth derived from the polygon
     * @param polygon the original annotated outline (image coordinates)
     * @param cutOff  the receipt touches the image border, i.e. part of it is outside the photo
     */
    public record ReceiptSample(LabeledSample sample, Point[] polygon, boolean cutOff) {
        public String name() {
            return sample.name();
        }
    }

    public static List<ReceiptSample> load(File datasetDir) throws DocumentScannerException {
        File xml = new File(datasetDir, ANNOTATIONS_FILE);
        if (!xml.isFile()) throw new DocumentScannerException("Missing " + xml);
        Document doc = parse(xml);

        List<ReceiptSample> out = new ArrayList<>();
        NodeList images = doc.getElementsByTagName("image");
        for (int i = 0; i < images.getLength(); i++) {
            Element img = (Element) images.item(i);
            String name = img.getAttribute("name");
            int width = Integer.parseInt(img.getAttribute("width"));
            int height = Integer.parseInt(img.getAttribute("height"));
            Point[] polygon = receiptPolygon(img);
            if (polygon == null) continue; // image without a document outline: nothing to evaluate

            File file = new File(datasetDir, name);
            LabeledSample sample = new LabeledSample(name, FileUtils.read(file), polygonToQuad(polygon));
            out.add(new ReceiptSample(sample, polygon, touchesBorder(polygon, width, height)));
        }
        out.sort((a, b) -> compareNatural(a.name(), b.name()));
        return out;
    }

    /** All samples as plain labelled samples, for {@link DetectionEvaluator}. */
    public static List<LabeledSample> toLabeledSamples(List<ReceiptSample> samples) {
        return samples.stream().map(ReceiptSample::sample).toList();
    }

    /**
     * Reduces an outline to four corners: convex hull, then Douglas-Peucker with a growing
     * tolerance until exactly four vertices remain. If no tolerance gives four (very rounded
     * outlines), falls back to the extreme points along the two diagonals.
     */
    public static Quad polygonToQuad(Point[] polygon) {
        if (polygon.length < 4) throw new IllegalArgumentException("Polygon needs at least 4 points");
        MatOfPoint2f hull = convexHull(polygon);
        double perimeter = Imgproc.arcLength(hull, true);
        for (double eps = 0.005; eps <= 0.15; eps += 0.005) {
            MatOfPoint2f approx = new MatOfPoint2f();
            Imgproc.approxPolyDP(hull, approx, eps * perimeter, true);
            if (approx.rows() == 4) return Quad.fromUnordered(approx.toArray());
            if (approx.rows() < 4) break;
        }
        return diagonalExtremes(hull.toArray());
    }

    private static Quad diagonalExtremes(Point[] pts) {
        Point tl = pts[0], tr = pts[0], br = pts[0], bl = pts[0];
        for (Point p : pts) {
            if (p.x + p.y < tl.x + tl.y) tl = p;
            if (p.x - p.y > tr.x - tr.y) tr = p;
            if (p.x + p.y > br.x + br.y) br = p;
            if (p.y - p.x > bl.y - bl.x) bl = p;
        }
        return new Quad(tl, tr, br, bl);
    }

    private static MatOfPoint2f convexHull(Point[] polygon) {
        MatOfPoint contour = new MatOfPoint();
        Point[] rounded = new Point[polygon.length];
        for (int i = 0; i < polygon.length; i++) rounded[i] = new Point(Math.round(polygon[i].x), Math.round(polygon[i].y));
        contour.fromArray(rounded);
        MatOfInt idx = new MatOfInt();
        Imgproc.convexHull(contour, idx);
        int[] ids = idx.toArray();
        Point[] hull = new Point[ids.length];
        for (int i = 0; i < ids.length; i++) hull[i] = polygon[ids[i]];
        return new MatOfPoint2f(hull);
    }

    private static Point[] receiptPolygon(Element image) throws DocumentScannerException {
        NodeList polys = image.getElementsByTagName("polygon");
        for (int i = 0; i < polys.getLength(); i++) {
            Element p = (Element) polys.item(i);
            if (DOCUMENT_LABEL.equals(p.getAttribute("label"))) return parsePoints(p.getAttribute("points"));
        }
        return null;
    }

    static Point[] parsePoints(String points) throws DocumentScannerException {
        String[] pairs = points.trim().split(";");
        Point[] out = new Point[pairs.length];
        for (int i = 0; i < pairs.length; i++) {
            String[] xy = pairs[i].split(",");
            if (xy.length != 2) throw new DocumentScannerException("Malformed CVAT points: " + pairs[i]);
            out[i] = new Point(Double.parseDouble(xy[0]), Double.parseDouble(xy[1]));
        }
        return out;
    }

    private static boolean touchesBorder(Point[] polygon, int width, int height) {
        double m = 1.5;
        for (Point p : polygon) {
            if (p.x <= m || p.y <= m || p.x >= width - 1 - m || p.y >= height - 1 - m) return true;
        }
        return false;
    }

    private static Document parse(File xml) throws DocumentScannerException {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            // Downloaded file: no DTDs / external entities.
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            f.setExpandEntityReferences(false);
            return f.newDocumentBuilder().parse(xml);
        } catch (Exception e) {
            throw new DocumentScannerException("Cannot parse " + xml, e);
        }
    }

    /** "images/2.jpg" before "images/10.jpg". */
    private static int compareNatural(String a, String b) {
        String da = a.replaceAll("\\D", ""), db = b.replaceAll("\\D", "");
        if (!da.isEmpty() && !db.isEmpty() && da.length() < 10 && db.length() < 10) {
            int c = Integer.compare(Integer.parseInt(da), Integer.parseInt(db));
            if (c != 0) return c;
        }
        return a.compareToIgnoreCase(b);
    }
}
