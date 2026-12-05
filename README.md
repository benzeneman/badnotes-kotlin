# BadNotes (Kotlin)

Native Android handwriting + PDF note-taking prototype focused on low-latency ink.
Application id `com.badnotes.app` (the Play listing of the old BadNotes app; Kotlin packages stay `com.badnotes.ink`), minSdk 29, Jetpack Compose UI.

## Architecture

```
Compose UI (home grid, toolbar, palette, selection bar, reference panel)
  └─ InkCanvasView (SurfaceView)                          render/InkCanvasView.kt
       ├─ input: requestUnbufferedDispatch + all historical samples → Ink StrokeInputBatch
       ├─ MotionEventPredictor (androidx.input) → "predicted" inputs, replaced every event
       ├─ front layer: CanvasFrontBufferedRenderer (androidx.graphics) + Ink InProgressStroke
       │     only the region Ink reports as changed is cleared and redrawn
       ├─ scene layer: SceneRenderer, scheduled on Choreographer VSync (never fixed timers)
       │     desk → page → cached tiles / scaled tiles / vector fallback → overlays
       └─ FrameRateController: Surface.setFrameRate (11+), SurfaceControl votes,
             preferredDisplayModeId fallback (10); highest rate while active, released when idle
TileCache (render/TileCache.kt): 256px tiles per zoom level, LRU by bytes, 2 background workers
PageRenderer: PDF (PDFium) → images → highlighter layer (MULTIPLY) → ink layer
NoteEditor (engine/): one edit thread for eraser/undo/lasso/images; pen strokes commit on the
     render thread so the stroke is in the model before the frame that replaces the live ink
QualityGovernor: JankStats + measured scene render time vs frame budget (16.6/11.1/8.3 ms)
     → coarser tiles while zooming, smaller cache, no shadows, no filtering; steps back up
RenderBackend: seam for a GL ES (GLFrontBufferedRenderer + Swappy) backend for heavy views
```

## Feature map

| Feature | Where |
|---|---|
| Jetpack Ink strokes, brushes, rendering, storage | `engine/Brushes.kt`, `render/PageRenderer.kt`, `data/NoteRepository.kt` |
| Front-buffered low-latency ink | `render/InkCanvasView.kt` (`frontCallback`) |
| Motion prediction | `InkCanvasView.addInputs` |
| Fountain pen: pressure, tilt, speed → width | `Brushes.fountain` |
| Ball pen, pencil (pressure → opacity, tilt shading), brush | `Brushes` |
| Highlighter: transparent colour, MULTIPLY layer under ink | `PageRenderer.drawItems` |
| Stroke eraser + precise (cutting) eraser, spatial index + Ink geometry | `engine/EraserEngine.kt`, `engine/SpatialGrid.kt` |
| Shape recognition (draw and hold): line, arrow, triangle, rectangle, polygon, circle, ellipse | `engine/ShapeRecognizer.kt` |
| Lasso: select, move, delete, handwriting → text (ML Kit Digital Ink) | `NoteEditor`, `engine/HandwritingRecognizer.kt` |
| SurfaceView + matrix zoom/pan, fling, double-tap zoom (delta-time animations) | `render/Viewport.kt`, `InkCanvasView` |
| Tiles: visible + dirty only, scaled tiles during pinch, sharp re-render after | `render/TileCache.kt`, `render/SceneRenderer.kt` |
| PDF via PDFium, rendered per tile in the background | `pdf/PdfEngine.kt` |
| Images: Coil (thumbnails, placed images), SubsamplingScaleImageView (reference panel) | `ui/home`, `ui/editor` |
| Undo/redo, autosave (debounced, IO thread) | `NoteEditor` |
| Baseline profile + startup macrobenchmark | `baselineprofile/`, `app/src/main/baseline-prof.txt` |
| Adaptive quality + perf HUD (menu → Show performance HUD) | `render/QualityGovernor.kt` |

Colours: black, blue, red, green, orange (highlighter uses matching light tones).

## Build

Builds run on GitHub Actions only (`.github/workflows/android.yml`): lint, unit tests, signed
release APK, uploaded as an artifact and to the `latest` release. Gradle caches via
`gradle/actions/setup-gradle`. The baseline profile is generated on an emulator by the manual
"Baseline profile" workflow and committed back.
