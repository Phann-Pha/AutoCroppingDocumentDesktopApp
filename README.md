# Auto-Crop ID — Document / National ID Card Auto-Cropping

A Java desktop app (Swing + OpenCV) that finds a National ID card in a casual photo, corrects
the perspective, and exports a clean, straightened crop. Built for the DIPA course project
(see `docs/proposal/Auto_Cropping_ID_Card_Proposal.pdf`).

---

## Features

* Load a photo (file chooser, drag-and-drop) or capture it from a **webcam**, with a live outline of the detected card
* **Automatic corner detection** using a contour pipeline, with a Hough-line fallback
* **ID-1 aspect-ratio validation** (ISO/IEC 7810, 85.60 × 53.98 mm ≈ 1.586 : 1)
* **Four-point perspective correction** to a 1012 × 638 px card (300 dpi)
* **Draggable corner handles** with a magnifier; the crop updates live
* **Pipeline viewer**: grayscale, CLAHE, blur, edge map, and every candidate map
* **Batch mode** for whole folders (GUI or CLI); low-confidence crops are listed for review
* **Evaluation tools** (proposal §3.4): mock-card generator with known corners, and a corner-accuracy report for labelled folders

---

## Real-photo benchmark (Kaggle receipts, supplementary)

A loader and benchmark for the Kaggle *OCR Receipts Text Detection* dataset (20 annotated photos,
CC BY-NC-ND 4.0, not committed) are included as an extra check on real photos. They are outside the
proposal's ID-card scope and are not used to tune the ID-card pipeline.
Run `scripts/download_receipts_dataset.sh`, then `--evaluate-receipts <dir> [overlayDir]`.
Results and review: [`docs/datasets/kaggle-ocr-receipts.md`](docs/datasets/kaggle-ocr-receipts.md).

---

## Project structure

The layout follows the reference SDK structure (`docs/simple_structure`): an `app` module
for the UI and a reusable `DocumentScanner` library module.

```
AutoCroppingDocumentDesktopApp
├── app/                                   Swing desktop application
│   └── src/main/java/com/domain/pha/app
│       ├── Main.java                      GUI launcher + command-line modes
│       └── ui/
│           ├── MainFrame.java             main window, batch, evaluation dialogs
│           ├── ImageCanvas.java           image + draggable corner handles + loupe
│           ├── PreviewPanel.java          cropped-result preview
│           └── WebcamDialog.java          live webcam capture with detection overlay
│
├── DocumentScanner/                       image-processing library (no UI)
│   └── src/main/java/com/domain/pha/documentscanner
│       ├── core/config/                   DocumentScannerConfig (Builder), ScanResultHandler,
│       │                                  ImageUtils (Mat ↔ BufferedImage), FileUtils, OpenCVLoader
│       ├── core/options/                  DocumentScannerOptions (JPEG/PNG/BMP), DocumentType, DetectionMethod
│       ├── core/manager/                  DocumentScannerManager (entry point), DocumentScannerSession (webcam), ScanResult
│       ├── core/model/                    Quad, DetectionResult
│       ├── core/processor/                DocumentImageProcessor, EdgeDetector, ContourQuadDetector,
│       │                                  HoughQuadDetector, QuadValidator, CandidateSelector,
│       │                                  QuadRefiner, PerspectiveTransformer
│       ├── core/processor/pixel/          ConnectedComponentLabeler, DistanceMetrics   (lecture algorithms)
│       ├── core/evaluation/               SyntheticCardGenerator, DetectionEvaluator, EvaluationReport
│       └── exceptions/                    DocumentScannerException
│
└── docs/                                  proposal, lectures, reference papers
```

### Architecture

```
DocumentScannerManager ──────────────── single entry point
   ├── DocumentScannerSession            webcam lifecycle (OpenCV VideoCapture)
   ├── DocumentImageProcessor            pre-processing
   ├── ContourQuadDetector               primary detector
   ├── HoughQuadDetector                 fallback detector
   ├── QuadValidator / CandidateSelector scoring + choosing the card
   ├── QuadRefiner                       side snapping
   ├── PerspectiveTransformer            four-point warp
   └── ScanResultHandler                 optional callbacks
```

```java
DocumentScannerManager scanner = new DocumentScannerManager(
        new DocumentScannerConfig.Builder().setDocumentType(DocumentType.ID_CARD).build());
ScanResult r = scanner.scan(new File("photo.jpg"));
if (r.hasCrop()) scanner.save(r, new File("photo_cropped.jpg"));
else r = scanner.adjust(r, myCorners);            // manual corners
```

---

## Processing pipeline

| # | Stage (proposal §3.2) | Implementation | Course / reference link |
|---|---|---|---|
| 1 | Acquisition | `FileUtils.read` (EXIF-aware), `DocumentScannerSession` (webcam) | Lec 01: digital images |
| 2 | Pre-processing | resize to 800 px, grayscale, **CLAHE** contrast normalisation, Gaussian blur | Lec 03: neighbourhood (mask) operations ΣWᵢZᵢ |
| 3 | Edge / binary maps | auto-threshold Canny, fixed Canny, per-channel colour Canny, Otsu (both polarities), morphological gradient, global **threshold sweep** | Canny (1986); multi-threshold contour search from Irimia et al. (2022), *Official Document Identification…* |
| 4 | Noise removal | **two-pass connected-component labeling** (8-connectivity, union-find equivalences) removes tiny blobs | Lec 02: adjacency, connectivity, CCL |
| 5 | Contours → quads | `findContours` → convex hull → `approxPolyDP` (4 vertices); 4-vertex subsets when a touching object adds vertices; `minAreaRect` for very rectangular hulls; robust **line fit per side** to recover the virtual corners of rounded cards | proposal §2.1 |
| 6 | Hough fallback | `HoughLinesP` → up to 3 dominant orientation pairs → collinear line clusters → every pair of pairs intersected | Duda & Hart (1972), proposal §3.3 |
| 7 | Validation | convex, angles 45–135°, area ≥ 4 %, **aspect ratio 1.586 ± 20 %** | ISO/IEC 7810 ID-1, proposal §2.4 |
| 8 | Scoring | edge support (35 %), inside/outside **boundary contrast** (30 %), √area (25 %), ratio fit (10 %), −0.06 per **shading side** (brightness step without a chromaticity change) | intrinsic images I = A × S (Tappen et al., 2005) |
| 9 | Card vs printed rectangles | prefer a well-supported candidate that **contains** the best one, is ≥ 25 % larger and fits the ratio at least as well (rejects photo box, header band, printed rules); 4–25 % larger near-duplicates only with edge support ≥ 0.9 and **sharp** sides (rejects drop-shadow rims) | — |
| 10 | Side snapping | each side's endpoints shifted ±6 px to maximise a narrow colour step across the edge, then sides re-intersected | — |
| 11 | Perspective transform | `getPerspectiveTransform` + `warpPerspective` (cubic) to 1012 × 638; portrait detections are rotated to landscape | proposal §2.2 |
| 12 | Manual correction / export | draggable corners, JPEG/PNG/BMP export | proposal §3.3 |

Corner errors are measured with the **Euclidean distance** D<sub>e</sub>. `DistanceMetrics` also
implements the city-block D₄ and chessboard D₈ metrics from Lecture 03.

---

## Build & run

Requirements: JDK 17+ (tested on JDK 24). OpenCV 4.9 comes from Maven
(`org.openpnp:opencv`) with native libraries for macOS (arm64/x64), Windows and Linux, so nothing
needs to be installed separately.

```bash
./gradlew :app:run                 # start the GUI
./gradlew test                     # unit + accuracy tests
./gradlew :app:fatJar              # app/build/libs/AutoCropID-all.jar
java --enable-native-access=ALL-UNNAMED -jar app/build/libs/AutoCropID-all.jar
```

Command-line modes (`./gradlew :app:installDist`, then `app/build/install/app/bin/app …`):

```
--batch <inputDir> <outputDir> [--type ID_CARD|A4_PAPER|ANY]
--generate <outputDir> [count] [EASY|NORMAL|HARD]     mock-card photos + ground_truth.csv
--evaluate <datasetDir> [tolerancePx]                 needs ground_truth.csv
--evaluate-synthetic [countPerLevel] [seed] [--artifacts]   --artifacts adds blur, noise, JPEG, exposure
--evaluate-receipts <datasetDir> [overlayDir]         supplementary Kaggle receipts benchmark
```

On macOS, the first webcam use asks for camera permission for your terminal or IDE.

---

## Evaluation (proposal §3.4)

For privacy, testing uses **generated mock cards** ("MOCK IDENTITY CARD", no real personal data)
placed on textured, cluttered backgrounds. Each image gets a random rotation, perspective tilt,
scale, drop shadow, lighting gradient and sensor noise. Because the true corners are known, the
evaluation is automatic. A detection counts as correct when **every corner is within 12 px** at
1280 × 960.

Results on held-out seeds (`--evaluate-synthetic 50 2026`, 50 images per level):

| Level | Scene | Correct | Mean time |
|---|---|---|---|
| EASY | ≤ 15° rotation, slight tilt, little clutter | **96 %** | 36 ms |
| NORMAL | ≤ 35° rotation, 6 % corner jitter, shadows, more clutter | **84 %** | 38 ms |
| HARD | any rotation, 9 % jitter, heavy clutter, low-contrast backgrounds | **52 %** | 45 ms |

How each change contributed is documented in
[`docs/evaluation/detection-improvements.md`](docs/evaluation/detection-improvements.md).

The main failure modes are:
* the card edge sits on a background of almost the same colour (e.g. a white card on white paper)
* strong perspective distorts the measured side ratio, so a rectangle printed inside the card fits 1.586 better than the card itself

Results below `ScanResult.REVIEW_THRESHOLD` (0.72) are flagged for review in the GUI and in batch
mode. On 450 mock photos (seeds 2026, 7777, 4242) this flags 79 % of the wrong detections and 13 % of
the correct ones.

To evaluate **real photos**, put them in a folder with a `ground_truth.csv` file:

```
file,x1,y1,x2,y2,x3,y3,x4,y4        # any corner order
card01.jpg,412,233,1388,301,1342,925,371,858
```

Then run `--evaluate <folder> 15`, or use *Tools → Evaluate on labelled folder* in the GUI.

---

## References

* Canny, J. (1986). A Computational Approach to Edge Detection. *IEEE TPAMI* 8(6).
* Duda, R. O., & Hart, P. E. (1972). Use of the Hough Transformation to Detect Lines and Curves in Pictures. *CACM* 15(1).
* Gonzalez, R. C., & Woods, R. E. *Digital Image Processing*, 3rd ed. (`docs/refs`).
* Irimia, C. et al. (2022). Official Document Identification and Data Extraction using Templates and OCR. *Procedia CS* 207 (`docs/refs`).
* Carta, S. et al. (2024). An End-to-End OCR-Free Solution for Identity Document Information Extraction. *Procedia CS* 246 (`docs/refs`): downstream use of the crops.
* Tappen, M. F., Freeman, W. T., & Adelson, E. H. (2005). Recovering Intrinsic Images from a Single Image. *IEEE TPAMI* 27(9).
* ISO/IEC 7810:2019, Identification cards — Physical characteristics.
* Kor Sokchea, DIPA lectures 01–03 (`docs/lecture`).

## Author

PHANN PHA
